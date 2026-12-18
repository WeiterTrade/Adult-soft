package com.adultaristocrat.cinema

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/**
 * Новогоднее на Android:
 *  • значок приложения и баннер на ТВ с колпаком и гирляндами — с 13 декабря по 15 января;
 *  • уведомление-поздравление 1 января ровно в 0:00 по местному времени, даже если приложение закрыто.
 * Будильник ставится на ближайшее событие (13.12, 1.01, 16.01) и переставляется после перезагрузки
 * и смены часового пояса — поэтому полночь у каждого своя: на Чукотке, в Новосибирске, в Белгороде.
 */
object NewYearAndroid {
    private const val ACTION_TICK = "com.adultaristocrat.cinema.NEW_YEAR_TICK"
    private const val CHANNEL = "new_year"
    private const val PREFS = "new_year"

    private fun piFlags(): Int =
        PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)

    /** При запуске приложения: поставить будильник и (один раз за сезон) попросить разрешение на уведомления */
    fun prepare(activity: Activity) {
        schedule(activity)
        val t = LocalClock.now()
        val nearNewYear = (t[1] == 12 && t[2] >= 13) || (t[1] == 1 && t[2] == 1)
        if (Build.VERSION.SDK_INT >= 33 && nearNewYear &&
            activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val key = "asked_${t[0]}_${t[1]}"
            if (!prefs.getBoolean(key, false)) {
                prefs.edit().putBoolean(key, true).apply()
                activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2027)
            }
        }
    }

    /** Новогодний или обычный значок — по сегодняшней дате. Вызывать, когда приложение свёрнуто. */
    fun applyIcon(context: Context) {
        val t = LocalClock.now()
        val newYear = NewYear.inSeason(t[1], t[2])
        val pm = context.packageManager
        val pkg = context.packageName
        fun set(alias: String, on: Boolean) {
            val cn = ComponentName(pkg, "$pkg.$alias")
            val cur = runCatching { pm.getComponentEnabledSetting(cn) }
                .getOrDefault(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
            // «По умолчанию» = как в манифесте: обычный включён, новогодний выключен
            val curOn = when (cur) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> alias == "LauncherDefault"
                else -> false
            }
            if (curOn == on) return
            val want = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            runCatching { pm.setComponentEnabledSetting(cn, want, PackageManager.DONT_KILL_APP) }
        }
        // Сначала включаем нужный, потом выключаем другой — чтобы значок не пропал совсем
        if (newYear) {
            set("LauncherNewYear", true)
            set("LauncherDefault", false)
        } else {
            set("LauncherDefault", true)
            set("LauncherNewYear", false)
        }
    }

    /** Будильник на ближайшее событие: 13 декабря, 1 января или 16 января, 0:00 по местному времени */
    fun schedule(context: Context) {
        val y = LocalClock.now()[0]
        val now = System.currentTimeMillis()
        val next = listOf(
            LocalClock.midnightMillis(y, 1, 1), LocalClock.midnightMillis(y, 1, 16),
            LocalClock.midnightMillis(y, 12, 13), LocalClock.midnightMillis(y + 1, 1, 1),
        ).filter { it > now + 1000 }.minOrNull() ?: return
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = PendingIntent.getBroadcast(
            context, 2027, Intent(context, NewYearReceiver::class.java).setAction(ACTION_TICK), piFlags(),
        )
        runCatching {
            when {
                Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms() ->
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
                Build.VERSION.SDK_INT >= 23 -> am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
                else -> am.setExact(AlarmManager.RTC_WAKEUP, next, pi)
            }
        }
    }

    internal fun onTick(context: Context, action: String?) {
        val t = LocalClock.now()
        // Наступило 1 января (запас 3 часа — если телефон спал и система разбудила позже)
        if (action == ACTION_TICK && t[1] == 1 && t[2] == 1 && t[3] < 3) notifyGreeting(context, t[0])
        applyIcon(context)
        schedule(context)
    }

    private fun notifyGreeting(context: Context, year: Int) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getInt("notified", 0) == year) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Поздравления", NotificationManager.IMPORTANCE_HIGH))
        }
        val open = (context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent(context, MainActivity::class.java)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(context, 2028, open, piFlags())
        val text = NewYear.greetingText(year)
        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL)
        else Notification.Builder(context).setPriority(Notification.PRIORITY_HIGH)
        val n = b.setSmallIcon(R.drawable.ic_stat_newyear)
            .setContentTitle("С Новым $year годом!")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(2027, n) }
        prefs.edit().putInt("notified", year).apply()
    }
}

/** Будильник «Новый год», перезагрузка, смена времени или часового пояса */
class NewYearReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        if (intent?.action == WeeklyAndroid.ACTION) {
            WeeklyAndroid.onAlarm(app, goAsync())
            return
        }
        NewYearAndroid.onTick(app, intent?.action)
        // Перезагрузка, новый часовой пояс, обновление — будильник «Новинки недели» ставим заново
        WeeklyAndroid.schedule(app)
    }
}
