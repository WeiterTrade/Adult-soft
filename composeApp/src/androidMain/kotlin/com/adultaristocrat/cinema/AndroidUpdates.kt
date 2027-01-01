package com.adultaristocrat.cinema

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import java.io.File

/** Имя файла по адресу сервера: http://kino.example.ru:8096 → kino.example.ru */
internal fun serverTag(payload: String): String {
    val server = Regex("\"server\"\\s*:\\s*\"([^\"]*)\"").find(payload)?.groupValues?.get(1).orEmpty()
    val host = server.substringAfter("://").substringBefore('/').substringBefore(':')
    return host.filter { it.isLetterOrDigit() || it == '.' || it == '-' }.ifBlank { "server" }
}

/** Android: обновление через системный установщик, личный APK — в «Загрузки» */
class AndroidUpdateHooks(private val activity: Activity) : UpdateHooks {
    override fun matches(assetName: String) = assetName.startsWith("AdultAristocrat-android") && assetName.endsWith(".apk")

    override val workDir: File get() = File(activity.cacheDir, "updates").apply { mkdirs() }

    override val personalNeedsDownload = false

    override fun embed(file: File, payload: String) {
        val tmp = File(workDir, "embed.apk")
        ApkPayload.write(file, tmp, payload)
        file.delete()
        if (!tmp.renameTo(file)) error("не удалось сохранить файл")
    }

    override fun installFile(file: File) {
        if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) {
            activity.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            error("Разрешите установку из этого приложения, вернитесь и нажмите «Установить» ещё раз")
        }
        val installer = activity.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val id = installer.createSession(params)
        installer.openSession(id).use { s ->
            s.openWrite("base.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                s.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pi = PendingIntent.getBroadcast(activity, 3030, Intent(activity, UpdateInstallReceiver::class.java), flags)
            s.commit(pi.intentSender)
        }
    }

    override fun makePersonal(original: File?, payload: String): String {
        val src = File(activity.applicationInfo.sourceDir)
        val tmp = File(workDir, "personal.apk")
        ApkPayload.write(src, tmp, payload)
        val name = "AdultAristocrat-${serverTag(payload)}.apk"
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = activity.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("не удалось создать файл в «Загрузках»")
            val out = activity.contentResolver.openOutputStream(uri) ?: error("не удалось записать файл")
            out.use { o -> tmp.inputStream().use { it.copyTo(o) } }
        } else {
            if (Build.VERSION.SDK_INT >= 23 &&
                activity.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
            ) {
                activity.runOnUiThread { activity.requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 3031) }
                error("разрешите доступ к памяти и нажмите ещё раз")
            }
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            dir.mkdirs()
            tmp.copyTo(File(dir, name), overwrite = true)
        }
        tmp.delete()
        return "Загрузки/$name"
    }
}

/** Ответ системного установщика: показать окно «Установить?» */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999) != PackageInstaller.STATUS_PENDING_USER_ACTION) return
        val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }
        confirm?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
