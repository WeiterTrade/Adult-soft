package com.adultaristocrat.cinema

import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Новинки раз в неделю: воскресенье, 9:00 по местному времени человека.
 * Телефон получает уведомление (WeeklyAndroid). Если уведомления не было — программа закрыта на ПК,
 * телевизор, нет разрешения, — сообщение появится при следующем открытии программы.
 */
object WeeklyNews {
    /** «0» — человек выключил сообщения в настройках */
    const val K_ON = "weeklyNews"
    /** Когда сообщали (или проверяли) в последний раз, мс */
    const val K_LAST = "weeklyLast"
    private const val WEEK = 7L * 24 * 3600 * 1000
    private const val LIMIT = 200

    /** Ближайшее воскресенье 9:00, позже [now] */
    fun nextSunday9(now: Long): Long {
        val c = at9(now)
        while (c.get(Calendar.DAY_OF_WEEK) != Calendar.SUNDAY || c.timeInMillis <= now) c.add(Calendar.DAY_OF_MONTH, 1)
        return c.timeInMillis
    }

    /** Последнее наступившее воскресенье 9:00 */
    fun lastSunday9(now: Long): Long {
        val c = at9(now)
        while (c.get(Calendar.DAY_OF_WEEK) != Calendar.SUNDAY || c.timeInMillis > now) c.add(Calendar.DAY_OF_MONTH, -1)
        return c.timeInMillis
    }

    private fun at9(now: Long): Calendar = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 9)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    /** Пора ли сообщать. Запас в 5 дней — чтобы при переезде в другой часовой пояс не прийти дважды */
    fun due(last: Long, now: Long): Boolean = last < lastSunday9(now) && now - last > WEEK * 5 / 7

    fun text(n: Int): String {
        if (n >= LIMIT) return "В кинотеатре больше $LIMIT новых фильмов"
        val d = n % 10
        val h = n % 100
        return when {
            d == 1 && h != 11 -> "В кинотеатре $n новый фильм"
            d in 2..4 && h !in 12..14 -> "В кинотеатре $n новых фильма"
            else -> "В кинотеатре $n новых фильмов"
        }
    }

    /** Сколько фильмов добавлено после [since]; null — сервер не ответил */
    fun count(server: String, userId: String, token: String, since: Long): Int? = runCatching {
        val u = "${server.trimEnd('/')}/Users/$userId/Items?IncludeItemTypes=Movie&Recursive=true" +
            "&SortBy=DateCreated&SortOrder=Descending&Limit=$LIMIT&Fields=DateCreated&EnableImages=false"
        val c = URL(u).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("Authorization", "MediaBrowser Token=\"$token\"")
            if (c.responseCode != 200) return@runCatching null
            dates(c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }).count { it > since }
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    private val rxDate = Regex("\"DateCreated\"\\s*:\\s*\"(\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d)")

    internal fun dates(body: String): List<Long> {
        val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        return rxDate.findAll(body).mapNotNull { m -> runCatching { f.parse(m.groupValues[1])?.time }.getOrNull() }.toList()
    }

    /** Проверка при открытой программе. Возвращает текст, если пора показать. Вызывать не из главного потока. */
    fun check(store: KeyValueStore, server: String): String? {
        if (store.get(K_ON) == "0") return null
        val now = System.currentTimeMillis()
        val last = store.get(K_LAST)?.toLongOrNull()
        if (last == null || last > now) { // первый запуск: считаем новинки с этого дня
            store.put(K_LAST, now.toString())
            return null
        }
        if (!due(last, now)) return null
        val token = store.get("token") ?: return null
        val uid = store.get("userId") ?: return null
        val n = count(server, uid, token, last) ?: return null
        store.put(K_LAST, now.toString())
        return if (n > 0) text(n) else null
    }
}
