package com.self.toolbox

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Games
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.QrCode
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Work
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class DynamicPluginActionManifest(
    val id: String,
    val title: String,
    val description: String = "",
    val paramsSchemaJson: String = """{"type":"object","properties":{}}""",
)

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
    val actions: List<DynamicPluginActionManifest> = emptyList(),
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
        "timer", "pomodoro" -> Icons.Rounded.Timer
        "clock", "schedule", "time" -> Icons.Rounded.Schedule
        "alarm", "reminder" -> Icons.Rounded.Alarm
        "note", "notes", "memo" -> Icons.Rounded.EditNote
        "doc", "document", "markdown", "file" -> Icons.Rounded.Description
        "book", "read", "study", "wiki" -> Icons.Rounded.Book
        "calendar", "date" -> Icons.Rounded.CalendarMonth
        "check", "todo", "task", "habit" -> Icons.Rounded.CheckCircle
        "code", "dev" -> Icons.Rounded.Code
        "terminal", "shell", "console" -> Icons.Rounded.Terminal
        "bookmark", "save" -> Icons.Rounded.Bookmark
        "link", "url", "web" -> Icons.Rounded.Link
        "finance", "money", "wallet", "ledger", "expense" -> Icons.Rounded.Payments
        "shop", "cart", "store" -> Icons.Rounded.ShoppingCart
        "health", "heart" -> Icons.Rounded.Favorite
        "fitness", "workout", "sport" -> Icons.Rounded.FitnessCenter
        "music", "audio", "podcast" -> Icons.Rounded.MusicNote
        "video", "media", "movie" -> Icons.Rounded.VideoLibrary
        "image", "photo", "gallery" -> Icons.Rounded.Image
        "camera", "scan" -> Icons.Rounded.CameraAlt
        "qr", "qrcode", "barcode" -> Icons.Rounded.QrCode
        "translate", "lang", "dict" -> Icons.Rounded.Translate
        "search", "find" -> Icons.Rounded.Search
        "spark", "ai", "magic" -> Icons.Rounded.AutoAwesome
        "chat", "message", "bot" -> Icons.Rounded.Chat
        "tool", "build", "util" -> Icons.Rounded.Build
        "analytics", "chart", "stats" -> Icons.Rounded.Analytics
        "dashboard", "grid", "hub" -> Icons.Rounded.Dashboard
        "cloud", "sync", "backup" -> Icons.Rounded.Cloud
        "folder", "files", "archive" -> Icons.Rounded.Folder
        "download", "fetch" -> Icons.Rounded.Download
        "share", "send" -> Icons.Rounded.Share
        "lock", "security", "vault", "password" -> Icons.Rounded.Lock
        "map", "location", "travel" -> Icons.Rounded.Map
        "weather", "sun" -> Icons.Rounded.WbSunny
        "palette", "color", "design" -> Icons.Rounded.Palette
        "game", "games", "fun" -> Icons.Rounded.Games
        "work", "briefcase", "office" -> Icons.Rounded.Work
        "notification", "bell", "alert" -> Icons.Rounded.Notifications
        "settings", "gear", "config" -> Icons.Rounded.Settings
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
