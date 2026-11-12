package com.hyypucs.y2sync.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hyypucs.y2sync.worker.WorkScheduler

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            WorkScheduler.schedulePeriodicWork(context)
        }
    }
}
