package com.self.phonetodo.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.self.phonetodo.model.PhoneTodoRuntimeHost

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val host = context.applicationContext as? PhoneTodoRuntimeHost ?: return
        host.syncReminders(fireMissed = true)
        if (host.isKeepAliveServiceEnabled()) {
            PhoneTodoForegroundService.start(context)
        }
    }
}
