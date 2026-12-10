package com.self.phonetodo.domain

import com.self.phonetodo.model.MealAnalysis
import com.self.phonetodo.model.MealData
import com.self.phonetodo.model.MealMetaPayload
import com.self.phonetodo.model.MealRecord
import com.self.phonetodo.model.MealType
import com.self.phonetodo.model.MealWebhookPayload
import kotlinx.serialization.json.Json
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object MealEngine {
    const val DEFAULT_MEAL_SYNC_REPO = "haaharden/health-meals"
    private val HHMM_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HHmm", Locale.ROOT)
    private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val SAFE_ID_REGEX = Regex("[^A-Za-z0-9_-]")
    private val LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1", "::1", "[::1]")

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    private val compactJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    fun sanitizeId(raw: String): String {
        val cleaned = SAFE_ID_REGEX.replace(raw.trim(), "")
        return cleaned.ifEmpty { "meal" }.take(32)
    }

    fun dayKeyOf(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate().format(DATE_FMT)

    fun buildFileStem(
        mealType: MealType,
        capturedAt: Long,
        id: String,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val hhmm = Instant.ofEpochMilli(capturedAt).atZone(zone).format(HHMM_FMT)
        return "${mealType.key}-$hhmm-${sanitizeId(id)}"
    }

    fun imageRemotePath(dateKey: String, fileStem: String): String =
        "meals/$dateKey/$fileStem.jpg"

    fun metaRemotePath(dateKey: String, fileStem: String): String =
        "meals/$dateKey/$fileStem.json"

    fun analysisRemotePath(dateKey: String, fileStem: String): String =
        "meals/$dateKey/$fileStem.analysis.json"

    fun toMetaPayload(record: MealRecord): MealMetaPayload = MealMetaPayload(
        version = 1,
        id = record.id,
        dateKey = record.dateKey,
        mealType = record.mealType,
        capturedAt = record.capturedAt,
        imagePath = record.imagePath,
        note = record.note,
        source = "toolbox-mobile",
    )

    fun encodeMetaPayloadJson(payload: MealMetaPayload): String =
        json.encodeToString(MealMetaPayload.serializer(), payload)

    fun parseMetaPayloadJson(raw: String): MealMetaPayload? = runCatching {
        validateJsonDocument(raw)
        json.decodeFromString(MealMetaPayload.serializer(), raw)
    }.getOrNull()

    fun parseAnalysisJson(raw: String): MealAnalysis? = runCatching {
        validateJsonDocument(raw)
        json.decodeFromString(MealAnalysis.serializer(), raw)
    }.getOrNull()

    fun toWebhookPayload(record: MealRecord, repo: String): MealWebhookPayload = MealWebhookPayload(
        event = "meal_uploaded",
        repo = repo,
        mealId = record.id,
        dateKey = record.dateKey,
        mealType = record.mealType,
        metaPath = record.metaPath,
        imagePath = record.imagePath,
        capturedAt = record.capturedAt,
    )

    fun encodeWebhookPayloadJson(payload: MealWebhookPayload): String =
        compactJson.encodeToString(MealWebhookPayload.serializer(), payload)

    fun hasRecordedMeal(data: MealData, dateKey: String, mealType: MealType): Boolean =
        data.activeRecords().any { it.dateKey == dateKey && it.mealType == mealType.key }

    /**
     * Allows empty string (disabled), `https://` with valid host, or loopback `http://`
     * (`localhost`, `127.0.0.1`, `::1`). Rejects non-loopback cleartext `http://` and other schemes.
     */
    fun validateWebhookUrl(raw: String): Result<String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return Result.success("")
        if (trimmed.any { it.isWhitespace() || it.code < 0x20 }) {
            return Result.failure(IllegalArgumentException("Webhook URL 不能包含空格或控制字符"))
        }
        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Webhook URL 格式无效"))
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        val host = uri.host?.lowercase(Locale.ROOT)
        if (host.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("Webhook URL 缺少有效主机地址"))
        }
        return when (scheme) {
            "https" -> Result.success(trimmed)
            "http" -> {
                if (host in LOOPBACK_HOSTS) {
                    Result.success(trimmed)
                } else {
                    Result.failure(
                        IllegalArgumentException("出于安全限制，Webhook 仅允许 https:// 或本机 loopback http:// 地址"),
                    )
                }
            }
            else -> Result.failure(IllegalArgumentException("Webhook 仅支持 https:// 或本机 http:// 协议"))
        }
    }

    fun computeScaledDimensions(width: Int, height: Int, maxEdge: Int = 1280): Pair<Int, Int> {
        if (width <= 0 || height <= 0 || maxEdge <= 0) return width.coerceAtLeast(1) to height.coerceAtLeast(1)
        val longest = maxOf(width, height)
        if (longest <= maxEdge) return width to height
        val scale = maxEdge.toDouble() / longest.toDouble()
        val outW = (width * scale).toInt().coerceAtLeast(1)
        val outH = (height * scale).toInt().coerceAtLeast(1)
        return outW to outH
    }

    fun computeInSampleSize(width: Int, height: Int, maxEdge: Int = 1280): Int {
        var sample = 1
        var w = width
        var h = height
        while (maxOf(w, h) / 2 >= maxEdge) {
            sample *= 2
            w /= 2
            h /= 2
        }
        return sample.coerceAtLeast(1)
    }

    fun riskLevelLabel(riskLevel: String): String = when (riskLevel.trim().lowercase(Locale.ROOT)) {
        "high" -> "高风险"
        "medium", "moderate" -> "中风险"
        "low" -> "低风险"
        else -> riskLevel.trim().ifBlank { "已分析" }
    }
}
