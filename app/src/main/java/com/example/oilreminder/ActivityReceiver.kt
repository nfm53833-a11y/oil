package com.example.oilreminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity

/** بيستقبل من أندرويد إن المستخدم دخل أو خرج من مركبة. */
class ActivityReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (!ActivityTransitionResult.hasResult(intent)) return
        val result = ActivityTransitionResult.extractResult(intent) ?: return
        for (e in result.transitionEvents) {
            if (e.activityType != DetectedActivity.IN_VEHICLE) continue
            if (e.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER) {
                Tracker.onEnter(ctx)
            } else if (e.transitionType == ActivityTransition.ACTIVITY_TRANSITION_EXIT) {
                Tracker.onExit(ctx)
            }
        }
    }
}
