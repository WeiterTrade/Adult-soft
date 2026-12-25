package com.adultaristocrat.cinema.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.adultaristocrat.cinema.AppState
import com.adultaristocrat.cinema.PlaybackRequest
import com.adultaristocrat.cinema.PlayerControl
import com.adultaristocrat.cinema.PlayerEvents
import com.adultaristocrat.cinema.Quality
import com.adultaristocrat.cinema.TrackOption
import com.adultaristocrat.cinema.api.MediaStream
import com.adultaristocrat.cinema.ui.PlayerOverlay
import androidx.compose.runtime.remember
import com.adultaristocrat.cinema.Route
import com.adultaristocrat.cinema.api.BaseItem
import com.adultaristocrat.cinema.api.JellyfinApi
import com.adultaristocrat.cinema.api.PlaybackReport
import com.adultaristocrat.cinema.ui.LoadingBox
import com.adultaristocrat.cinema.ui.MessageBox
import kotlinx.coroutines.launch

class PlayerModel(private val state: AppState, private val route: Route.Player) : PlayerEvents {
    private val api = state.api
    var request by mutableStateOf<PlaybackRequest?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var item: BaseItem? = null
    private var mediaSourceId: String? = null
    private var playSessionId: String? = null
    private enum class Mode { DIRECT, REMUX, TRANSCODE }
    private var mode = Mode.DIRECT
    private var lastPosMs = 0L
    private var lastPaused = false
    private var ticksSinceReport = 0
    private var stopped = false
    private var attempt = 0
    private val offline = route.itemId.startsWith("off:")
    private var lastDurMs = 0L
    private var mediaStreams: List<MediaStream> = emptyList()
    private var audioIndex = -1 // выбранная звуковая дорожка (абсолютный индекс); -1 — по умолчанию

    init { start() }

    /** Офлайн-фильм: играем файл из сетевой папки через локальный сервер */
    private fun startOffline() {
        val it = state.offline.find(route.itemId)
        val url = it?.localVideo
        if (it == null || url == null) {
            error = "Файл не найден в офлайн-библиотеке"
            return
        }
        item = it
        mode = Mode.DIRECT
        val startMs = route.startMs ?: if (route.fromStart) 0L else state.offline.positionOf(it.id)
        lastPosMs = startMs
        request = PlaybackRequest(
            url = url, startPositionMs = startMs, title = it.name ?: "", key = "${it.id}-${attempt++}",
            chapters = api.chaptersOf(it), // сцены прочитаны из MKV при сканировании
        )
    }

    private fun start() {
        if (offline) return startOffline()
        state.scope.launch {
            try {
                val it = api.item(route.itemId)
                item = it
                val info = api.playbackInfo(it.id)
                val source = info.mediaSources.firstOrNull()
                mediaSourceId = source?.id ?: it.id
                playSessionId = info.playSessionId
                mediaStreams = source?.mediaStreams?.takeIf { s -> s.isNotEmpty() }
                    ?: it.mediaSources.firstOrNull()?.mediaStreams ?: emptyList()
                val startMs = route.startMs
                    ?: if (route.fromStart) 0L else (it.userData?.playbackPositionTicks ?: 0L) / JellyfinApi.TICKS_PER_MS
                lastPosMs = startMs
                // Android сразу идёт через HLS-переупаковку: сцены и перемотка работают всегда, без пробного запуска.
                // ПК (VLC) перематывает MKV сам — играет файл напрямую.
                mode = when {
                    state.forceTranscode || state.quality != Quality.ORIGINAL -> Mode.TRANSCODE
                    state.platform.isDesktop || state.directPlay -> Mode.DIRECT
                    else -> Mode.REMUX
                }
                request = PlaybackRequest(
                    url = buildUrl(),
                    startPositionMs = startMs,
                    title = title(it),
                    key = "${it.id}-${attempt++}",
                    chapters = api.chaptersOf(it),
                )
                api.reportStart(report())
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            }
        }
    }

    private fun title(it: BaseItem): String =
        if (it.isEpisode) "${it.seriesName ?: ""} · ${it.episodeLabel ?: ""} ${it.name ?: ""}" else it.name ?: ""

