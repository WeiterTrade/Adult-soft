package com.adultaristocrat.cinema

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily

/** Простое хранилище ключ-значение (SharedPreferences / java.util.prefs) */
interface KeyValueStore {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}

/** Сцена (глава MKV) */
data class Chapter(val name: String, val startMs: Long, val imageUrl: String?)

/** Что именно воспроизводить */
data class PlaybackRequest(
    val url: String,
    val startPositionMs: Long,
    val title: String,
    /** Меняется при каждой новой загрузке (например, переход на перекодирование) */
    val key: String,
    val chapters: List<Chapter> = emptyList(),
)

/** События от плеера платформы в общий код */
interface PlayerEvents {
    fun onProgress(positionMs: Long, durationMs: Long, isPaused: Boolean)
    fun onEnded()
    fun onError(message: String)
    fun onBack()
    /** Файл нельзя перематывать напрямую (например, MKV без индекса) — нужен HLS */
    fun onUnseekable() {}
    /** Текущее качество (null — выбор недоступен, например офлайн-файл) */
    val quality: Quality? get() = null
    fun onQuality(q: Quality) {}
    /**
     * Звуковые дорожки из данных сервера. Нужны, когда в HLS-потоке идёт одна дорожка
     * (так сделано ради плавности на облаке): список берём не из потока, а из сведений
     * о файле. Пусто — значит выбор делать через плеер (c.audioTracks).
     */
    fun serverAudioTracks(): List<TrackOption> = emptyList()
    /** Выбор дорожки из серверного списка — перезапуск потока с нужной дорожкой, с того же места */
    fun onServerAudio(id: String) {}
}

/** Дорожка звука или субтитров */
data class TrackOption(val id: String, val label: String, val selected: Boolean)

/** Управление плеером платформы из общего интерфейса */
interface PlayerControl {
    val positionMs: Long
    val durationMs: Long
    val isPlaying: Boolean
    val isBuffering: Boolean
    fun togglePause()
    fun seekTo(ms: Long)
    fun audioTracks(): List<TrackOption>
    fun selectAudio(id: String)
    /** Первый вариант — «Выключены» с id = "off" */
    fun subtitleTracks(): List<TrackOption>
    fun selectSubtitle(id: String)
    /** Как вписывать картинку в экран */
    fun setScaleMode(mode: ScaleMode) {}
}

/** Режимы картинки: как в VLC — вписать, заполнить экран (обрезка краёв), растянуть */
enum class ScaleMode(val title: String) {
    FIT("Вписать"),
    FILL("Заполнить"),
    STRETCH("Растянуть"),
}

data class AppFonts(val body: FontFamily, val brand: FontFamily)

/** Всё, что отличается между Android и ПК */
interface Platform {
    val deviceName: String
    /** Номер сборки (с GitHub: 1.0.<номер запуска>) — чтобы видеть, что стоит новая версия */
    val appVersion: String get() = AppConfig.VERSION
    val deviceId: String
    /** Android TV (управление пультом) */
    val isTv: Boolean
    val isDesktop: Boolean
    val store: KeyValueStore
    val fonts: AppFonts
    val currentYear: Int
    /** Текущее время, мс */
    fun nowMillis(): Long
    /** Сегодняшняя дата в виде 2026-11-11 */
    val todayIso: String

    /** Местные дата и время устройства (часовой пояс человека): год, месяц 1–12, день, час, минута, секунда */
    fun localNow(): IntArray

    /** Вшитые настройки сборки (JSON EmbeddedConfig) из файла установки — см. ServerConfig */
    fun embeddedConfig(): String? = null

    /** Автообновление и создание личного установщика (null — не поддерживается) */
    val updater: Updater? get() = null

    /** Android: новогоднее поздравление-уведомление в полночь (разрешение и будильник). На ПК ничего не делает. */
    fun prepareNewYearNotification() {}

    /** Android: разрешение и будильник для уведомления «Новинки недели». На ПК ничего не делает. */
    fun prepareWeeklyNews() {}

    fun openUrl(url: String)

    /** Полноэкранный режим для плеера */
    fun setPlayerMode(enabled: Boolean)

    /** Логотип кинотеатра (встроен в приложение) */
    @Composable
    fun logoPainter(): androidx.compose.ui.graphics.painter.Painter? = null

    /** Офлайн-библиотека в сетевых папках (SMB) */
    val offlineEngine: com.adultaristocrat.cinema.offline.OfflineEngine? get() = null

    /** ПК: работа с файлами на компьютере — скачивание библиотеки (null — не поддерживается) */
    val fileStore: LocalFileStore? get() = null

    /** ПК: выбор папки на компьютере (null — отменено или не поддерживается) */
    suspend fun pickFolder(title: String): String? = null

    /** Файлы в личной папке приложения (офлайн-библиотека и т.п.) */
    fun readFile(name: String): String? = null
    fun writeFile(name: String, text: String) {}

    /** Подключены ли наушники (Bluetooth или проводные). Меняется само — это состояние Compose. */
    val headphonesConnected: Boolean get() = false
    val headphonesName: String? get() = null

    /** Кнопка наушников: включить Bluetooth / открыть подключение устройств */
    fun onHeadphonesClick() {}

    /** Полный экран по кнопке (только ПК) */
    val canToggleFullscreen: Boolean get() = false
    val isFullscreen: Boolean get() = false
    fun toggleFullscreen() {}

    /**
     * Только картинка видео (без кнопок). Кнопки и сцены рисует общий код.
     * Когда плеер готов, платформа отдаёт управление через [onControl].
     */
    @Composable
    fun VideoSurface(
        request: PlaybackRequest,
        events: PlayerEvents,
        onControl: (PlayerControl?) -> Unit,
        modifier: Modifier,
    )
}

/** Файлы на компьютере (Windows, Linux) — для скачивания библиотеки */
interface LocalFileStore {
    /** Склеить путь из частей (разделитель системы) */
    fun join(vararg parts: String): String
    /** Размер файла или -1, если его нет */
    fun size(path: String): Long
    fun writeText(path: String, text: String)
    /**
     * Скачать файл (докачка с места обрыва через «.part»).
     * Ошибка HTTP — исключение [HttpStatusError].
     */
    suspend fun download(url: String, path: String, onProgress: (done: Long, total: Long) -> Unit)
    fun openFolder(path: String)

    // Для докачки перекодированного видео по частям (HLS)
    suspend fun getText(url: String): String
    suspend fun getBytes(url: String): ByteArray
    /** Дописать в конец файла (создаёт файл и папки) */
    fun append(path: String, bytes: ByteArray)
    /** Обрезать файл до размера (недокачанный кусок после обрыва) */
    fun truncate(path: String, size: Long)
    fun readText(path: String): String?
    fun delete(path: String)
    fun rename(from: String, to: String)
}

class HttpStatusError(val code: Int) : Exception("HTTP $code")
