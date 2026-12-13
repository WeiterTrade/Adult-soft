package com.adultaristocrat.uploader

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * AA Загрузчик: выбрать архив проекта (zip) → «Выгрузить» →
 * всё содержимое одним коммитом попадает в репозиторий GitHub, и GitHub сам начинает сборку.
 * Как перетащить файлы на сайте GitHub, только с телефона и одной кнопкой.
 */
class MainActivity : Activity() {
    private val scope: CoroutineScope = MainScope()
    private val prefs by lazy { getSharedPreferences("uploader", Context.MODE_PRIVATE) }

    private lateinit var repoField: EditText
    private lateinit var branchField: EditText
    private lateinit var tokenField: EditText
    private lateinit var fileLabel: TextView
    private lateinit var replaceBox: CheckBox
    private lateinit var uploadBtn: Button
    private lateinit var actionsBtn: Button
    private lateinit var progress: ProgressBar
    private lateinit var log: TextView
    private lateinit var logScroll: ScrollView

    private var zipUri: Uri? = null
    private var job: Job? = null

    private val red = Color.rgb(229, 9, 20)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    // ---------------- Экран ----------------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun box(color: Int, radius: Int = 12, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun field(hint: String, value: String, password: Boolean = false) = EditText(this).apply {
        this.hint = hint
        setText(value)
        setSingleLine(true)
        setTextColor(Color.WHITE)
        setHintTextColor(Color.GRAY)
        background = box(Color.rgb(26, 0, 0), stroke = Color.rgb(90, 0, 0))
        setPadding(dp(14), dp(12), dp(14), dp(12))
        inputType = if (password) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    }

    private fun button(text: String, primary: Boolean, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 16f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.WHITE)
        background = box(if (primary) red else Color.rgb(38, 38, 38))
        setOnClickListener { onClick() }
    }

    private fun label(text: String, size: Float = 13f, color: Int = Color.LTGRAY) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
    }

    private fun buildUi() {
        window.statusBarColor = Color.BLACK
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(24), dp(18), dp(18))
            setBackgroundColor(Color.BLACK)
        }
        fun add(v: View, top: Int = 10) {
            col.addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) })
        }
        add(label("AA Загрузчик", 24f, red).apply { setTypeface(typeface, Typeface.BOLD) }, 0)
        add(label("Выгружает архив проекта в репозиторий GitHub одним нажатием — GitHub сам начнёт сборку."), 4)

        repoField = field("владелец/репозиторий", prefs.getString("repo", "") ?: "")
        branchField = field("ветка (main)", prefs.getString("branch", "main") ?: "main")
        tokenField = field("токен GitHub (ghp_… или github_pat_…)", prefs.getString("token", "") ?: "", password = true)
        add(label("Репозиторий"), 16); add(repoField, 4)
        add(label("Ветка"), 10); add(branchField, 4)
        add(label("Токен доступа"), 10); add(tokenField, 4)
        add(label("Токен: GitHub → Settings → Developer settings → Personal access tokens. Права: repo и workflow (или для нового вида токена: Contents, Workflows — Read and write; Actions — Read). Хранится только на этом телефоне.", 11f, Color.GRAY), 4)

        fileLabel = label("Архив не выбран", 14f, Color.WHITE)
        add(button("Выбрать архив (.zip)", false) { pickZip() }, 18)
        add(fileLabel, 6)

        replaceBox = CheckBox(this).apply {
            text = "Полностью заменить: удалить из репозитория файлы, которых нет в архиве"
            setTextColor(Color.LTGRAY)
            isChecked = prefs.getBoolean("replace", true)
        }
        add(replaceBox, 10)

        uploadBtn = button("Выгрузить", true) { upload() }
        add(uploadBtn, 14)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(red)
        }
        add(progress, 10)
        actionsBtn = button("Открыть сборки (Actions)", false) {
            val repo = repoField.text.toString().trim()
            if (repo.isNotEmpty()) startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/$repo/actions")))
        }
        add(actionsBtn, 10)

        log = label("", 12f, Color.rgb(200, 200, 200)).apply { typeface = Typeface.MONOSPACE }
        logScroll = ScrollView(this).apply {
            addView(log)
            background = box(Color.rgb(16, 16, 16))
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        col.addView(logScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(12) })

        setContentView(ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(Color.BLACK)
            addView(col)
        })
        col.minimumHeight = resources.displayMetrics.heightPixels
    }

    private fun say(text: String) {
        log.append(text + "\n")
        logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
    }

    // ---------------- Выбор архива ----------------

    private fun pickZip() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
        }
        startActivityForResult(i, REQ_PICK)
    }

    @Deprecated("Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK && resultCode == RESULT_OK) data?.data?.let { setZip(it) }
    }

    private fun handleIntent(i: Intent?) {
        val uri: Uri? = when (i?.action) {
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
            Intent.ACTION_VIEW -> i.data
            else -> null
        }
        uri?.let { setZip(it) }
    }

    private fun setZip(uri: Uri) {
        zipUri = uri
        val name = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) "${c.getString(0)} · ${c.getLong(1) / 1024} КБ" else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "архив"
        fileLabel.text = "📦 $name"
    }

    // ---------------- Выгрузка ----------------

    private fun upload() {
        val repo = repoField.text.toString().trim().removePrefix("https://github.com/").trim('/')
        val branch = branchField.text.toString().trim().ifEmpty { "main" }
        val token = tokenField.text.toString().trim()
        val uri = zipUri
        when {
            !repo.contains('/') -> return say("⚠ Укажите репозиторий в виде владелец/название")
            token.isEmpty() -> return say("⚠ Укажите токен GitHub")
            uri == null -> return say("⚠ Выберите архив")
        }
        if (job?.isActive == true) return
        prefs.edit().putString("repo", repo).putString("branch", branch).putString("token", token)
            .putBoolean("replace", replaceBox.isChecked).apply()
        log.text = ""
        uploadBtn.isEnabled = false
        val gh = GitHub(token, repo)
        val replace = replaceBox.isChecked
        job = scope.launch {
            try {
                say("Читаю архив…")
                val files = withContext(Dispatchers.IO) { readZip(uri!!) }
                if (files.isEmpty()) throw Exception("Архив пустой")
                say("Файлов в архиве: ${files.size}")
                if (files.keys.none { it == "settings.gradle.kts" || it == "gradlew" }) {
                    say("⚠ В корне архива нет gradlew / settings.gradle.kts — это точно архив проекта?")
                }

                say("Подключаюсь к $repo ($branch)…")
                val head = withContext(Dispatchers.IO) { gh.headCommit(branch) }
                val baseTree = withContext(Dispatchers.IO) { gh.commitTree(head) }
                val existing = withContext(Dispatchers.IO) { gh.treeBlobs(baseTree) }

                // Загружаем только изменённые файлы — сравниваем по отпечатку, как это делает git
                val changed = files.filter { (path, bytes) -> existing[path] != gitBlobSha(bytes) }
                val removed = if (replace) existing.keys.filter { it !in files } else emptyList()
                say("Изменено: ${changed.size}, без изменений: ${files.size - changed.size}" + if (replace) ", удалить: ${removed.size}" else "")
                if (changed.isEmpty() && removed.isEmpty()) {
                    say("✅ В репозитории уже всё так же, как в архиве. Нечего выгружать.")
                    return@launch
                }

                val shas = HashMap<String, String>()
                files.forEach { (p, b) -> if (p !in changed) shas[p] = gitBlobSha(b) }
                var done = 0
                val sem = Semaphore(6)
                withContext(Dispatchers.IO) {
                    changed.map { (path, bytes) ->
                        async {
                            sem.withPermit {
                                val sha = gh.createBlob(bytes)
                                synchronized(shas) { shas[path] = sha }
                                withContext(Dispatchers.Main) {
                                    done++
                                    progress.progress = done * 900 / changed.size
                                    if (done % 10 == 0 || done == changed.size) say("  загружено $done из ${changed.size}")
                                }
                            }
                        }
                    }.awaitAll()
                }

                say("Создаю коммит…")
                val tree = withContext(Dispatchers.IO) {
                    gh.createTree(shas.map { (p, s) -> Triple(p, s, if (isExecutable(p)) "100755" else "100644") },
                        base = if (replace) null else baseTree)
                }
                val msg = "Обновление из AA Загрузчика: " + (fileLabel.text.toString().removePrefix("📦 ").substringBefore(" · "))
                val commit = withContext(Dispatchers.IO) { gh.createCommit(msg, tree, head) }
                withContext(Dispatchers.IO) { gh.moveBranch(branch, commit) }
                progress.progress = 1000
                say("✅ Выгружено! Коммит ${commit.take(7)}. GitHub начинает сборку…")
                watchBuild(gh, commit)
            } catch (e: Exception) {
                say("❌ Ошибка: ${e.message ?: e}")
            } finally {
                uploadBtn.isEnabled = true
            }
        }
    }

    /** Следим за сборкой: в очереди → идёт → готово / ошибка */
    private suspend fun watchBuild(gh: GitHub, sha: String) {
        var last = ""
        repeat(120) {
            delay(15_000)
            if (!scope.isActive) return
            val runs = runCatching { withContext(Dispatchers.IO) { gh.runsFor(sha) } }.getOrNull() ?: return@repeat
            if (runs.isEmpty()) return@repeat
            val state = runs.joinToString { (name, status, result) ->
                "$name: " + when {
                    status != "completed" -> if (status == "queued") "в очереди" else "идёт"
                    result == "success" -> "✅ готово"
                    result == "skipped" -> "пропущено"
                    else -> "❌ ошибка"
                }
            }
            if (state != last) {
                say("Сборка — $state")
                last = state
            }
            if (runs.all { it.second == "completed" }) {
                say(if (runs.all { it.third == "success" || it.third == "skipped" }) "🎉 Сборка завершена. Файлы — в выпуске «latest»." else "Есть ошибки — нажмите «Открыть сборки».")
                return
            }
        }
    }

    private fun readZip(uri: Uri): Map<String, ByteArray> {
        val raw = LinkedHashMap<String, ByteArray>()
        contentResolver.openInputStream(uri)!!.use { input ->
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val name = e.name.replace('\\', '/')
                    if (!e.isDirectory && !name.startsWith("__MACOSX/") && !name.endsWith(".DS_Store") && !name.contains("../")) {
                        raw[name] = zip.readBytes()
                    }
                    zip.closeEntry()
                }
            }
        }
        // Архив с одной папкой внутри (aa-cinema/…) — берём содержимое этой папки
        val tops = raw.keys.map { it.substringBefore('/') }.toSet()
        if (tops.size == 1 && raw.keys.all { it.contains('/') }) {
            val p = tops.first() + "/"
            return raw.mapKeys { it.key.removePrefix(p) }
        }
        return raw
    }

    private fun isExecutable(path: String) = path == "gradlew" || path.endsWith(".sh")

    companion object {
        private const val REQ_PICK = 1

        /** Отпечаток файла как у git — чтобы не грузить то, что не изменилось */
        fun gitBlobSha(bytes: ByteArray): String {
            val md = MessageDigest.getInstance("SHA-1")
            md.update("blob ${bytes.size}\u0000".toByteArray())
            md.update(bytes)
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

/** Минимальный клиент GitHub API (Git Data + Actions) */
private class GitHub(private val token: String, private val repo: String) {
    private fun call(method: String, path: String, body: JSONObject? = null): String {
        val c = URL("https://api.github.com/repos/$repo$path").openConnection() as HttpURLConnection
        setMethod(c, method)
        c.setRequestProperty("Authorization", "Bearer $token")
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        c.connectTimeout = 20_000
        c.readTimeout = 120_000
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.use { String(it.readBytes()) } ?: ""
        if (code !in 200..299) {
            val msg = runCatching { JSONObject(text).optString("message") }.getOrDefault(text.take(200))
            throw Exception(
                when (code) {
                    401 -> "токен неверный или просрочен"
                    403 -> "нет прав ($msg). Нужны права repo и workflow"
                    404 -> "репозиторий или ветка не найдены (или у токена нет к ним доступа)"
                    422 -> "GitHub отклонил запрос: $msg"
                    else -> "HTTP $code: $msg"
                }
            )
        }
        return text
    }

    /** PATCH: Android его поддерживает; на всякий случай — запасной путь через отражение */
    private fun setMethod(c: HttpURLConnection, method: String) {
        try {
            c.requestMethod = method
        } catch (e: java.net.ProtocolException) {
            var cls: Class<*>? = c.javaClass
            while (cls != null) {
                runCatching { cls!!.getDeclaredField("method").apply { isAccessible = true }.set(c, method) }
                cls = cls.superclass
            }
        }
    }

    fun headCommit(branch: String): String =
        JSONObject(call("GET", "/git/ref/heads/$branch")).getJSONObject("object").getString("sha")

    fun commitTree(commit: String): String =
        JSONObject(call("GET", "/git/commits/$commit")).getJSONObject("tree").getString("sha")

    /** Все файлы ветки: путь → отпечаток */
    fun treeBlobs(tree: String): Map<String, String> {
        val arr = JSONObject(call("GET", "/git/trees/$tree?recursive=1")).getJSONArray("tree")
        val out = HashMap<String, String>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.getString("type") == "blob") out[o.getString("path")] = o.getString("sha")
        }
        return out
    }

    fun createBlob(bytes: ByteArray): String {
        val body = JSONObject().put("content", Base64.encodeToString(bytes, Base64.NO_WRAP)).put("encoding", "base64")
        return JSONObject(call("POST", "/git/blobs", body)).getString("sha")
    }

    fun createTree(entries: List<Triple<String, String, String>>, base: String?): String {
        val arr = JSONArray()
        entries.forEach { (path, sha, mode) -> arr.put(JSONObject().put("path", path).put("mode", mode).put("type", "blob").put("sha", sha)) }
        val body = JSONObject().put("tree", arr)
        if (base != null) body.put("base_tree", base)
        return JSONObject(call("POST", "/git/trees", body)).getString("sha")
    }

    fun createCommit(message: String, tree: String, parent: String): String {
        val body = JSONObject().put("message", message).put("tree", tree).put("parents", JSONArray().put(parent))
        return JSONObject(call("POST", "/git/commits", body)).getString("sha")
    }

    fun moveBranch(branch: String, sha: String) {
        call("PATCH", "/git/refs/heads/$branch", JSONObject().put("sha", sha).put("force", false))
    }

    /** Сборки по коммиту: (название, статус, результат) */
    fun runsFor(sha: String): List<Triple<String, String, String>> {
        val arr = JSONObject(call("GET", "/actions/runs?head_sha=$sha")).getJSONArray("workflow_runs")
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Triple(o.optString("name"), o.optString("status"), o.optString("conclusion"))
        }
    }
}
