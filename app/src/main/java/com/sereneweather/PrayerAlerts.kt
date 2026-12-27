package com.sereneweather

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal object PrayerAlerts {
    private const val PREFS = "prayer_alerts"
    private const val CHANNEL = "prayer_times"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_TIMES = "times"
    private const val KEY_TIME_ZONE = "time_zone"
    private val format = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

    fun isEnabled(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    fun notificationsAvailable(context: Context): Boolean {
        if (!context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun enable(context: Context, prayers: List<Prayer>, timeZone: ZoneId) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ENABLED, true)
            .putString(KEY_TIMES, prayers.filter { it.name != "Sunrise" }.joinToString("|") { "${it.name}~${it.time}" })
            .putString(KEY_TIME_ZONE, timeZone.id)
            .apply()
        createChannel(context)
        scheduleAll(context, prayers, timeZone)
    }

    fun disable(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, false).apply()
        (0..5).forEach { cancel(context, it) }
    }

    fun restoreAfterReboot(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ENABLED, false)) return
        val prayers = prefs.getString(KEY_TIMES, "").orEmpty().split('|').mapNotNull { entry ->
            val parts = entry.split('~', limit = 2)
            if (parts.size == 2) Prayer(parts[0], parts[1]) else null
        }
        val timeZone = runCatching { ZoneId.of(prefs.getString(KEY_TIME_ZONE, ZoneId.systemDefault().id)) }.getOrDefault(ZoneId.systemDefault())
        scheduleAll(context, prayers, timeZone)
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Prayer reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Daily reminders at prayer times. Set an Azan audio file as this channel's sound in Android notification settings."
            })
        }
    }

    private fun scheduleAll(context: Context, prayers: List<Prayer>, timeZone: ZoneId) {
        prayers.filter { it.name != "Sunrise" }.forEachIndexed { index, prayer -> schedule(context, index, prayer.name, prayer.time, timeZone, false) }
    }

    private fun schedule(context: Context, id: Int, name: String, time: String, timeZone: ZoneId, tomorrow: Boolean) {
        val prayerTime = runCatching { LocalTime.parse(time, format) }.getOrNull() ?: return
        val now = java.time.ZonedDateTime.now(timeZone)
        var at = now.toLocalDate().atTime(prayerTime).atZone(timeZone)
        if (tomorrow || !at.isAfter(now)) at = at.plusDays(1)
        val intent = Intent(context, PrayerAlarmReceiver::class.java).putExtra("id", id).putExtra("name", name).putExtra("time", time)
        val pending = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toInstant().toEpochMilli(), pending)
    }

    private fun cancel(context: Context, id: Int) {
        val intent = Intent(context, PrayerAlarmReceiver::class.java)
        val pending = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE) ?: return
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
        pending.cancel()
    }

    fun deliver(context: Context, id: Int, name: String, time: String) {
        if (!isEnabled(context)) return
        createChannel(context)
        val openApp = PendingIntent.getActivity(context, 700 + id, Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = android.app.Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("${name} prayer")
            .setContentText("It’s time for ${name} prayer · $time")
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(100 + id, notification)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val timeZone = runCatching { ZoneId.of(prefs.getString(KEY_TIME_ZONE, ZoneId.systemDefault().id)) }.getOrDefault(ZoneId.systemDefault())
        schedule(context, id, name, time, timeZone, true)
    }
}

class PrayerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        PrayerAlerts.deliver(context, intent.getIntExtra("id", 0), intent.getStringExtra("name") ?: "Prayer", intent.getStringExtra("time") ?: "")
    }
}

class BootRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) PrayerAlerts.restoreAfterReboot(context)
    }
}
