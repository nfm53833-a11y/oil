package com.example.oilreminder

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

object Scheduler {

    private const val PREFS = "oil_alarms"
    private const val KEY = "alarms"
    const val CHANNEL_ID = "oil_reminders"

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                ctx.getString(R.string.channel_name),
                NotificationManager.IMPORTANCE_HIGH
            )
            nm.createNotificationChannel(ch)
        }
    }

    /** يستبدل كل التنبيهات المجدولة بالقائمة الجديدة (JSON array جاي من الصفحة). */
    fun replaceAll(ctx: Context, json: String) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        runCatching { cancelAll(ctx, prefs.getString(KEY, "[]") ?: "[]") }
        prefs.edit().putString(KEY, json).apply()
        runCatching { scheduleAll(ctx, json) }
    }

    /** بيتنادى بعد إعادة تشغيل الموبايل أو تغيير المنطقة الزمنية. */
    fun rescheduleFromStore(ctx: Context) {
        val json = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "[]") ?: "[]"
        runCatching { scheduleAll(ctx, json) }
    }

    private fun cancelAll(ctx: Context, json: String) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val arr = JSONArray(json)
        for (i in 0 until arr.length()) {
            val id = arr.getJSONObject(i).getInt("id")
            val pi = PendingIntent.getBroadcast(
                ctx, id, Intent(ctx, AlarmReceiver::class.java),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                am.cancel(pi)
                pi.cancel()
            }
        }
    }

    private fun scheduleAll(ctx: Context, json: String) {
        val arr = JSONArray(json)
        for (i in 0 until arr.length()) scheduleOne(ctx, arr.getJSONObject(i))
    }

    fun scheduleOne(ctx: Context, o: JSONObject) {
        val id = o.getInt("id")
        val repeat = o.optBoolean("repeatWeekly", false)
        var at = o.getLong("at")
        val now = System.currentTimeMillis()

        if (repeat) {
            val cal = Calendar.getInstance().apply { timeInMillis = at }
            while (cal.timeInMillis <= now) cal.add(Calendar.DAY_OF_YEAR, 7)
            at = cal.timeInMillis
        } else if (at <= now) {
            return
        }

        val intent = Intent(ctx, AlarmReceiver::class.java).apply {
            putExtra("id", id)
            putExtra("title", o.optString("title"))
            putExtra("body", o.optString("body"))
            putExtra("repeat", repeat)
            putExtra("at", at)
        }
        val pi = PendingIntent.getBroadcast(
            ctx, id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val am = ctx.getSystemService(AlarmManager::class.java)
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    @SuppressLint("MissingPermission")
    fun show(ctx: Context, id: Int, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return

        ensureChannel(ctx)
        val open = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif)
            .setColor(0xFFFFB800.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }
}
