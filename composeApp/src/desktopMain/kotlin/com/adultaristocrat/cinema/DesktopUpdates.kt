package com.adultaristocrat.cinema

import java.io.File
import java.util.concurrent.TimeUnit
import javax.swing.filechooser.FileSystemView
import kotlin.system.exitProcess

/**
 * ПК: обновление и личный установщик.
 *  • Windows — тихий запуск нового установщика Inno Setup (он закроет программу, обновит и запустит снова);
 *  • Linux — пакет .deb / .rpm через системное окно ввода пароля (pkexec), портативная версия — распаковка поверх.
 */
class DesktopUpdateHooks : UpdateHooks {
    private val os = (System.getProperty("os.name") ?: "").lowercase()
    private val isWindows = os.contains("win")
    private val isWin7 = isWindows && (System.getProperty("os.version") ?: "").startsWith("6.")

    /** Файл запуска (jpackage) и папка ресурсов программы */
    private val appPath: File? = System.getProperty("jpackage.app-path")?.takeIf { it.isNotBlank() }?.let(::File)
    private val resourcesDir: File? = System.getProperty("compose.application.resources.dir")?.takeIf { it.isNotBlank() }?.let(::File)

    /** Корень программы: Windows — папка установки, Linux — папка с bin/ и lib/ */
    val appRoot: File? = when {
        isWindows -> appPath?.parentFile ?: resourcesDir?.parentFile?.parentFile
        else -> appPath?.parentFile?.parentFile ?: resourcesDir?.parentFile?.parentFile?.parentFile
    }

    private val linuxKind: String by lazy {
        val root = appRoot?.absolutePath.orEmpty()
        when {
            root.startsWith("/opt/") && File("/usr/bin/dpkg").exists() -> "deb"
            root.startsWith("/opt/") -> "rpm"
            else -> "targz"
        }
    }

    override fun matches(assetName: String): Boolean = when {
        isWindows -> assetName.endsWith("-setup.exe") && assetName.contains(if (isWin7) "win7" else "win10-11")
        linuxKind == "deb" -> assetName.endsWith(".deb")
        linuxKind == "rpm" -> assetName.endsWith(".rpm")
        else -> assetName.endsWith("-linux-x64.tar.gz")
    }

    private val hasDpkgDeb: Boolean get() = File("/usr/bin/dpkg-deb").exists()

    override fun personalMatches(assetName: String): Boolean = when {
        isWindows -> matches(assetName)
        hasDpkgDeb -> assetName.endsWith(".deb")
        else -> assetName.endsWith("-linux-x64.tar.gz")
    }

    override val workDir: File get() = File(System.getProperty("java.io.tmpdir"), "AdultAristocrat-updates").apply { mkdirs() }

    override val personalNeedsDownload = true

    /** Windows: настройки в конце установщика. На Linux их хранит сама программа в настройках пользователя */
    override fun embed(file: File, payload: String) {
        if (isWindows) appendPayload(file, payload)
    }

    private fun appendPayload(installer: File, payload: String) {
        val data = payload.toByteArray(Charsets.UTF_8)
        installer.appendBytes(data + data.size.toString().padStart(8, '0').toByteArray() + "AA-SERVER-PAYLD!".toByteArray())
    }

    // ---------------- Установка ----------------

    override fun installFile(file: File) {
        if (isWindows) {
            val perUser = appRoot?.absolutePath?.let { p ->
                val local = System.getenv("LOCALAPPDATA").orEmpty()
                local.isNotBlank() && p.startsWith(local, ignoreCase = true)
            } ?: false
            ProcessBuilder(
                file.absolutePath, "/SILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/CLOSEAPPLICATIONS",
                if (perUser) "/CURRENTUSER" else "/ALLUSERS",
            ).start()
            // Установщик сам запустит новую версию
            Thread.sleep(1500)
            exitProcess(0)
        }
        val f = file.absolutePath.replace("'", "'\\''")
        val cmd = when (linuxKind) {
            "deb" -> listOf("pkexec", "sh", "-c", "apt-get install -y --allow-downgrades '$f' || dpkg -i '$f'")
            "rpm" -> listOf("pkexec", "rpm", "-U", "--force", file.absolutePath)
            else -> {
                val root = appRoot ?: error("не найдена папка программы")
                listOf("tar", "-xzf", file.absolutePath, "-C", root.parentFile.absolutePath)
            }
        }
        val p = ProcessBuilder(cmd).inheritIO().start()
        if (!p.waitFor(15, TimeUnit.MINUTES) || p.exitValue() != 0) error("установка отменена или не удалась")
        appPath?.let { runCatching { ProcessBuilder(it.absolutePath).start() } }
        exitProcess(0)
    }

