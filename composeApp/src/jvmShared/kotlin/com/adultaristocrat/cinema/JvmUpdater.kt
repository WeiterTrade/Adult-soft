package com.adultaristocrat.cinema

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Что умеет конкретная система: какой файл брать из релиза, как его поставить, куда сохранить свой установщик */
interface UpdateHooks {
    /** Подходит ли файл релиза этой системе */
    fun matches(assetName: String): Boolean
    /** Папка для скачанных обновлений */
    val workDir: File
    /** Поставить скачанный файл */
    fun installFile(file: File)
    /** Сделать личный установщик со вшитыми настройками из скачанного файла (или своего APK). Возвращает, куда сохранено. */
    fun makePersonal(original: File?, payload: String): String
    /** Для личного установщика нужен исходный файл из релиза (ПК). На Android берётся свой APK. */
    val personalNeedsDownload: Boolean
    /** Какой файл релиза взять за основу личного установщика */
    fun personalMatches(assetName: String): Boolean = matches(assetName)
    /** Вложить адрес сервера в скачанное обновление: в общем выпуске его нет */
    fun embed(file: File, payload: String) {}
}

/**
 * Автообновление через выпуск «latest» на GitHub открытого репозитория, без ключей.
 * Версия — из названия выпуска («Сборка 1.0.123»).
 */
