package com.self.phonetodo.service

import android.app.KeyguardManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.self.phonetodo.model.PhoneTodoRuntimeHost
import com.self.toolbox.pluginapi.findToolboxService
import com.self.phonetodo.reminder.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Silent background listener service for unlock detection, top unlock capsule, and screen-time tracking.
 * Runs cleanly without posting any persistent notification in the shade or lock screen.
 */
class PhoneTodoForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var receiverRegistered = false
    private var unlockProbeJob: Job? = null

    @Volatile
    private var awaitingUnlock: Boolean = false

    @Volatile
    private var lastUnlockHandledAt: Long = 0L

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val host = findToolboxService<PhoneTodoRuntimeHost>() ?: return
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    awaitingUnlock = true
                    unlockProbeJob?.cancel()
                    host.onScreenOff()
                }

                Intent.ACTION_USER_PRESENT -> {
                    handlePhoneUnlocked(host)
                }

                Intent.ACTION_SCREEN_ON -> {
                    host.syncReminders(fireMissed = true)
                    // Probe keyguard state on Xiaomi HyperOS in case direct fingerprint unlock
                    // or no-lock-screen bypasses ACTION_USER_PRESENT
                    probeKeyguardUnlock(host)
                }
            }
        }
    }

    private fun probeKeyguardUnlock(host: PhoneTodoRuntimeHost) {
        unlockProbeJob?.cancel()
        unlockProbeJob = scope.launch {
            val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            repeat(56) { idx ->
                delay(if (idx == 0) 200L else 350L)
                if (!awaitingUnlock) return@launch
                if (!pm.isInteractive) return@launch
                if (!km.isKeyguardLocked) {
                    handlePhoneUnlocked(host)
                    return@launch
                }
            }
        }
    }

    @Synchronized
    private fun handlePhoneUnlocked(host: PhoneTodoRuntimeHost) {
        val now = System.currentTimeMillis()
        if (now - lastUnlockHandledAt < 2_000L) return
        lastUnlockHandledAt = now
        awaitingUnlock = false
        unlockProbeJob?.cancel()
        host.onPhoneUnlocked(now)
    }

    override fun onCreate() {
        super.onCreate()
        _isRunning.value = true
        NotificationHelper.ensureChannels(this)
        val host = findToolboxService<PhoneTodoRuntimeHost>()

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        awaitingUnlock = !pm.isInteractive || km.isKeyguardLocked
        host?.ensureUsageActiveIfInteractive(pm.isInteractive && !km.isKeyguardLocked)

        registerScreenReceiver()
        startPeriodicTick()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        _isRunning.value = true
        return START_STICKY
    }

    override fun onDestroy() {
        _isRunning.value = false
        unlockProbeJob?.cancel()
        if (receiverRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            receiverRegistered = false
        }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun registerScreenReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        receiverRegistered = true
    }

    private fun startPeriodicTick() {
        scope.launch {
            while (isActive) {
                delay(60_000L)
                findToolboxService<PhoneTodoRuntimeHost>()?.onPeriodicTick()
            }
        }
    }

    companion object {
        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            runCatching {
                val intent = Intent(context, PhoneTodoForegroundService::class.java)
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, PhoneTodoForegroundService::class.java))
            }
        }
    }
}
