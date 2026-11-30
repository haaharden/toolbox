package com.self.toolbox

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class DynamicPluginManifest(
    val id: String,
    val name: String,
    val shortLabel: String = "",
    val subtitle: String = "",
    val version: String,
    val entry: String = "index.html",
    val icon: String = "extension",
    val accentHex: String = "#1F6E57",
    val minHostVersion: String = "1.3.0",
    val updateManifestUrl: String = "",
    val description: String = "",
)

@Serializable
data class DynamicPluginMeta(
    val installedAtMs: Long = 0L,
    val sourceRegistryUrl: String = "",
    val verifiedSha256: String = "",
    val signed: Boolean = true,
)

@Serializable
data class DynamicPluginRegistryEntry(
    val id: String,
    val name: String,
    val shortLabel: String = "",
    val subtitle: String = "",
    val version: String,
    val packageUrl: String,
    val manifestUrl: String,
    val icon: String = "extension",
    val accentHex: String = "#1F6E57",
    val releaseNotes: String = "",
)

@Serializable
data class DynamicPluginRegistry(
    val plugins: List<DynamicPluginRegistryEntry> = emptyList(),
)

data class InstalledDynamicPluginRecord(
    val manifest: DynamicPluginManifest,
    val contentDir: File,
    val canRollback: Boolean,
    val meta: DynamicPluginMeta = DynamicPluginMeta(),
)

internal object DynamicPluginStyleResolver {
    fun resolveIcon(key: String): ImageVector = when (key.trim().lowercase()) {
        "bolt", "quick", "flash" -> Icons.Rounded.Bolt
        "calculate", "calc", "math" -> Icons.Rounded.Calculate
        "timer", "clock", "pomodoro" -> Icons.Rounded.Timer
        "note", "notes", "memo" -> Icons.Rounded.EditNote
        "calendar", "date" -> Icons.Rounded.CalendarMonth
        "code", "dev", "terminal" -> Icons.Rounded.Code
        "bookmark", "link", "read" -> Icons.Rounded.Bookmark
        "finance", "money", "wallet" -> Icons.Rounded.Payments
        "health", "heart" -> Icons.Rounded.Favorite
        "music", "audio" -> Icons.Rounded.MusicNote
        "translate", "lang" -> Icons.Rounded.Translate
        "search", "find" -> Icons.Rounded.Search
        "spark", "ai" -> Icons.Rounded.AutoAwesome
        "tool", "build" -> Icons.Rounded.Build
        else -> Icons.Rounded.Extension
    }

    fun resolveColor(hex: String): Color {
        val clean = hex.trim().removePrefix("#")
        val parsed = when (clean.length) {
            6 -> clean.toLongOrNull(16)?.let { 0xFF000000L or it }
            8 -> clean.toLongOrNull(16)
            else -> null
        }
        return if (parsed != null) Color(parsed) else Color(0xFF1F6E57)
    }
}