    private fun buildUrl(): String {
        val id = item?.id ?: route.itemId
        return when (mode) {
            Mode.DIRECT -> api.directStreamUrl(id, mediaSourceId, playSessionId)
            Mode.REMUX -> api.remuxUrl(id, mediaSourceId, playSessionId, audioStreamIndex = audioIndex)
            Mode.TRANSCODE -> {
                val q = state.quality
                if (q == Quality.ORIGINAL) api.transcodeUrl(id, mediaSourceId, playSessionId, audioStreamIndex = audioIndex)
                else api.transcodeUrl(id, mediaSourceId, playSessionId, maxBitrate = q.bitrate, maxHeight = q.maxHeight, audioStreamIndex = audioIndex)
            }
        }
    }

    /** Список звуковых дорожек из данных сервера (для выбора в приложении, когда в потоке одна). */
    override fun serverAudioTracks(): List<TrackOption> {
        if (offline) return emptyList()
        // В прямом воспроизведении (ПК/прямой режим) файл идёт целиком — дорожки выбирает
        // сам плеер мгновенно. Серверный список нужен только для HLS, где в потоке одна.
        if (mode == Mode.DIRECT) return emptyList()
        val aud = mediaStreams.filter { it.type == "Audio" }
        if (aud.size < 2) return emptyList() // одна дорожка — выбирать нечего, пусть решает плеер
        val defIdx = (aud.firstOrNull { it.isDefault } ?: aud.first()).index
        val cur = if (audioIndex >= 0) audioIndex else defIdx
        // Первая дорожка — встроенная, оригинальная; остальные добавлены пользователем.
        val origIndex = aud.first().index
        return aud.map { s ->
            // Тег языка; "und" (не указан) считаем отсутствующим.
            val code = s.language?.trim()?.takeIf { it.isNotBlank() && !it.equals("und", true) }
            // Язык с большой буквы: по-русски из списка, иначе сырой тег с заглавной.
            val lang = langRu(code) ?: code?.replaceFirstChar { it.uppercase() }
            val label = when {
                // Оригинал: «Оригинал (Английский)». Если язык не указан (und/пусто) —
                // по умолчанию английский, т.к. материал в основном англоязычный.
                s.index == origIndex -> "Оригинал (${lang ?: "Английский"})"
                // Добавленные дорожки: их название как есть.
                !s.title.isNullOrBlank() -> s.title!!
                // Название не задано — берём язык (по-русски, иначе тег с большой буквы).
                else -> lang ?: "Дорожка ${s.index}"
            }
            TrackOption(
                id = s.index.toString(),
                label = label,
                selected = s.index == cur,
            )
        }
    }

    /** Код языка дорожки (eng, ru, fra...) -> название на русском; null — если неизвестно/пусто. */
    private fun langRu(code: String?): String? = when (code?.trim()?.lowercase()) {
        "en", "eng" -> "Английский"
        "ru", "rus" -> "Русский"
        "fr", "fra", "fre" -> "Французский"
        "de", "ger", "deu" -> "Немецкий"
        "es", "spa" -> "Испанский"
        "it", "ita" -> "Итальянский"
        "pt", "por" -> "Португальский"
        "pl", "pol" -> "Польский"
        "uk", "ukr" -> "Украинский"
        "ja", "jpn" -> "Японский"
        "zh", "chi", "zho" -> "Китайский"
        "ko", "kor" -> "Корейский"
        "tr", "tur" -> "Турецкий"
        "ar", "ara" -> "Арабский"
        "hi", "hin" -> "Хинди"
        "nl", "dut", "nld" -> "Нидерландский"
        "sv", "swe" -> "Шведский"
        "cs", "cze", "ces" -> "Чешский"
        "ro", "rum", "ron" -> "Румынский"
        "hu", "hun" -> "Венгерский"
        "el", "gre", "ell" -> "Греческий"
        "th", "tha" -> "Тайский"
        "vi", "vie" -> "Вьетнамский"
        "he", "heb" -> "Иврит"
        "fa", "per", "fas" -> "Персидский"
        else -> null
    }

    /** Выбор дорожки: перезапуск потока с нужной дорожкой, с того же места. */
    override fun onServerAudio(id: String) {
        if (offline) return
        val idx = id.toIntOrNull() ?: return
        if (idx == audioIndex) return
        audioIndex = idx
        if (item != null) {
            val r = report()
            state.scope.launch { api.reportStopped(r) }
            playSessionId = null
        }
        // Напрямую (один файл целиком) дорожку сервером не сменить — переходим на HLS.
        if (mode == Mode.DIRECT) mode = Mode.REMUX
        val r = request ?: return
        request = r.copy(url = buildUrl(), startPositionMs = lastPosMs, key = "${route.itemId}-${attempt++}")
        state.scope.launch { api.reportStart(report()) }
    }

