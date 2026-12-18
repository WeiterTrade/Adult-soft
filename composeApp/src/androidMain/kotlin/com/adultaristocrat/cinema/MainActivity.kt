package com.adultaristocrat.cinema

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.adultaristocrat.cinema.ui.App
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private lateinit var appState: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val platform = AndroidPlatform(this)
        if (platform.isTv) {
            // На ТВ окно не должно «съезжать» вслед за фокусом при листании списка
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        }
        appState = AppState(platform)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (appState.lock.locked || !appState.back()) finish()
            }
        })

        setContent { App(appState) }

        // Новый год: будильник на полночь по местному времени и разрешение на уведомления
        runCatching { platform.prepareNewYearNotification() }
        // Новинки недели: воскресенье, 9:00 по местному времени
        runCatching { WeeklyAndroid.prepare(this) }
    }

    // Уведомления не было (телевизор, нет разрешения) — скажем в самом приложении
    override fun onResume() {
        super.onResume()
        val state = appState
        state.scope.launch {
            delay(5_000)
            if (!state.loggedIn || state.offlineMode || state.lock.locked || state.current is Route.Player) return@launch
            withContext(Dispatchers.IO) { WeeklyNews.check(state.platform.store, state.lastServer) }?.let { state.showToast(it) }
        }
    }

    // Свернули приложение (кнопка «Домой», «Недавние», выключили экран) —
    // фильм останавливается и закрывается, чтобы звук не играл в фоне.
    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations) return
        ActivePlayer.stop?.invoke()
        appState.leavePlayerOnBackground()
        appState.lock.onBackground()
        // Значок с колпаком включается/выключается, пока приложение свёрнуто
        runCatching { NewYearAndroid.applyIcon(this) }
    }
}
