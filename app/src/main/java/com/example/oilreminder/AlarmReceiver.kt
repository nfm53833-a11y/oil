package com.example.oilreminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.json.JSONObject

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val id = intent.getIntExtra("id", 0)
        val title = intent.getStringExtra("title") ?: return
        val body = intent.getStringExtra("body") ?: ""

        Scheduler.show(ctx, id, title, body)

        // التذكير الأسبوعي بيتجدد لنفسه بعد ما يشتغل
        if (intent.getBooleanExtra("repeat", false)) {
            Scheduler.scheduleOne(
                ctx,
                JSONObject()
                    .put("id", id)
                    .put("title", title)
                    .put("body", body)
                    .put("at", intent.getLongExtra("at", 0L))
                    .put("repeatWeekly", true)
            )
        }
    }
}
