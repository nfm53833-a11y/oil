package com.example.oilreminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** يرجّع التنبيهات المجدولة واكتشاف القيادة بعد إعادة تشغيل الموبايل أو تحديث التطبيق. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Scheduler.rescheduleFromStore(ctx)
        if (TripStore.enabled(ctx)) Tracker.register(ctx)
    }
}
