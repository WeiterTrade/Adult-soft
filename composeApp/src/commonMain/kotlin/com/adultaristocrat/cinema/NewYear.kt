package com.adultaristocrat.cinema

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Новогоднее оформление. Всё по местному времени устройства:
 *  • 13 декабря – 15 января: колпаки, еловая ветка с огоньками, новогодний значок;
 *  • 31 декабря: надпись «С наступающим 2027 годом!»;
 *  • 1 января в 0:00: окно-поздравление (и уведомление на телефоне), 1–15 января — «С Новым 2027 годом!».
 * Каждый год включается и выключается само, обновлять приложение не нужно.
 */
object NewYear {
    fun inSeason(month: Int, day: Int): Boolean = (month == 12 && day >= 13) || (month == 1 && day <= 15)

    fun bannerText(year: Int, month: Int, day: Int): String? = when {
        month == 12 && day == 31 -> "С наступающим ${year + 1} годом!"
        month == 1 && day <= 15 -> "С Новым $year годом!"
        else -> null
    }

    const val GREETING_TITLE = "С Новым годом!"
    fun greetingText(year: Int): String =
        "В эту волшебную ночь Adult Aristocrat поднимает бокал за вас! Пусть $year год будет изысканным, " +
            "как лучшее вино, и щедрым, как королевский пир: на радость, любовь, достаток и вдохновение. " +
            "Пусть каждый вечер приносит удовольствие, а каждое утро — повод улыбнуться. С Новым годом!"
}

class HolidayState(private val platform: Platform, private val store: KeyValueStore, scope: CoroutineScope) {
    /** Праздничное оформление включено */
    var season by mutableStateOf(false)
        private set

    /** Надпись вверху приложения (null — не показывать) */
    var banner by mutableStateOf<String?>(null)
        private set

    /** Показать окно-поздравление с этим годом (null — не показывать) */
    var greetingYear by mutableStateOf<Int?>(null)
        private set

    init {
        tick()
        scope.launch {
            while (true) {
                // Просыпаемся в начале каждой минуты — ровно в 0:00 поздравление появится сразу
                val sec = platform.localNow()[5]
                delay((60 - sec) * 1000L + 150)
                tick()
            }
        }
    }

    private fun tick() {
        val t = platform.localNow()
        val (y, m, d) = Triple(t[0], t[1], t[2])
        season = NewYear.inSeason(m, d)
        banner = NewYear.bannerText(y, m, d)
        // 1–15 января: поздравляем один раз — в полночь, если приложение открыто, или при первом запуске после
        if (m == 1 && d <= 15 && greetingYear == null && store.get(K_GREETED) != y.toString()) greetingYear = y
    }

    fun dismissGreeting() {
        greetingYear?.let { store.put(K_GREETED, it.toString()) }
        greetingYear = null
    }

    private companion object {
        const val K_GREETED = "newYearGreeted"
    }
}
