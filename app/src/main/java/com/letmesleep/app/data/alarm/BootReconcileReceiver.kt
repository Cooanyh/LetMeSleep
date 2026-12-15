package com.letmesleep.app.data.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.letmesleep.app.LetMeSleepApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReconcileReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.i(TAG, "Reconciling sessions on ${intent.action}")
        val app = context.applicationContext as? LetMeSleepApp ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.container.restSessionManager.reconcileOnStartupOrSystemChange()
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "BootReconcileReceiver"
    }
}
