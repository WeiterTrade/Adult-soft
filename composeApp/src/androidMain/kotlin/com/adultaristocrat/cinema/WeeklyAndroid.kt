package com.adultaristocrat.cinema

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONObject

/**
 * Уведомление «Новинки недели»: воскресенье, 9:00 по местному времени, даже если приложение закрыто.
 * Названий в нём нет, а на заблокированном экране оно не показывается совсем.
 */
object WeeklyAndroid {
    const val ACTION = "com.adultaristocrat.cinema.WEEKLY_NEWS"
    private const val CHANNEL = "weekly_news"
    private const val HOUR = 3600_000L

    private fun prefs(c: Context) = c.getSharedPreferences("aa_cinema", Context.MODE_PRIVATE)

    private fun piFlags(): Int =
        PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)

    private fun allowed(c: Context) = Build.VERSION.SDK_INT < 33 ||
        c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** При запуске приложения: поставить будильник и один раз попросить разрешение на уведомления */
    fun prepare(activity: Activity, askAgain: Boolean = false) {
        val p = prefs(activity)
        if (p.getString(WeeklyNews.K_ON, null) == "0" || p.getString("token", null).isNullOrBlank()) return
        if (p.getString(WeeklyNews.K_LAST, null) == null) {
            p.edit().putString(WeeklyNews.K_LAST, System.currentTimeMillis().toString()).apply()
        }
        schedule(activity)
        if (Build.VERSION.SDK_INT >= 33 && !allowed(activity) && (askAgain || !p.getBoolean("weeklyAsked", false))) {
            p.edit().putBoolean("weeklyAsked", true).apply()
            activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2029)
        }
    }

    /** Будильник на ближайшее воскресенье 9:00 (или на [at] — повтор, если не было интернета) */
    fun schedule(context: Context, at: Long = WeeklyNews.nextSunday9(System.currentTimeMillis())) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = PendingIntent.getBroadcast(
            context, 2029, Intent(context, NewYearReceiver::class.java).setAction(ACTION), piFlags(),
        )
        runCatching {
            when {
                Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms() ->
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                Build.VERSION.SDK_INT >= 23 -> am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                else -> am.setExact(AlarmManager.RTC_WAKEUP, at, pi)
            }
        }
    }

    /** Сработал будильник: спросить сервер в фоне и показать уведомление */
    fun onAlarm(context: Context, result: BroadcastReceiver.PendingResult) {
        Thread {
            try {
                tick(context)
            } catch (_: Exception) {
                schedule(context)
            } finally {
                result.finish()
            }
        }.start()
    }

    private fun tick(context: Context) {
        val p = prefs(context)
        val now = System.currentTimeMillis()
        schedule(context) // следующая неделя; ниже может замениться повтором через час
        if (p.getString(WeeklyNews.K_ON, null) == "0" || !allowed(context)) return
        val token = p.getString("token", null)?.takeIf { it.isNotBlank() } ?: return
        val uid = p.getString("userId", null)?.takeIf { it.isNotBlank() } ?: return
        val last = p.getString(WeeklyNews.K_LAST, null)?.toLongOrNull() ?: return
        if (!WeeklyNews.due(last, now)) return
        val locked = runCatching { JSONObject(p.getString("embeddedConfig", null) ?: "{}").optString("server") }.getOrNull()
        val server = locked?.takeIf { it.isNotBlank() } ?: p.getString("server", null)?.takeIf { it.isNotBlank() } ?: return
        val n = WeeklyNews.count(server, uid, token, last)
        if (n == null) {
            // Нет связи: пробуем каждый час до вечера, ночью не беспокоим
            if (LocalClock.now()[3] < 20) schedule(context, now + HOUR)
            return
        }
        if (n > 0) show(context, WeeklyNews.text(n))
        p.edit().putString(WeeklyNews.K_LAST, now.toString()).apply()
    }

    private fun show(context: Context, text: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Новинки недели", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { lockscreenVisibility = Notification.VISIBILITY_SECRET },
            )
        }
        val open = (context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(context, MainActivity::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL) else Notification.Builder(context)
        val n = b.setSmallIcon(R.drawable.ic_stat_news)
            .setContentTitle("Новинки недели")
            .setContentText(text)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setContentIntent(PendingIntent.getActivity(context, 2030, open, piFlags()))
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(2029, n) }
    }
}
