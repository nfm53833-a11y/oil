package com.example.oilreminder

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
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
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionRequest
import com.google.android.gms.location.DetectedActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** منطق التتبع التلقائي: اكتشاف الركوب، سؤال "مين بيسوق؟"، وتسجيل الرحلة. */
object Tracker {

    const val CH_TRACK = "oil_tracking"
    const val CH_PROMPT = "oil_prompt"
    const val ID_TRACK = 9001
    const val ID_PROMPT = 9002
    const val ID_SAVED = 9003

    fun hasPerm(ctx: Context, p: String): Boolean =
        ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CH_TRACK) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CH_TRACK, "تتبع الرحلات", NotificationManager.IMPORTANCE_LOW)
            )
        }
        if (nm.getNotificationChannel(CH_PROMPT) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CH_PROMPT, "سؤال مين بيسوق", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    /** off = متوقف، perm = شغال بس ناقص إذن، on = شغال تمام */
    fun status(ctx: Context): String {
        if (!TripStore.enabled(ctx)) return "off"
        val q = Build.VERSION.SDK_INT >= 29
        val ok = hasPerm(ctx, Manifest.permission.ACCESS_FINE_LOCATION) &&
            (!q || hasPerm(ctx, Manifest.permission.ACTIVITY_RECOGNITION)) &&
            (!q || hasPerm(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION))
        return if (ok) "on" else "perm"
    }

    // ---------- تسجيل اكتشاف القيادة ----------
    private fun transitionPi(ctx: Context): PendingIntent {
        val i = Intent(ctx, ActivityReceiver::class.java)
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= 31) flags = flags or PendingIntent.FLAG_MUTABLE
        return PendingIntent.getBroadcast(ctx, 7, i, flags)
    }

    @SuppressLint("MissingPermission")
    fun register(ctx: Context) {
        try {
            val list = ArrayList<ActivityTransition>()
            list.add(
                ActivityTransition.Builder()
                    .setActivityType(DetectedActivity.IN_VEHICLE)
                    .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_ENTER)
                    .build()
            )
            list.add(
                ActivityTransition.Builder()
                    .setActivityType(DetectedActivity.IN_VEHICLE)
                    .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_EXIT)
                    .build()
            )
            ActivityRecognition.getClient(ctx)
                .requestActivityTransitionUpdates(ActivityTransitionRequest(list), transitionPi(ctx))
        } catch (e: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    fun unregister(ctx: Context) {
        try {
            ActivityRecognition.getClient(ctx).removeActivityTransitionUpdates(transitionPi(ctx))
        } catch (e: Exception) {
        }
    }

    // ---------- دورة حياة الرحلة ----------
    fun onEnter(ctx: Context) {
        if (!TripStore.enabled(ctx) || TripStore.tripActive(ctx)) return
        if (TripStore.vehicles(ctx).length() == 0) return
        ensureChannels(ctx)
        TripStore.startTrip(ctx)
        try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, TripService::class.java))
        } catch (e: Exception) {
        }
        showPrompt(ctx)
    }

    fun onExit(ctx: Context) {
        if (!TripStore.tripActive(ctx)) return
        ctx.stopService(Intent(ctx, TripService::class.java))
        finalizeTrip(ctx)
        NotificationManagerCompat.from(ctx).cancel(ID_PROMPT)
    }

    /** اختيار المستخدم من الإشعار: رقم المركبة أو "-" يعني مش أنا */
    fun choose(ctx: Context, choice: String) {
        NotificationManagerCompat.from(ctx).cancel(ID_PROMPT)
        if (!TripStore.tripActive(ctx)) return
        if (choice == "-") {
            ctx.stopService(Intent(ctx, TripService::class.java))
            TripStore.clearTrip(ctx)
        } else {
            TripStore.setTripVehicle(ctx, choice)
        }
    }

    private fun finalizeTrip(ctx: Context) {
        val km = TripStore.tripMeters(ctx) / 1000.0
        val vid = TripStore.tripVehicle(ctx)
        TripStore.clearTrip(ctx)
        if (km < 0.5) return          // رحلة قصيرة جدًا أو مفيش حركة
        if (vid == "-") return        // مش أنا
        if (vid == "?") {
            TripStore.addPending(ctx, km)
            Scheduler.show(
                ctx, ID_SAVED, "🚦 رحلة محتاجة تصنيف",
                "اتسجلت رحلة ${fmt(km)} كم. افتح التطبيق وحدد دي رحلة مين."
            )
            return
        }
        if (TripStore.addKm(ctx, vid, km)) {
            val name = TripStore.vehicle(ctx, vid)?.optString("name") ?: ""
            Scheduler.show(ctx, ID_SAVED, "✔ اتسجلت الرحلة", "$name: ضفت ${fmt(km)} كم للعداد")
            checkThreshold(ctx, vid)
        } else {
            TripStore.addPending(ctx, km)
        }
    }

    private fun fmt(km: Double): String = String.format(Locale.US, "%.1f", km)

    /** لو المركبة قربت أو عدّت ميعاد الزيت بالكيلومترات، يبعت تنبيه (مرة في اليوم). */
    private fun checkThreshold(ctx: Context, vid: String) {
        val v = TripStore.vehicle(ctx, vid) ?: return
        val interval = v.optDouble("intKm", 5000.0)
        val kmLeft = v.optDouble("lastKm", 0.0) + interval - v.optDouble("curKm", 0.0)
        val limit = Math.max(300.0, interval * 0.1)
        if (kmLeft > limit) return

        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        if (TripStore.lastNotifiedDay(ctx, vid) == today) return
        TripStore.setNotifiedDay(ctx, vid, today)

        val name = v.optString("name")
        val msg = if (kmLeft <= 0) "$name: وقت تغيير الزيت جه!"
        else "$name: قرّب ميعاد تغيير الزيت (باقي ${kmLeft.toInt()} كم)"
        val nid = (vid.toIntOrNull() ?: 1) * 10 + 3
        Scheduler.show(ctx, nid, "🛢️ تغيير الزيت", msg)
    }

    // ---------- الإشعارات ----------
    fun trackNotification(ctx: Context): Notification =
        NotificationCompat.Builder(ctx, CH_TRACK)
            .setSmallIcon(R.drawable.ic_notif)
            .setColor(0xFFFFB800.toInt())
            .setContentTitle("OilRemind")
            .setContentText("جاري تتبع رحلتك...")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    private fun actionPi(ctx: Context, code: Int, choice: String): PendingIntent {
        val i = Intent(ctx, TripActionReceiver::class.java).putExtra("choice", choice)
        return PendingIntent.getBroadcast(
            ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    @SuppressLint("MissingPermission")
    private fun showPrompt(ctx: Context) {
        if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val b = NotificationCompat.Builder(ctx, CH_PROMPT)
            .setSmallIcon(R.drawable.ic_notif)
            .setColor(0xFFFFB800.toInt())
            .setContentTitle("🚗 إنت راكب مركبة")
            .setContentText("مين بيسوق؟ اختار علشان أحسب الكيلومترات")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)

        val vs = TripStore.vehicles(ctx)
        val n = Math.min(2, vs.length())
        for (i in 0 until n) {
            val o = vs.getJSONObject(i)
            val icon = if (o.optString("type") == "car") "🚗 " else "🛵 "
            b.addAction(0, icon + o.optString("name"), actionPi(ctx, 100 + i, o.optString("id")))
        }
        b.addAction(0, "❌ مش أنا", actionPi(ctx, 99, "-"))
        NotificationManagerCompat.from(ctx).notify(ID_PROMPT, b.build())
    }
}
