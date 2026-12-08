package com.example.oilreminder

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** تخزين حالة التتبع: المركبات، الرحلة الحالية، الرحلات المعلقة، ودفتر الكيلومترات اللي لسه الصفحة ماخدتهاش. */
object TripStore {

    private fun p(ctx: Context) = ctx.getSharedPreferences("oil_trips", Context.MODE_PRIVATE)

    fun enabled(ctx: Context): Boolean = p(ctx).getBoolean("enabled", false)
    fun setEnabled(ctx: Context, v: Boolean) {
        p(ctx).edit().putBoolean("enabled", v).apply()
    }

    // ---------- المركبات (نسخة من اللي في الصفحة) ----------
    fun setVehicles(ctx: Context, json: String) {
        p(ctx).edit().putString("vehicles", json).apply()
    }

    fun vehicles(ctx: Context): JSONArray =
        try {
            JSONArray(p(ctx).getString("vehicles", "[]"))
        } catch (e: Exception) {
            JSONArray()
        }

    fun vehicle(ctx: Context, id: String): JSONObject? {
        val a = vehicles(ctx)
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            if (o.optString("id") == id) return o
        }
        return null
    }

    // ---------- الرحلة الحالية ----------
    fun tripActive(ctx: Context): Boolean = p(ctx).getBoolean("trip_active", false)
    fun tripMeters(ctx: Context): Float = p(ctx).getFloat("trip_meters", 0f)

    /** "?" = لسه ماختارش، "-" = مش أنا، غير كده يبقى رقم المركبة */
    fun tripVehicle(ctx: Context): String = p(ctx).getString("trip_vehicle", "?") ?: "?"

    fun startTrip(ctx: Context) {
        p(ctx).edit()
            .putBoolean("trip_active", true)
            .putFloat("trip_meters", 0f)
            .putString("trip_vehicle", "?")
            .apply()
    }

    fun setTripVehicle(ctx: Context, v: String) {
        p(ctx).edit().putString("trip_vehicle", v).apply()
    }

    fun addMeters(ctx: Context, m: Float) {
        p(ctx).edit().putFloat("trip_meters", tripMeters(ctx) + m).apply()
    }

    fun clearTrip(ctx: Context) {
        p(ctx).edit()
            .putBoolean("trip_active", false)
            .putFloat("trip_meters", 0f)
            .putString("trip_vehicle", "?")
            .apply()
    }

    // ---------- الكيلومترات ----------
    private fun ledger(ctx: Context): JSONArray =
        try {
            JSONArray(p(ctx).getString("ledger", "[]"))
        } catch (e: Exception) {
            JSONArray()
        }

    /** يضيف كيلومترات لمركبة: يحدّث النسخة المحلية ويسجلها في الدفتر علشان الصفحة تاخدها. */
    fun addKm(ctx: Context, vid: String, kmRaw: Double): Boolean {
        val km = Math.round(kmRaw * 10.0) / 10.0
        val a = vehicles(ctx)
        var found = false
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            if (o.optString("id") == vid) {
                o.put("curKm", o.optDouble("curKm", 0.0) + km)
                found = true
            }
        }
        if (!found) return false
        setVehicles(ctx, a.toString())
        val l = ledger(ctx)
        l.put(JSONObject().put("vid", vid).put("km", km))
        p(ctx).edit().putString("ledger", l.toString()).apply()
        return true
    }

    /** الصفحة بتنادي عليها: ترجّع الإضافات وتفضّي الدفتر. */
    fun takeAdds(ctx: Context): String {
        val s = p(ctx).getString("ledger", "[]") ?: "[]"
        p(ctx).edit().putString("ledger", "[]").apply()
        return s
    }

    // ---------- الرحلات المعلقة (ماحدش صنّفها) ----------
    private fun pending(ctx: Context): JSONArray =
        try {
            JSONArray(p(ctx).getString("pending", "[]"))
        } catch (e: Exception) {
            JSONArray()
        }

    fun pendingJson(ctx: Context): String = pending(ctx).toString()

    fun addPending(ctx: Context, kmRaw: Double) {
        val km = Math.round(kmRaw * 10.0) / 10.0
        val now = System.currentTimeMillis()
        val a = pending(ctx)
        a.put(JSONObject().put("id", now.toString()).put("km", km).put("ts", now))
        p(ctx).edit().putString("pending", a.toString()).apply()
    }

    /** vid فاضي = تجاهل الرحلة */
    fun resolvePending(ctx: Context, id: String, vid: String) {
        val a = pending(ctx)
        val out = JSONArray()
        var km = 0.0
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            if (o.optString("id") == id) km = o.optDouble("km", 0.0) else out.put(o)
        }
        p(ctx).edit().putString("pending", out.toString()).apply()
        if (vid.isNotEmpty() && km > 0) addKm(ctx, vid, km)
    }

    // ---------- منع تكرار تنبيه الكيلومترات في نفس اليوم ----------
    fun lastNotifiedDay(ctx: Context, vid: String): String = p(ctx).getString("nd_$vid", "") ?: ""
    fun setNotifiedDay(ctx: Context, vid: String, day: String) {
        p(ctx).edit().putString("nd_$vid", day).apply()
    }
}
