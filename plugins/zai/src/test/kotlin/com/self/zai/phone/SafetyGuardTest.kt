package com.self.zai.phone

import com.self.zai.data.SettingsStore
import com.self.zai.model.AppSettings
import com.self.zai.model.ThemeMode
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SafetyGuardTest {
    @get:Rule
    val settingsDirectory = TemporaryFolder()

    @Test
    fun `long runs allow 500 consecutive screen observations`() = runTest {
        val guard = SafetyGuard()
        val settings = AppSettings()
        for (step in 1..500) {
            val toolName = if (step % 2 == 0) "screenshot" else "read_screen"
            val verdict = guard.evaluate(
                callId = "observation-$step",
                toolName = toolName,
                args = JSONObject(),
                humanLabel = toolName,
                settings = settings,
                activePackage = "com.example.target",
                ownPackage = "com.self.zai",
                targetElement = null,
            )
            assertNull("Expected $toolName to be allowed at step $step", verdict)
        }
        assertNull(guard.pendingConfirmation.value)
    }

    @Test
    fun `tap inside Zai is blocked without terminating the run`() = runTest {
        val guard = SafetyGuard()
        val verdict = checkNotNull(guard.evaluate(
            callId = "self-tap",
            toolName = "tap",
            args = JSONObject(),
            humanLabel = "Tap",
            settings = AppSettings(),
            activePackage = "com.self.zai",
            ownPackage = "com.self.zai",
            targetElement = null,
        ))

        assertTrue(verdict.block)
        assertFalse(verdict.terminate)
        assertNull(guard.pendingConfirmation.value)
    }

    @Test
    fun `sensitive action follows the user confirmation decision`() = runTest {
        val guard = SafetyGuard()
        for (allow in listOf(false, true)) {
            val callId = "sensitive-$allow"
            val verdict = async(start = CoroutineStart.UNDISPATCHED) {
                guard.evaluate(
                    callId = callId,
                    toolName = "open_uri",
                    args = JSONObject().put("uri", "tel:5550100"),
                    humanLabel = "Open phone dialer",
                    settings = AppSettings(),
                    activePackage = "com.example.target",
                    ownPackage = "com.self.zai",
                    targetElement = null,
                )
            }

            assertEquals(callId, guard.pendingConfirmation.value?.callId)
            assertFalse(verdict.isCompleted)
            guard.resolveConfirmation(callId, allow)

            val result = verdict.await()
            if (allow) {
                assertNull(result)
            } else {
                val blocked = checkNotNull(result)
                assertTrue(blocked.block)
                assertFalse(blocked.terminate)
            }
            assertNull(guard.pendingConfirmation.value)
        }
    }

    @Test
    fun `legacy settings ignore the old step limit and retain saved preferences`() {
        settingsDirectory.newFile("zai_settings.json").writeText(
            """{"themeMode":"DARK","maxStepsPerRun":40}""",
        )

        val store = SettingsStore(settingsDirectory.root)

        assertEquals(AppSettings(themeMode = ThemeMode.DARK), store.settings.value)
    }
}
