package com.fluxengine.app.background

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Device boot → schedule [RecoveryWorker] (§11 device restart recovery). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_LOCKED_BOOT_COMPLETED
        ) {
            RecoveryWorker.enqueue(context)
        }
    }
}
