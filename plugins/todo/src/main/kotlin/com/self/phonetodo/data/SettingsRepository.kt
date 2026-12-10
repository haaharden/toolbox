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
    private val mealWebhookFile = File(dataDir, "meal_webhook_url.enc")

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
        val future = time?.let { runCatching { java.time.LocalTime.parse(it) > now.toLocalTime() }.getOrDefault(false) } ?: false
        val rearm =
            current.reflectionReminderTime != time &&
                future &&
                current.reflectionRemindedOn == now.toLocalDate().toString()
        current.copy(
            reflectionReminderTime = time,
            reflectionRemindedOn = if (rearm) null else current.reflectionRemindedOn,
        )
    }

    /**
     * Rearms device-local `reflectionRemindedOn` when `journals.reflectionReminderTime` changes
     * (either locally or via GitHub sync) to a new, still-future time today.
     */
    fun rearmReflectionIfFuture(
        previousTime: String?,
        nextTime: String?,
        now: java.time.ZonedDateTime = java.time.ZonedDateTime.now(),
    ) = update { current ->
        val today = now.toLocalDate().toString()
        val future = nextTime?.let {
            runCatching { java.time.LocalTime.parse(it) > now.toLocalTime() }.getOrDefault(false)
        } ?: false
        val rearm = previousTime != nextTime && future && current.reflectionRemindedOn == today
        if (rearm) current.copy(reflectionRemindedOn = null) else current
    }

    fun setMealReminder(
        mealType: com.self.phonetodo.model.MealType,
        time: String?,
        now: java.time.ZonedDateTime = java.time.ZonedDateTime.now(),
    ): AppSettings {
        if (mealType == com.self.phonetodo.model.MealType.SNACK) return _settings.value
        val normalized = time?.trim()?.takeIf { it.isNotEmpty() }
        return update { current ->
            val previousTime = current.mealReminderTime(mealType)
            val future = normalized?.let {
                runCatching { java.time.LocalTime.parse(it) > now.toLocalTime() }.getOrDefault(false)
            } ?: false
            val today = now.toLocalDate().toString()
            val remindedToday = current.mealRemindedOn[mealType.key]?.substringBefore('@') == today
            val rearm = previousTime != normalized && future && remindedToday
            val nextRemindedOn = if (rearm) current.mealRemindedOn - mealType.key else current.mealRemindedOn
            when (mealType) {
                com.self.phonetodo.model.MealType.BREAKFAST -> current.copy(
                    mealBreakfastTime = normalized,
                    mealRemindedOn = nextRemindedOn,
                )
                com.self.phonetodo.model.MealType.LUNCH -> current.copy(
                    mealLunchTime = normalized,
                    mealRemindedOn = nextRemindedOn,
                )
                com.self.phonetodo.model.MealType.DINNER -> current.copy(
                    mealDinnerTime = normalized,
                    mealRemindedOn = nextRemindedOn,
                )
                com.self.phonetodo.model.MealType.SNACK -> current
            }
        }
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

    private fun encryptSecretToFile(target: File, rawValue: String) {
        val trimmed = rawValue.trim()
        if (trimmed.isEmpty()) {
            target.delete()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val enc = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
        val payload = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(enc, Base64.NO_WRAP)
        replaceDurably(target, payload.toByteArray(Charsets.UTF_8))
    }

    private fun decryptSecretFromFile(target: File): String {
        if (!target.exists()) return ""
        return runCatching {
            val parts = target.readText(Charsets.UTF_8).split(":")
            if (parts.size != 2) return ""
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val enc = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(enc), Charsets.UTF_8).trim()
        }.getOrElse { "" }
    }

    fun saveGithubToken(token: String) {
        synchronized(lock) {
            encryptSecretToFile(githubTokenFile, token)
        }
    }

    fun loadGithubToken(): String = synchronized(lock) {
        decryptSecretFromFile(githubTokenFile)
    }

    fun hasGithubToken(): Boolean = loadGithubToken().isNotBlank()

    fun clearGithubToken() {
        synchronized(lock) {
            githubTokenFile.delete()
        }
    }

    fun saveMealWebhookUrl(url: String) {
        synchronized(lock) {
            val trimmed = url.trim()
            encryptSecretToFile(mealWebhookFile, trimmed)
            // Keep plaintext settings.json clean of secret webhook tokens.
            if (_settings.value.mealWebhookUrl.isNotEmpty()) {
                val cleaned = _settings.value.copy(mealWebhookUrl = "")
                store.write(cleaned)
                _settings.value = cleaned
            }
        }
    }

    fun loadMealWebhookUrl(): String = synchronized(lock) {
        decryptSecretFromFile(mealWebhookFile).ifBlank {
            _settings.value.mealWebhookUrl.trim()
        }
    }

    fun hasMealWebhookUrl(): Boolean = loadMealWebhookUrl().isNotBlank()
}
