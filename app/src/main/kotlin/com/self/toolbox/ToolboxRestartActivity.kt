package com.self.toolbox

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process

/**
 * Lightweight ProcessPhoenix-style helper activity running in a dedicated `:phoenix` process.
 *
 * Calling `startActivity()` and `Process.killProcess(myPid())` from the SAME process kills the
 * newly launched activity before it renders, leaving the user on the launcher home screen.
 * Starting this transparent helper activity while the main app is in the foreground transfers
 * foreground launch privilege to `:phoenix`, allowing it to terminate the old main process and
 * reliably launch a fresh main process with newly installed `.tbx` DEX classes.
 */
class ToolboxRestartActivity : Activity() {

    private var restartScheduled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        if (restartScheduled) return
        restartScheduled = true

        val mainPid = intent.getIntExtra(EXTRA_MAIN_PID, -1)
        val nextIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_NEXT_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_NEXT_INTENT)
        } ?: packageManager.getLaunchIntentForPackage(packageName)
            ?: Intent(this, ToolboxActivity::class.java)

        // 1. Kill the old main process while this `:phoenix` activity is resumed in the foreground
        if (mainPid > 0 && mainPid != Process.myPid()) {
            runCatching { Process.killProcess(mainPid) }
        }

        // 2. Give ActivityManager a brief moment to reap the old process, then spawn a fresh main process
        val handler = Handler(Looper.getMainLooper())
        handler.postDelayed({
            runCatching {
                nextIntent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TASK,
                )
                startActivity(nextIntent)
            }
            finishAndRemoveTask()
            disableExitTransition()
            handler.postDelayed({
                Process.killProcess(Process.myPid())
            }, 300L)
        }, 180L)
    }

    private fun disableExitTransition() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        private const val EXTRA_MAIN_PID = "toolbox_restart_main_pid"
        private const val EXTRA_NEXT_INTENT = "toolbox_restart_next_intent"
        private const val PROCESS_SUFFIX = ":phoenix"

        fun isRestartHelperProcess(): Boolean =
            runCatching { Application.getProcessName().endsWith(PROCESS_SUFFIX) }
                .getOrDefault(false)

        fun trigger(context: Context) {
            val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
                ?: Intent(context, ToolboxActivity::class.java)
            launchIntent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK,
            )

            val helperIntent = Intent(context, ToolboxRestartActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                putExtra(EXTRA_MAIN_PID, Process.myPid())
                putExtra(EXTRA_NEXT_INTENT, launchIntent)
            }

            Handler(Looper.getMainLooper()).postDelayed({
                val started = runCatching {
                    context.startActivity(helperIntent)
                    true
                }.getOrDefault(false)
                if (!started) {
                    Process.killProcess(Process.myPid())
                }
            }, 200L)
        }
    }
}
