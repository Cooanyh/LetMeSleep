package com.letmesleep.app.data.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

class BootReconcileReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.i(TAG, "Received reconcile broadcast: ${intent.action}")
    }

    companion object {
        private const val TAG = "BootReconcileReceiver"
    }
}