    // ---------------- Личный установщик ----------------

    /** Рабочий стол пользователя (на Windows — с учётом переноса в OneDrive) */
    private fun desktopDir(): File {
        if (isWindows) {
            runCatching { FileSystemView.getFileSystemView().homeDirectory }.getOrNull()?.takeIf { it.isDirectory }?.let { return it }
        } else {
            runCatching {
                val p = ProcessBuilder("xdg-user-dir", "DESKTOP").start()
                p.inputStream.bufferedReader().readText().trim().takeIf { p.waitFor() == 0 && it.isNotBlank() }
            }.getOrNull()?.let(::File)?.takeIf { it.isDirectory }?.let { return it }
        }
        val home = File(System.getProperty("user.home"))
        return listOf(File(home, "Desktop"), File(home, "Рабочий стол")).firstOrNull { it.isDirectory } ?: home
    }

    private fun tag(payload: String): String {
        val server = Regex("\"server\"\\s*:\\s*\"([^\"]*)\"").find(payload)?.groupValues?.get(1).orEmpty()
        return server.substringAfter("://").substringBefore('/').substringBefore(':')
            .filter { it.isLetterOrDigit() || it == '.' || it == '-' }.ifBlank { "server" }
    }

    private fun run(vararg cmd: String) {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        if (!p.waitFor(10, TimeUnit.MINUTES) || p.exitValue() != 0) error("${cmd.first()}: ${out.takeLast(300)}")
    }

    override fun makePersonal(original: File?, payload: String): String {
        val src = original ?: error("нет исходного установщика")
        val desk = desktopDir()
        val t = tag(payload)
        if (isWindows) {
            // Установщик + настройки в конце файла; при установке он запишет их в server.cfg
            val out = File(desk, "AdultAristocrat-$t-${if (isWin7) "win7" else "win10-11"}-setup.exe")
            src.copyTo(out, overwrite = true)
            appendPayload(out, payload)
            return out.absolutePath
        }
        val tmp = File(workDir, "personal-" + System.currentTimeMillis()).apply { mkdirs() }
        try {
            if (src.name.endsWith(".deb")) {
                // Пакет .deb с файлом server.cfg в папке ресурсов программы
                run("dpkg-deb", "-R", src.absolutePath, tmp.absolutePath)
                val res = tmp.walkTopDown().firstOrNull { it.isDirectory && it.path.endsWith("lib/app/resources") }
                    ?: tmp.walkTopDown().first { it.isDirectory && it.path.endsWith("lib/app") }.resolve("resources").apply { mkdirs() }
                File(res, "server.cfg").writeText(payload)
                val out = File(desk, "adult-aristocrat-$t.deb")
                runCatching { run("dpkg-deb", "--root-owner-group", "-b", tmp.absolutePath, out.absolutePath) }
                    .getOrElse { run("dpkg-deb", "-b", tmp.absolutePath, out.absolutePath) }
                return out.absolutePath
            }
            // Портативная версия: архив с server.cfg внутри
            run("tar", "-xzf", src.absolutePath, "-C", tmp.absolutePath)
            val top = tmp.listFiles()?.firstOrNull { it.isDirectory } ?: error("архив пустой")
            val res = File(top, "lib/app/resources").apply { mkdirs() }
            File(res, "server.cfg").writeText(payload)
            val out = File(desk, "AdultAristocrat-$t-linux-x64.tar.gz")
            run("tar", "-czf", out.absolutePath, "-C", tmp.absolutePath, top.name)
            return out.absolutePath
        } finally {
            tmp.deleteRecursively()
        }
    }

    /** Вшитые настройки: server.cfg в папке ресурсов (Linux) или рядом с программой (Windows) */
    fun readEmbedded(): String? = listOfNotNull(
        resourcesDir?.let { File(it, "server.cfg") },
        appRoot?.let { File(it, "server.cfg") },
        appRoot?.let { File(it, "lib/app/resources/server.cfg") },
    ).firstOrNull { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }
}
