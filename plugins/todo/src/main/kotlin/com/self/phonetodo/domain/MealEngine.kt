package com.self.phonetodo.domain

import com.self.phonetodo.model.MealAnalysis
import com.self.phonetodo.model.MealData
import com.self.phonetodo.model.MealMetaPayload
import com.self.phonetodo.model.MealRecord
import com.self.phonetodo.model.MealType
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

    fun hasRecordedMeal(data: MealData, dateKey: String, mealType: MealType): Boolean =
        data.activeRecords().any { it.dateKey == dateKey && it.mealType == mealType.key }

    /**
     * Allows empty string (disabled), `https://` with valid host, or loopback `http://`
     * (`localhost`, `127.0.0.1`, `::1`). Rejects non-loopback cleartext `http://` and other schemes.
     */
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
        else -> "无法判断"
    }
}
