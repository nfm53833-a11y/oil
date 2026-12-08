package com.example.oilreminder

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

/** بيشتغل بس أثناء الرحلة: بياخد قراءات الموقع ويجمّع المسافة. */
class TripService : Service() {

    private lateinit var client: FusedLocationProviderClient
    private var last: Location? = null
    private var started = false

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            for (loc in result.locations) handle(loc)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        client = LocationServices.getFusedLocationProviderClient(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Tracker.ensureChannels(this)
        try {
            ServiceCompat.startForeground(
                this, Tracker.ID_TRACK, Tracker.trackNotification(this),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!TripStore.tripActive(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!started) {
            started = true
            val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5000L)
                .setMinUpdateIntervalMillis(3000L)
                .setMinUpdateDistanceMeters(5f)
                .build()
            try {
                client.requestLocationUpdates(req, callback, Looper.getMainLooper())
            } catch (e: SecurityException) {
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun handle(loc: Location) {
        if (!TripStore.tripActive(this)) return
        if (loc.hasAccuracy() && loc.accuracy > 30f) return    // قراءة ضعيفة

        val prev = last
        last = loc
        if (prev == null) return

        val d = prev.distanceTo(loc)
        val dt = (loc.time - prev.time) / 1000.0
        if (dt <= 0.0) return
        if (d / dt > 70.0) return                              // قفزة مش منطقية (أكتر من 250 كم/س)
        if (d < 4f) return                                     // ضوضاء GPS
        if (loc.hasSpeed() && loc.speed < 0.8f) return         // واقف
        TripStore.addMeters(this, d)
    }

    override fun onDestroy() {
        try {
            client.removeLocationUpdates(callback)
        } catch (e: Exception) {
        }
        super.onDestroy()
    }
}
