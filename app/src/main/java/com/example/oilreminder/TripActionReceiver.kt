package com.example.oilreminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** بيستقبل ضغطة الزرار في إشعار "مين بيسوق؟". */
class TripActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val choice = intent.getStringExtra("choice") ?: return
        Tracker.choose(ctx, choice)
    }
}
