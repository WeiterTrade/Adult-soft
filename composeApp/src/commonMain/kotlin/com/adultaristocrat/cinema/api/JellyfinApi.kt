package com.adultaristocrat.cinema.api

import com.adultaristocrat.cinema.AppConfig
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

/**
 * Небольшой клиент Jellyfin REST API.
 * Используются маршруты, которые есть и в 10.8, и в 10.9–10.11.
 */
class JellyfinApi(
    private val deviceName: String,
    private val deviceId: String,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
        isLenient = true
        encodeDefaults = true
    }

    private val http = HttpClient {
        expectSuccess = true
        install(ContentNegotiation) { json(json) }
        install(HttpTimeout) {
            requestTimeoutMillis = 30_000
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 30_000
        }
    }

    var baseUrl: String = ""
        private set
    var token: String? = null
        private set
    var userId: String? = null
        private set

    fun configure(server: String, token: String?, userId: String?) {
        this.baseUrl = normalizeServer(server)
        this.token = token
        this.userId = userId
    }

    private fun safe(s: String) = s.replace("\"", "'").replace(",", " ")

    private fun authHeader(): String {
        val sb = StringBuilder()
        sb.append("MediaBrowser Client=\"${safe(AppConfig.APP_NAME)}\", ")
        sb.append("Device=\"${safe(deviceName)}\", ")
        sb.append("DeviceId=\"${safe(deviceId)}\", ")
        sb.append("Version=\"${AppConfig.VERSION}\"")
        token?.let { sb.append(", Token=\"$it\"") }
        return sb.toString()
    }

    private fun HttpRequestBuilder.auth(params: Map<String, Any?>) {
        header(HttpHeaders.Authorization, authHeader())
        header("X-Emby-Authorization", authHeader())
        params.forEach { (k, v) -> if (v != null && v.toString().isNotEmpty()) parameter(k, v) }
    }

    private suspend inline fun <reified T> getJson(path: String, params: Map<String, Any?> = emptyMap()): T =
        http.get(baseUrl + path) { auth(params) }.body()

    private suspend fun postEmpty(path: String, params: Map<String, Any?> = emptyMap()) {
        http.post(baseUrl + path) { auth(params) }
    }

    private suspend fun deleteEmpty(path: String, params: Map<String, Any?> = emptyMap()) {
        http.delete(baseUrl + path) { auth(params) }
    }

    // ---------------- Вход ----------------

    suspend fun publicInfo(server: String): PublicSystemInfo {
        val url = normalizeServer(server)
        return http.get("$url/System/Info/Public").body()
    }

    suspend fun login(server: String, username: String, password: String): AuthResult {
        baseUrl = normalizeServer(server)
        token = null
        val result: AuthResult = http.post("$baseUrl/Users/AuthenticateByName") {
            auth(emptyMap())
            contentType(ContentType.Application.Json)
            setBody(AuthRequest(username, password))
        }.body()
        token = result.accessToken
        userId = result.user?.id
        return result
    }

    // ---------------- Быстрое подключение (Quick Connect) ----------------

    suspend fun quickConnectEnabled(server: String): Boolean {
        val url = normalizeServer(server)
        return runCatching { http.get("$url/QuickConnect/Enabled") { auth(emptyMap()) }.body<Boolean>() }.getOrDefault(false)
    }

    /** Получить код для ввода на другом устройстве */
    suspend fun quickConnectInitiate(server: String): QuickConnectResult {
        baseUrl = normalizeServer(server)
        token = null
        return runCatching { http.post("$baseUrl/QuickConnect/Initiate") { auth(emptyMap()) }.body<QuickConnectResult>() }
            .getOrElse { http.get("$baseUrl/QuickConnect/Initiate") { auth(emptyMap()) }.body() }
    }

    suspend fun quickConnectState(secret: String): QuickConnectResult =
        http.get("$baseUrl/QuickConnect/Connect") { auth(mapOf("secret" to secret)) }.body()

    suspend fun quickConnectAuthenticate(secret: String): AuthResult {
        val result: AuthResult = http.post("$baseUrl/Users/AuthenticateWithQuickConnect") {
            auth(emptyMap())
            contentType(ContentType.Application.Json)
            setBody(mapOf("Secret" to secret))
        }.body()
        token = result.accessToken
        userId = result.user?.id
        return result
    }

    /** Подтвердить вход другого устройства по коду (из настроек этого приложения) */
    suspend fun quickConnectAuthorize(code: String) {
        http.post("$baseUrl/QuickConnect/Authorize") { auth(mapOf("code" to code.trim(), "userId" to userId)) }
    }

    suspend fun logout() {
        runCatching { postEmpty("/Sessions/Logout") }
        token = null
        userId = null
    }

    // ---------------- Каталог ----------------

    suspend fun views(): List<BaseItem> {
        val uid = userId ?: return emptyList()
        return runCatching { getJson<ItemsResult>("/UserViews", mapOf("userId" to uid)).items }
            .getOrElse { getJson<ItemsResult>("/Users/$uid/Views").items }
            .filter { it.collectionType == null || it.collectionType in setOf("movies", "mixed", "homevideos") || (AppConfig.SHOW_SERIES && it.collectionType == "tvshows") }
    }

    suspend fun items(
        parentId: String? = null,
        types: String? = AppConfig.CONTENT_TYPES,
        sortBy: String = "DateCreated,SortName",
        sortOrder: String = "Descending",
        filters: String? = null,
        genres: Set<String> = emptySet(),
        years: Set<Int> = emptySet(),
        search: String? = null,
        startIndex: Int = 0,
        limit: Int = AppConfig.PAGE_SIZE,
        recursive: Boolean = true,
        ids: String? = null,
        personIds: String? = null,
        fields: String = CARD_FIELDS,
    ): ItemsResult = getJson(
        "/Items",
        mapOf(
            "userId" to userId,
            "ParentId" to parentId,
            "IncludeItemTypes" to types,
            "Recursive" to recursive,
            "SortBy" to sortBy,
            "SortOrder" to sortOrder,
            "Filters" to filters,
            "Genres" to genres.takeIf { it.isNotEmpty() }?.joinToString("|"),
            "Years" to years.takeIf { it.isNotEmpty() }?.joinToString(","),
            "SearchTerm" to search,
            "StartIndex" to startIndex,
            "Limit" to limit,
            "Ids" to ids,
            "PersonIds" to personIds,
            "Fields" to fields,
            "EnableImageTypes" to "Primary,Backdrop,Thumb,BoxRear,Disc",
            "ImageTypeLimit" to 1,
            "EnableTotalRecordCount" to true,
        )
    )

    /**
     * Лёгкий список всех фильмов раздела (без картинок) — для фильтра:
     * какие годы, страны и жанры реально есть, и для фильтра по странам
     * (сервер Jellyfin сам по странам не фильтрует).
     */
    suspend fun facetIndex(parentId: String?, sortBy: String, sortOrder: String): List<BaseItem> = getJson<ItemsResult>(
        "/Items",
        mapOf(
            "userId" to userId,
            "ParentId" to parentId,
            "IncludeItemTypes" to AppConfig.CONTENT_TYPES,
            "Recursive" to true,
            "SortBy" to sortBy,
            "SortOrder" to sortOrder,
            "Fields" to "Genres,ProductionLocations",
            "EnableImages" to false,
            "EnableUserData" to false,
            "EnableTotalRecordCount" to false,
        )
    ).items

    suspend fun item(id: String): BaseItem =
        items(ids = id, types = null, recursive = false, sortBy = "SortName", sortOrder = "Ascending", fields = DETAIL_FIELDS, limit = 1)
            .items.firstOrNull() ?: error("Элемент не найден")

    // ---------------- Скачивание библиотеки (ПК) ----------------

    /** Все фильмы раздела с путями и размерами — для окна скачивания */
    suspend fun libraryItems(parentId: String): List<BaseItem> = getJson<ItemsResult>(
        "/Items",
        mapOf(
            "userId" to userId,
            "ParentId" to parentId,
            "IncludeItemTypes" to AppConfig.CONTENT_TYPES,
            "Recursive" to true,
            "SortBy" to "SortName",
            "SortOrder" to "Ascending",
            "Fields" to "Path,MediaSources,ProductionLocations",
            "EnableImageTypes" to "Primary",
            "ImageTypeLimit" to 1,
            "EnableUserData" to false,
        )
    ).items

    /** Всё о фильме для .nfo */
    suspend fun fullItem(id: String): BaseItem =
        items(
            ids = id, types = null, recursive = false, sortBy = "SortName", sortOrder = "Ascending", limit = 1,
            fields = DETAIL_FIELDS + ",Path,Studios,SortName,DateCreated",
        ).items.firstOrNull() ?: error("Фильм не найден")

    /** Оригинальный файл (нужно право «Скачивание» у пользователя в Jellyfin) */
    fun downloadUrl(itemId: String): String = "$baseUrl/Items/$itemId/Download" + q("api_key", token).replaceFirst('&', '?')

    /**
     * Скачивание в уменьшенном качестве: сервер перекодирует в H.264 + AAC и отдаёт один MKV-файл.
     * Сцены сервер при этом не передаёт — приложение сохраняет их рядом (.chapters.xml).
     */
    fun transcodeDownloadUrl(itemId: String, mediaSourceId: String?, q: com.adultaristocrat.cinema.Quality): String =
        "$baseUrl/Videos/$itemId/stream.mkv?Static=false&VideoCodec=h264&AudioCodec=aac" +
            "&MaxHeight=${q.maxHeight}&MaxWidth=${q.maxHeight * 16 / 9 + 1}" +
            "&VideoBitrate=${q.bitrate}&MaxStreamingBitrate=${q.bitrate + 200_000}" +
            "&AudioBitrate=${if (q.bitrate <= 1_000_000) 96000 else 160000}&MaxAudioChannels=2&TranscodingMaxAudioChannels=2" +
            "&BreakOnNonKeyFrames=false&CopyTimestamps=false" +
            q("MediaSourceId", mediaSourceId) + q("DeviceId", deviceId) + q("api_key", token)

    /**
     * То же уменьшенное видео, но частями по 6 секунд (HLS). Каждую часть можно запросить отдельно —
     * поэтому после обрыва скачивание продолжается с той же части, а не с начала.
     */
    fun hlsDownloadUrl(itemId: String, mediaSourceId: String?, q: com.adultaristocrat.cinema.Quality, playSessionId: String): String =
        "$baseUrl/Videos/$itemId/master.m3u8?VideoCodec=h264&AudioCodec=aac" +
            "&MaxHeight=${q.maxHeight}&MaxWidth=${q.maxHeight * 16 / 9 + 1}" +
            "&VideoBitrate=${q.bitrate}&MaxStreamingBitrate=${q.bitrate + 200_000}" +
            "&AudioBitrate=${if (q.bitrate <= 1_000_000) 96000 else 160000}&MaxAudioChannels=2&TranscodingMaxAudioChannels=2" +
            "&SegmentContainer=ts&SegmentLength=6&MinSegments=1&BreakOnNonKeyFrames=false" +
            q("MediaSourceId", mediaSourceId) + q("PlaySessionId", playSessionId) + q("DeviceId", deviceId) + q("api_key", token)

    /** Остановить перекодирование на сервере после скачивания */
    suspend fun stopEncoding(playSessionId: String) {
        runCatching { deleteEmpty("/Videos/ActiveEncodings", mapOf("deviceId" to deviceId, "playSessionId" to playSessionId)) }
    }

    /** Картинка в исходном размере: Primary, BoxRear, Backdrop/0 */
    fun originalImageUrl(itemId: String, type: String): String = "$baseUrl/Items/$itemId/Images/$type?quality=100"

    /** Все люди библиотеки с биографиями — для поиска актрис по-русски и по-английски */
    suspend fun allPersons(): List<BaseItem> = getJson<ItemsResult>(
        "/Persons",
        mapOf(
            "userId" to userId,
            "Fields" to "Overview",
            "EnableImageTypes" to "Primary",
            "ImageTypeLimit" to 1,
            "EnableUserData" to false,
        )
    ).items

    fun personImageUrl(person: BaseItem, maxHeight: Int = 400): String? =
        person.imageTags["Primary"]?.let { "$baseUrl/Items/${person.id}/Images/Primary?tag=$it&maxHeight=$maxHeight&quality=90" }

    /** Карточка актёра: биография, дата и место рождения */
    suspend fun person(id: String): BaseItem {
        val f = "Overview,ProductionLocations,PremiereDate,EndDate,ProviderIds"
        return runCatching { getJson<BaseItem>("/Items/$id", mapOf("userId" to userId, "Fields" to f)) }
            .recoverCatching { getJson<BaseItem>("/Users/$userId/Items/$id", mapOf("Fields" to f)) }
            .getOrThrow()
    }

    suspend fun resume(limit: Int = AppConfig.PAGE_SIZE, startIndex: Int = 0): ItemsResult = items(
        types = AppConfig.PLAYABLE_TYPES, filters = "IsResumable", sortBy = "DatePlayed", sortOrder = "Descending",
        limit = limit, startIndex = startIndex,
    )

    suspend fun nextUp(seriesId: String? = null, limit: Int = 30): List<BaseItem> =
        getJson<ItemsResult>(
            "/Shows/NextUp",
            mapOf("userId" to userId, "SeriesId" to seriesId, "Limit" to limit, "Fields" to CARD_FIELDS)
        ).items

    suspend fun seasons(seriesId: String): List<BaseItem> =
        getJson<ItemsResult>("/Shows/$seriesId/Seasons", mapOf("userId" to userId, "Fields" to CARD_FIELDS)).items

    suspend fun episodes(seriesId: String, seasonId: String? = null, startItemId: String? = null, limit: Int? = null): List<BaseItem> =
        getJson<ItemsResult>(
            "/Shows/$seriesId/Episodes",
            mapOf(
                "userId" to userId, "SeasonId" to seasonId, "StartItemId" to startItemId,
                "Limit" to limit, "Fields" to "Overview,PrimaryImageAspectRatio",
            )
        ).items

    suspend fun nextEpisodeAfter(episode: BaseItem): BaseItem? {
        val sid = episode.seriesId ?: return null
        return episodes(sid, startItemId = episode.id, limit = 2).getOrNull(1)
    }

    suspend fun genres(): List<String> =
        getJson<ItemsResult>(
            "/Genres",
            mapOf("userId" to userId, "IncludeItemTypes" to AppConfig.CONTENT_TYPES, "Recursive" to true, "SortBy" to "SortName")
        ).items.mapNotNull { it.name }

    suspend fun setFavorite(itemId: String, favorite: Boolean) {
        val uid = userId ?: return
        runCatching {
            if (favorite) postEmpty("/UserFavoriteItems/$itemId", mapOf("userId" to uid))
            else deleteEmpty("/UserFavoriteItems/$itemId", mapOf("userId" to uid))
        }.getOrElse {
            if (favorite) postEmpty("/Users/$uid/FavoriteItems/$itemId") else deleteEmpty("/Users/$uid/FavoriteItems/$itemId")
        }
    }

    suspend fun setPlayed(itemId: String, played: Boolean) {
        val uid = userId ?: return
        runCatching {
            if (played) postEmpty("/UserPlayedItems/$itemId", mapOf("userId" to uid))
            else deleteEmpty("/UserPlayedItems/$itemId", mapOf("userId" to uid))
        }.getOrElse {
            if (played) postEmpty("/Users/$uid/PlayedItems/$itemId") else deleteEmpty("/Users/$uid/PlayedItems/$itemId")
        }
    }

    // ---------------- Воспроизведение ----------------

    suspend fun playbackInfo(itemId: String): PlaybackInfoResponse =
        http.post("$baseUrl/Items/$itemId/PlaybackInfo") {
            auth(mapOf("userId" to userId))
            contentType(ContentType.Application.Json)
            setBody(mapOf("UserId" to (userId ?: "")))
        }.body()

    /** Прямое воспроизведение файла без перекодирования */
    fun directStreamUrl(itemId: String, mediaSourceId: String?, playSessionId: String?): String =
        "$baseUrl/Videos/$itemId/stream?static=true" +
            q("mediaSourceId", mediaSourceId) + q("PlaySessionId", playSessionId) +
            q("DeviceId", deviceId) + q("api_key", token)

    /**
     * HLS без перекодирования видео (только «переупаковка», как делает веб-версия).
     * Нужен, когда файл нельзя перематывать напрямую: перемотка и сцены работают как в браузере.
     * Звук приводится к AAC, если исходный кодек устройство может не потянуть.
     */
    fun remuxUrl(itemId: String, mediaSourceId: String?, playSessionId: String?, audioStreamIndex: Int = -1): String =
        "$baseUrl/Videos/$itemId/master.m3u8?VideoCodec=h264,hevc,vp9,av1&AudioCodec=aac,mp3,opus,flac" +
            "&AllowVideoStreamCopy=true&AllowAudioStreamCopy=true&SegmentContainer=mp4&SegmentLength=3&MinSegments=1" +
            "&TranscodingMaxAudioChannels=6&MaxAudioChannels=6&MaxStreamingBitrate=200000000" +
            (if (audioStreamIndex >= 0) "&AudioStreamIndex=$audioStreamIndex" else "") +
            q("MediaSourceId", mediaSourceId) + q("PlaySessionId", playSessionId) +
            q("DeviceId", deviceId) + q("api_key", token)

    /** HLS с перекодированием в H.264 + AAC (если устройство не тянет оригинал) */
    fun transcodeUrl(
        itemId: String, mediaSourceId: String?, playSessionId: String?,
        maxBitrate: Int = 20_000_000, maxHeight: Int = 0, audioStreamIndex: Int = -1,
    ): String =
        "$baseUrl/Videos/$itemId/master.m3u8?VideoCodec=h264&AudioCodec=aac,mp3" +
            "&MaxAudioChannels=2&TranscodingMaxAudioChannels=2" +
            "&AudioBitrate=${if (maxBitrate in 1..1_000_000) 96000 else 192000}" +
            (if (maxHeight > 0) "&MaxHeight=$maxHeight&MaxWidth=${maxHeight * 16 / 9 + 1}" else "") +
            "&VideoBitrate=$maxBitrate&MaxStreamingBitrate=$maxBitrate&SegmentContainer=ts&BreakOnNonKeyFrames=true" +
            (if (audioStreamIndex >= 0) "&AudioStreamIndex=$audioStreamIndex" else "") +
            q("MediaSourceId", mediaSourceId) + q("PlaySessionId", playSessionId) +
            q("DeviceId", deviceId) + q("api_key", token)

    suspend fun reportStart(r: PlaybackReport) = runCatching { postReport("/Sessions/Playing", r) }
    suspend fun reportProgress(r: PlaybackReport) = runCatching { postReport("/Sessions/Playing/Progress", r) }
    suspend fun reportStopped(r: PlaybackReport) = runCatching { postReport("/Sessions/Playing/Stopped", r) }

    private suspend fun postReport(path: String, r: PlaybackReport) {
        http.post(baseUrl + path) {
            auth(emptyMap())
            contentType(ContentType.Application.Json)
            setBody(r)
        }
    }

    // ---------------- Картинки ----------------

    /** Задняя обложка: в Jellyfin — изображение типа BoxRear («Задник коробки»), офлайн — файл -back.jpg */
    fun backCoverUrl(item: BaseItem, maxHeight: Int = 900): String? = when {
        item.isOffline -> item.localBack
        item.imageTags["BoxRear"] != null ->
            "$baseUrl/Items/${item.id}/Images/BoxRear?tag=${item.imageTags["BoxRear"]}&maxHeight=$maxHeight&quality=90"
        else -> null
    }

    /** Картинка диска: в Jellyfin — тип «Диск» (Disc), офлайн — файл -disc.png */
    fun discUrl(item: BaseItem, maxHeight: Int = 900): String? = when {
        item.isOffline -> item.localDisc
        item.imageTags["Disc"] != null ->
            "$baseUrl/Items/${item.id}/Images/Disc?tag=${item.imageTags["Disc"]}&maxHeight=$maxHeight&quality=90"
        else -> null
    }

    fun posterUrl(item: BaseItem, maxHeight: Int = 480): String? = when {
        item.isOffline -> item.localPoster
        item.isEpisode && item.seriesId != null && item.seriesPrimaryImageTag != null ->
            "$baseUrl/Items/${item.seriesId}/Images/Primary?tag=${item.seriesPrimaryImageTag}&maxHeight=$maxHeight&quality=90"
        item.imageTags["Primary"] != null ->
            "$baseUrl/Items/${item.id}/Images/Primary?tag=${item.imageTags["Primary"]}&maxHeight=$maxHeight&quality=90"
        else -> null
    }

    fun primaryUrl(item: BaseItem, maxWidth: Int = 600): String? =
        if (item.isOffline) item.localPoster else item.imageTags["Primary"]?.let { "$baseUrl/Items/${item.id}/Images/Primary?tag=$it&maxWidth=$maxWidth&quality=90" }

    fun backdropUrl(item: BaseItem, maxWidth: Int = 1280): String? = when {
        item.isOffline -> item.localFanart ?: item.localPoster
        item.backdropImageTags.isNotEmpty() ->
            "$baseUrl/Items/${item.id}/Images/Backdrop/0?tag=${item.backdropImageTags[0]}&maxWidth=$maxWidth&quality=85"
        item.parentBackdropItemId != null && item.parentBackdropImageTags.isNotEmpty() ->
            "$baseUrl/Items/${item.parentBackdropItemId}/Images/Backdrop/0?tag=${item.parentBackdropImageTags[0]}&maxWidth=$maxWidth&quality=85"
        item.imageTags["Thumb"] != null ->
            "$baseUrl/Items/${item.id}/Images/Thumb?tag=${item.imageTags["Thumb"]}&maxWidth=$maxWidth&quality=85"
        else -> primaryUrl(item, maxWidth)
    }

    fun chapterImageUrl(itemId: String, index: Int, tag: String?, maxWidth: Int = 480): String? =
        tag?.let { "$baseUrl/Items/$itemId/Images/Chapter/$index?tag=$it&maxWidth=$maxWidth&quality=85" }

    /** Сцены фильма (главы MKV), с картинками, если сервер их извлёк */
    fun chaptersOf(item: BaseItem): List<com.adultaristocrat.cinema.Chapter> =
        item.chapters.mapIndexed { i, c ->
            com.adultaristocrat.cinema.Chapter(
                name = c.name?.takeIf { it.isNotBlank() } ?: "Сцена ${i + 1}",
                startMs = c.startPositionTicks / TICKS_PER_MS,
                imageUrl = if (item.isOffline) item.localChapterThumbs.getOrNull(i) else chapterImageUrl(item.id, i, c.imageTag),
            )
        }

    fun personUrl(p: PersonDto, maxHeight: Int = 300): String? =
        if (p.localThumb != null) p.localThumb else p.primaryImageTag?.let { "$baseUrl/Items/${p.id}/Images/Primary?tag=$it&maxHeight=$maxHeight&quality=90" }

    fun userImageUrl(user: UserDto): String? =
        user.primaryImageTag?.let { "$baseUrl/Users/${user.id}/Images/Primary?tag=$it&maxHeight=200" }

    private fun q(name: String, value: String?): String =
        if (value.isNullOrEmpty()) "" else "&$name=${value.encodeURLParameter()}"

    companion object {
        const val CARD_FIELDS = "PrimaryImageAspectRatio,Genres,ProductionLocations,Overview"
        const val DETAIL_FIELDS =
            "PrimaryImageAspectRatio,Genres,ProductionLocations,Overview,People,Taglines,RemoteTrailers,ProviderIds,OriginalTitle,MediaSources,MediaStreams,ChildCount,Chapters,Studios"

        const val TICKS_PER_MS = 10_000L

        fun normalizeServer(input: String): String {
            var s = input.trim().trimEnd('/')
            if (s.isEmpty()) return s
            if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://$s"
            return s
        }
    }
}
