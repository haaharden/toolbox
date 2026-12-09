package com.self.phonetodo.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.self.phonetodo.model.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SettingsRepository internal constructor(private val dataDir: File) {
    constructor(context: Context) : this(File(context.filesDir, "phone-todo-data"))

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val lock = Any()
    private val store = DurableJsonFile(File(dataDir.apply { mkdirs() }, "settings.json"), json, AppSettings.serializer())
    private val githubTokenFile = File(dataDir, "github_token.enc")

    private val _settings = MutableStateFlow(store.load() ?: AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    init {
        // Clean up any legacy Google OAuth token cache file from older versions
        runCatching { File(dataDir, "oauth_tokens.enc").delete() }
    }

    fun update(transform: (AppSettings) -> AppSettings): AppSettings {
        synchronized(lock) {
            val current = _settings.value
            val next = transform(current)
            if (next == _settings.value) return next
            store.write(next)
            _settings.value = next
            return next
        }
    }

    fun setReflectionReminder(
        time: String?,
        now: java.time.ZonedDateTime = java.time.ZonedDateTime.now(),
    ) = update { current ->
        val future = time?.let { java.time.LocalTime.parse(it) > now.toLocalTime() } ?: false
        val rearm =
            current.reflectionReminderTime != time &&
                future &&
                current.reflectionRemindedOn == now.toLocalDate().toString()
        current.copy(
            reflectionReminderTime = time,
            reflectionRemindedOn = if (rearm) null else current.reflectionRemindedOn,
        )
    }

    fun updateFocus(
        rewards: RewardRepository,
        now: Long = System.currentTimeMillis(),
        edit: (com.self.phonetodo.model.FocusTracker) -> com.self.phonetodo.model.FocusTracker = {
            it
        },
    ) {
        update { settings ->
            val tracker =
                com.self.phonetodo.domain.FocusClock.rollover(
                    settings.focusTracker,
                    now,
                    java.time.ZoneId.systemDefault(),
                ) { day, points ->
                    rewards.applyEvents(
                        listOf(
                            PointEvent(
                                "",
                                day,
                                "每日专注兑换",
                                points,
                                true,
                                source = "focus-daily:$day",
                                onceIncludingRevoked = true,
                            )
                        ),
                        now,
                    )
                }
            settings.copy(focusTracker = edit(tracker))
        }
    }

    // --- Encrypted GitHub PAT Storage via Android Keystore AES-256-GCM ---

    private fun getOrCreateKey(): SecretKey {
        val alias = "phone_todo_sync_key_v1"
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    fun saveGithubToken(token: String) {
        synchronized(lock) {
            val trimmed = token.trim()
            if (trimmed.isEmpty()) {
                githubTokenFile.delete()
                return
            }
            run {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
                val iv = cipher.iv
                val enc = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
                val payload = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
                    Base64.encodeToString(enc, Base64.NO_WRAP)
                replaceDurably(githubTokenFile, payload.toByteArray(Charsets.UTF_8))
            }
        }
    }

    fun loadGithubToken(): String {
        synchronized(lock) {
            if (!githubTokenFile.exists()) return ""
            return runCatching {
                val parts = githubTokenFile.readText(Charsets.UTF_8).split(":")
                if (parts.size != 2) return ""
                val iv = Base64.decode(parts[0], Base64.NO_WRAP)
                val enc = Base64.decode(parts[1], Base64.NO_WRAP)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
                String(cipher.doFinal(enc), Charsets.UTF_8).trim()
            }.getOrElse { "" }
        }
    }

    fun hasGithubToken(): Boolean = loadGithubToken().isNotBlank()

    fun clearGithubToken() {
        synchronized(lock) {
            githubTokenFile.delete()
        }
    }
}
