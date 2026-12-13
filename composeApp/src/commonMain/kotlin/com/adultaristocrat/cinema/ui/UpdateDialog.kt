package com.adultaristocrat.cinema.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.adultaristocrat.cinema.AppState
import com.adultaristocrat.cinema.Route
import com.adultaristocrat.cinema.UpdateStatus
import kotlinx.coroutines.delay

/**
 * Обновление: когда новая версия скачалась — окно «Установить / Позже» (не во время фильма).
 * Плюс короткое сообщение, когда готов личный установщик.
 */
@Composable
fun UpdatePrompts(state: AppState) {
    val up = state.platform.updater ?: return
    val st = up.status
    var later by remember { mutableStateOf<String?>(null) }
    if (st is UpdateStatus.Ready && st.version != later && state.current !is Route.Player) {
        val focus = remember { FocusRequester() }
        Dialog(onDismissRequest = { later = st.version }) {
            Column(
                Modifier.widthIn(max = 440.dp).clip(RoundedCornerShape(18.dp))
                    .background(AA.SurfaceHigh).border(1.dp, AA.Border, RoundedCornerShape(18.dp)).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Доступно обновление", color = AA.Text, style = MaterialTheme.typography.titleLarge)
                Text(
                    "Версия ${st.version} уже скачана. У вас ${state.platform.appVersion}.",
                    color = AA.TextDim, style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AAButton("Установить", Icons.Rounded.SystemUpdate, { up.install() }, Modifier.focusRequester(focus))
                    AAButton("Позже", null, { later = st.version }, primary = false)
                }
            }
        }
        LaunchedEffect(st.version) {
            delay(200)
            runCatching { focus.requestFocus() }
        }
    }
    val ps = up.personalStatus
    LaunchedEffect(ps) {
        if (ps != null && (ps.startsWith("Готово") || ps.startsWith("Не получилось"))) {
            state.showToast(if (ps.startsWith("Готово")) "Установщик с вашим сервером сохранён: ${ps.removePrefix("Готово: ")}" else "Установщик: $ps")
        }
    }
}
