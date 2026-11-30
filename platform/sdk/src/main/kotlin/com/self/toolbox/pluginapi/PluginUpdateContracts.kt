package com.self.toolbox.pluginapi

import android.app.Application

/**
 * Update metadata returned by a plugin's independent [PluginUpdatableUnit].
 */
data class PluginComponentUpdateInfo(
    val currentVersion: String,
    val latestVersion: String,
    val isNewer: Boolean,
    val releaseNotes: String = "",
    val downloadUrl: String? = null,
    val manifestUrl: String? = null,
    val htmlUrl: String? = null,
)

/**
 * Contract for any independently hot-updatable component owned by a plugin (e.g., Zai's Pi JS
 * kernel or a plugin's rule/script bundle).
 *
 * Exposing units via [ToolboxPlugin.updatableUnits] lets Toolbox's unified Update Center inspect,
 * hot-update, and roll back plugin components without coupling `:app` to any concrete plugin.
 */
interface PluginUpdatableUnit {
    val id: String
    val pluginId: String
    val displayName: String
    val kindLabel: String get() = "热更新组件"

    fun currentVersion(app: Application): String

    fun canRollback(app: Application): Boolean = false

    suspend fun checkUpdate(app: Application): Result<PluginComponentUpdateInfo>

    suspend fun applyUpdate(
        app: Application,
        info: PluginComponentUpdateInfo,
        onProgress: (Float) -> Unit = {},
    ): Result<String>

    suspend fun rollback(app: Application): Result<Unit> =
        Result.failure(UnsupportedOperationException("不支持回退"))
}