    private fun report() = PlaybackReport(
        itemId = item?.id ?: route.itemId,
        mediaSourceId = mediaSourceId,
        playSessionId = playSessionId,
        positionTicks = lastPosMs * JellyfinApi.TICKS_PER_MS,
        isPaused = lastPaused,
        playMethod = when (mode) {
            Mode.DIRECT -> "DirectPlay"
            Mode.REMUX -> "DirectStream"
            Mode.TRANSCODE -> "Transcode"
        },
    )

    override fun onProgress(positionMs: Long, durationMs: Long, isPaused: Boolean) {
        lastPosMs = positionMs
        lastDurMs = durationMs
        if (offline) {
            state.offline.savePosition(route.itemId, positionMs, durationMs)
            return
        }
        val pauseChanged = isPaused != lastPaused
        lastPaused = isPaused
        ticksSinceReport++
        if (ticksSinceReport >= 10 || pauseChanged) {
            ticksSinceReport = 0
            val r = report()
            state.scope.launch { api.reportProgress(r) }
        }
    }

    override fun onEnded() {
        val it = item
        if (offline) {
            state.offline.markWatched(route.itemId)
            stopped = true
            state.back()
            return
        }
        stop()
        if (it != null && it.isEpisode && state.autoNextEpisode) {
            state.scope.launch {
                val next = runCatching { api.nextEpisodeAfter(it) }.getOrNull()
                if (next != null) state.replaceTop(Route.Player(next.id, fromStart = true))
                else state.back()
            }
        } else {
            state.back()
        }
    }

    override fun onError(message: String) {
        val r = request
        val next = when (mode) {
            Mode.DIRECT -> Mode.REMUX      // сначала пробуем без перекодирования видео
            Mode.REMUX -> Mode.TRANSCODE   // затем полное перекодирование
            Mode.TRANSCODE -> null
        }
        if (r != null && next != null && !state.platform.isDesktop && !offline) {
            switchMode(next)
        } else {
            error = "Ошибка воспроизведения: $message"
        }
    }

    override fun onUnseekable() {
        if (offline) return // без сервера переупаковать нельзя
        if (mode == Mode.DIRECT && !state.platform.isDesktop) switchMode(Mode.REMUX)
    }

    private fun switchMode(m: Mode) {
        val r = request ?: return
        mode = m
        request = r.copy(url = buildUrl(), startPositionMs = lastPosMs, key = "${route.itemId}-${attempt++}")
    }

    override val quality: Quality? get() = if (offline) null else state.quality

    /** Смена качества прямо в плеере: перезапуск потока с того же места, выбор запоминается */
    override fun onQuality(q: Quality) {
        if (offline || q == state.quality) return
        state.updateQuality(q)
        val m = when {
            q != Quality.ORIGINAL || state.forceTranscode -> Mode.TRANSCODE
            state.platform.isDesktop || state.directPlay -> Mode.DIRECT
            else -> Mode.REMUX
        }
        if (item != null) {
            val r = report()
            state.scope.launch { api.reportStopped(r) }
            playSessionId = null
        }
        switchMode(m)
        state.scope.launch { api.reportStart(report()) }
    }

    override fun onBack() {
        state.back()
    }

    fun stop() {
        if (stopped || item == null) return
        stopped = true
        if (offline) {
            state.offline.savePosition(route.itemId, lastPosMs, lastDurMs)
            state.offline.flush()
            return
        }
        val r = report()
        state.scope.launch { api.reportStopped(r) }
    }
}

@Composable
fun PlayerScreen(state: AppState, route: Route.Player) {
    val model = state.model(route) { PlayerModel(state, route) }
    DisposableEffect(model) {
        state.platform.setPlayerMode(true)
        onDispose {
            state.platform.setPlayerMode(false)
            model.stop()
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val req = model.request
        when {
            model.error != null -> MessageBox(model.error ?: "", actionText = "Назад") { state.back() }
            req == null -> LoadingBox()
            else -> key(req.key) {
                var control by remember { mutableStateOf<PlayerControl?>(null) }
                state.platform.VideoSurface(req, model, { control = it }, Modifier.fillMaxSize())
                PlayerOverlay(req, control, model, state.platform)
            }
        }
    }
}