class JvmUpdater(
    private val currentVersion: String,
    private val hooks: UpdateHooks,
) : Updater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val json = Json { ignoreUnknownKeys = true }

    override var status: UpdateStatus by mutableStateOf(UpdateStatus.Idle)
        private set
    override var personalStatus: String? by mutableStateOf(null)
        private set

    private var readyFile: File? = null
    /** Почему не удалось проверить — показываем в настройках */
    @Volatile private var lastError: String? = null
    private var busy = false

    private val repo get() = ServerConfig.updateRepo

    init {
        // Первая проверка через полминуты после запуска, дальше — раз в 6 часов
        scope.launch {
            delay(30_000)
            while (true) {
                check(false)
                delay(6 * 3600_000L)
            }
        }
    }

    private data class Asset(val id: Long, val name: String, val url: String, val size: Long)
    private data class Release(val version: String, val assets: List<Asset>)

    override fun check(manual: Boolean) {
        if (busy || repo.isBlank()) {
            if (manual && repo.isBlank()) status = UpdateStatus.Failed("Источник обновлений не настроен")
            return
        }
        if (status is UpdateStatus.Ready) return
        busy = true
        scope.launch {
            try {
                if (manual) status = UpdateStatus.Checking
                val rel = withContext(Dispatchers.IO) { latestRelease() }
                if (rel == null) {
                    if (manual) status = UpdateStatus.Failed("Не удалось проверить обновления: ${lastError ?: "в названии выпуска нет номера версии"}")
                    return@launch
                }
                if (compareVersions(rel.version, currentVersion) <= 0) {
                    if (manual) status = UpdateStatus.UpToDate
                    return@launch
                }
                val asset = rel.assets.firstOrNull { hooks.matches(it.name) }
                if (asset == null) {
                    if (manual) status = UpdateStatus.Failed("В новой версии ${rel.version} нет файла для этой системы")
                    return@launch
                }
                val file = File(hooks.workDir, asset.name)
                status = UpdateStatus.Downloading(rel.version, 0)
                withContext(Dispatchers.IO) {
                    download(asset, file) { p -> scope.launch { status = UpdateStatus.Downloading(rel.version, p) } }
                }
                if (!ServerConfig.isPublicBuild) {
                    withContext(Dispatchers.IO) { hooks.embed(file, ServerConfig.personalPayload(ServerConfig.lockedServer)) }
                }
                readyFile = file
                status = UpdateStatus.Ready(rel.version)
            } catch (e: Exception) {
                status = if (manual) UpdateStatus.Failed("Ошибка: ${e.message ?: e.javaClass.simpleName}") else UpdateStatus.Idle
            } finally {
                busy = false
            }
        }
    }

    override fun install() {
        val f = readyFile ?: return
        val ready = status
        scope.launch {
            try {
                withContext(Dispatchers.IO) { hooks.installFile(f) }
            } catch (e: Exception) {
                status = UpdateStatus.Failed(e.message ?: e.javaClass.simpleName)
                // Файл на месте — можно нажать «Установить» ещё раз
                delay(4000)
                status = ready
            }
        }
    }

    override fun createPersonalInstaller(server: String) {
        if (server.isBlank()) return
        scope.launch {
            try {
                personalStatus = "Создаю установщик…"
                val payload = ServerConfig.personalPayload(server)
                val path = withContext(Dispatchers.IO) {
                    var original: File? = null
                    if (hooks.personalNeedsDownload) {
                        val rel = latestRelease() ?: error("нет доступа к выпуску с установщиками")
                        val asset = rel.assets.firstOrNull { hooks.personalMatches(it.name) } ?: error("в выпуске нет установщика для этой системы")
                        original = File(hooks.workDir, "orig-" + asset.name)
                        if (!original.exists() || original.length() != asset.size) {
                            download(asset, original) { p -> scope.launch { personalStatus = "Скачиваю установщик… $p%" } }
                        }
                    }
                    hooks.makePersonal(original, payload)
                }
                personalStatus = "Готово: $path"
            } catch (e: Exception) {
                personalStatus = "Не получилось: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    // ---------------- GitHub ----------------

    private fun open(url: String, accept: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 20_000
            readTimeout = 60_000
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", "AdultAristocrat-Updater")
        }

    private fun latestRelease(): Release? {
        val c = open("https://api.github.com/repos/$repo/releases/tags/latest", "application/vnd.github+json")
        try {
            val code = c.responseCode
            lastError = when (code) {
                200 -> null
                403 -> "GitHub ограничил доступ (403), попробуйте позже"
                404 -> "нет доступа к $repo или в нём нет выпуска latest (404)"
                else -> "GitHub ответил $code"
            }
            if (code != 200) return null
            val o = json.parseToJsonElement(c.inputStream.bufferedReader().readText()).jsonObject
            val name = (o["name"]?.jsonPrimitive?.contentOrNull ?: "") + " " + (o["body"]?.jsonPrimitive?.contentOrNull ?: "")
            val version = Regex("""\d+\.\d+\.\d+""").find(name)?.value ?: return null
            val assets = o["assets"]?.jsonArray.orEmpty().map { it.jsonObject }.mapNotNull { a: JsonObject ->
                Asset(
                    id = a["id"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null,
                    name = a["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                    url = a["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                    size = a["size"]?.jsonPrimitive?.longOrNull ?: 0L,
                )
            }
            return Release(version, assets)
        } finally {
            c.disconnect()
        }
    }

    /** Скачивание файла выпуска: API перенаправляет на хранилище GitHub */
    private fun download(asset: Asset, dst: File, progress: (Int) -> Unit) {
        dst.parentFile?.mkdirs()
        var c = open(asset.url, "application/octet-stream")
        var hops = 0
        while (c.responseCode in 300..399 && hops < 5) {
            val loc = c.getHeaderField("Location") ?: break
            c.disconnect()
            c = open(loc, "application/octet-stream")
            hops++
        }
        try {
            if (c.responseCode != 200) error("сервер ответил ${c.responseCode}")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: asset.size
            val tmp = File(dst.parentFile, dst.name + ".part")
            c.inputStream.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    var done = 0L
                    var last = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val p = if (total > 0) (done * 100 / total).toInt() else 0
                        if (p != last) { last = p; progress(p) }
                    }
                }
            }
            if (total > 0 && tmp.length() != total) error("файл скачался не полностью")
            dst.delete()
            if (!tmp.renameTo(dst)) error("не удалось сохранить файл")
        } finally {
            c.disconnect()
        }
    }

    companion object {
        /** 1.0.123 против 1.0.99 → больше нуля */
        fun compareVersions(a: String, b: String): Int {
            val x = a.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
            val y = b.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(x.size, y.size)) {
                val d = (x.getOrNull(i) ?: 0) - (y.getOrNull(i) ?: 0)
                if (d != 0) return d
            }
            return 0
        }
    }
}
