package com.adultaristocrat.cinema

/**
 * Главные настройки бренда. Меняйте здесь.
 */
object AppConfig {
    const val APP_NAME = "Adult Aristocrat"
    const val VERSION = "1.0.0"

    /**
     * Адрес вашего кинотеатра (Jellyfin). Приложение привязано к нему намертво:
     * пользователь видит только логин и пароль, никаких «серверов».
     * Пример: "https://kino.example.ru" или "http://123.45.67.89:8096".
     * Если оставить пустым — на экране входа появится поле адреса (режим для отладки).
     */
    const val SERVER_URL = "http://185.73.126.250:8096"

    val isServerLocked: Boolean get() = SERVER_URL.isNotBlank()

    /** Логотип (грузится из сети, если доступен) */
    const val LOGO_URL = "https://cdn.phototourl.com/member/2026-10-10-b3dbbcbd-aca6-4c8d-8305-7210f212a4ac.png"

    /**
     * Какие типы контента показывать. Сейчас в кинотеатре только фильмы.
     * Если появятся сериалы — поставьте "Movie,Series" (а для истории/продолжения "Movie,Episode").
     */
    const val CONTENT_TYPES = "Movie"
    const val PLAYABLE_TYPES = "Movie"
    const val SHOW_SERIES = false

    /** Сколько элементов грузить за одну страницу сетки */
    const val PAGE_SIZE = 60

    /**
     * Ключ TMDB (бесплатный, themoviedb.org → Настройки → API) — для соцсетей актрис.
     * Подставляется при сборке из секрета репозитория GitHub «TMDB_API_KEY»
     * (Settings → Secrets and variables → Actions). В коде и в репозитории ключа нет.
     */
    const val TMDB_API_KEY = BuildSecrets.TMDB_API_KEY

    /** Ключ StashDB (stashdb.org — база актрис, бесплатно после регистрации) — свежие ссылки на соцсети. Секрет GitHub «STASHDB_API_KEY», необязателен. */
    const val STASHDB_API_KEY = BuildSecrets.STASHDB_API_KEY
}
