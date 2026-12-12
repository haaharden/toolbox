package com.self.gkd.data

import com.self.gkd.engine.GkdSubscriptionParser
import com.self.gkd.model.*
import com.self.gkd.runtime.GkdRuleEngine
import com.self.toolbox.pluginapi.*
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val codec = Json { encodeDefaults = true }
private fun publicUrl(text: String?): String? {
    val url = text?.toHttpUrlOrNull() ?: return null
    if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() || url.query != null || url.fragment != null) return null
    return url.toString()
}
private val secrets = Regex("""(?i)authorization|password|(?:access|refresh)[_-]?token|bearer\s+|api[_-]?key|client[_-]?secret|https?://[^\s"']*[@?#]""")
private val activity = Regex("""(?:[a-zA-Z_][\w$]*\.)+[A-Z][\w$]*(?:UI|Activity|Fragment)\d*""")
private fun portable(raw: String) {
    if (raw.toByteArray().size > 12 * 1024 * 1024) throw MigrationIssue("一份订阅或自定义规则超过 12 MB，请精简后重试")
    if (secrets.containsMatchIn(raw)) throw MigrationIssue("规则可能含凭据或私密链接，请检查自定义规则和订阅内容，移除敏感信息后重试")
}
// Only typed activity lists can contain class names such as AuthorizationRequestUI.
private fun portableSubscription(item: JsonObject) {
    require(item.keys == setOf("body", "url"))
    val raw = item.toString()
    if (raw.toByteArray().size > 12 * 1024 * 1024) throw MigrationIssue("订阅超过 12 MB，请精简后重试")
    if (!secrets.containsMatchIn(raw)) return
    fun inspect(value: JsonElement, field: String = "") {
        when (value) {
            is JsonObject -> value.forEach { (key, part) -> portable(key); inspect(part, key) }
            is JsonArray -> value.forEach { inspect(it, field) }
            is JsonPrimitive -> if (value.isString &&
                !(field in setOf("activityIds", "excludeActivityIds") && activity.matches(value.content))) portable(value.content)
        }
    }
    inspect(item)
}
private fun JsonObject.rows() = getValue("items").jsonObject.also { require(getValue("v").jsonPrimitive.int == 1) }
private fun JsonObject.valuesOnly() = JsonObject(rows().mapValues { it.value.jsonObject.getValue("value") }.filterValues { it != JsonNull })
private fun document(items: Map<String, JsonElement>) = buildJsonObject {
    put("v", 1); put("items", JsonObject(items.toSortedMap()))
}
private fun JsonElement.stamp() = jsonObject.getValue("stamp").jsonPrimitive.long

internal class RulesCloud(private val repo: GkdRepository, private val stop: () -> Unit) : CloudScope {
    override val id = "gkd"
    override val title = "跳广告"
    private fun projection(settings: GkdSettings) = buildJsonObject {
        put("enabled", settings.enabled || settings.reviewRestoredRules); put("toast", settings.showSkipToast); put("pause", settings.pauseDuringZaiAgent)
        put("auto", settings.autoUpdateSubscriptions)
        portable(settings.customRulesJson5)
        put("custom", settings.customRulesJson5)
        settings.excludedAppIds.forEach { put("exclude:$it", true) }
        settings.groupOverrides.forEach { (name, enabled) -> put("override:$name", enabled) }
    }
    override fun snapshot() = repo.driveLock {
        val current = projection(repo.settings.value).toMutableMap()
        val defaults = projection(GkdSettings()).toMutableMap()
        repo.subscriptionMetas.value.forEach { meta ->
            current["active:${meta.id}"] = JsonPrimitive(meta.enabled)
            if (meta.isBuiltIn) defaults["active:${meta.id}"] = JsonPrimitive(true)
            else {
                val sub = repo.subscriptions.value.getValue(meta.id).copy(updateUrl = null, checkUpdateUrl = null)
                current["subscription:${meta.id}"] = buildJsonObject {
                    put("body", codec.encodeToJsonElement(sub)); put("url", publicUrl(meta.url))
                }.also(::portableSubscription)
            }
        }
        val last = repo.clockData()
        val old = last?.rows().orEmpty()
        val now = maxOf(System.currentTimeMillis(), (old.values.maxOfOrNull { it.stamp() } ?: 0L) + 1)
        current.keys.forEach { portable(it) }
        val result = document((current.keys + old.keys).associateWith { key ->
            val prev = old[key]
            val value = current[key] ?: JsonNull
            if (prev != null && prev.jsonObject["value"] == value) prev else buildJsonObject {
                put("value", value); put("stamp", if (last == null && value == defaults[key]) 0L else now)
            }
        })
        if (last != result) repo.saveClocks(result)
        result
    }
    override fun describe(data: JsonObject): String {
        val fields = data.valuesOnly()
        return "${fields.keys.count { it.startsWith("subscription:") }} 个订阅，${fields.keys.count { it.startsWith("exclude:") }} 个排除应用。恢复后跳广告会暂停，请核对规则。"
    }
    override fun reconcile(local: JsonObject, heads: List<JsonObject>, first: Boolean, files: CloudFiles, restore: JsonObject?): JsonObject {
        val sources = if (restore != null) listOf(restore) else listOf(local) + heads
        val rows = sources.map { it.rows() }
        val result = document(rows.flatMap { it.keys }.distinct().associateWith { k ->
            rows.mapNotNull { it[k] }.maxWith(compareBy<JsonElement>({ it.stamp() }, { it.toString() }))
        })
        validate(result)
        return result
    }
    private fun validate(doc: JsonObject): Pair<GkdSettings, List<Pair<GkdRawSubscription, String?>>> {
        doc.rows().forEach { (key, row) ->
            portable(key)
            require(row.jsonObject.keys == setOf("value", "stamp") && row.stamp() >= 0)
            require(key in setOf("enabled", "toast", "pause", "auto", "custom") ||
                key.matches(Regex("(?:subscription|active):-?[0-9]+|(?:exclude|override):[A-Za-z0-9_.:$-]+")))
            val value = row.jsonObject.getValue("value")
            if (value != JsonNull && key != "custom" && !key.startsWith("subscription:"))
                require(!value.jsonPrimitive.isString && value.jsonPrimitive.booleanOrNull != null)
        }
        val fields = doc.valuesOnly()
        val raw = fields.getValue("custom").jsonPrimitive.also { require(it.isString) }.content
        portable(raw)
        if (raw.isNotBlank()) require(GkdRuleEngine.validateSubscription(GkdSubscriptionParser.parseCustomRules(raw).getOrThrow()).validRuleCount > 0)
        val settings = repo.settings.value.copy(
            enabled = fields.getValue("enabled").jsonPrimitive.boolean,
            showSkipToast = fields.getValue("toast").jsonPrimitive.boolean,
            pauseDuringZaiAgent = fields.getValue("pause").jsonPrimitive.boolean,
            autoUpdateSubscriptions = fields.getValue("auto").jsonPrimitive.boolean,
            customRulesJson5 = raw,
            excludedAppIds = fields.keys.filter { it.startsWith("exclude:") }.map { it.drop(8) }.toSet(),
            groupOverrides = fields.filterKeys { it.startsWith("override:") }.mapKeys { it.key.drop(9) }.mapValues { it.value.jsonPrimitive.boolean },
        )
        val subs = fields.filterKeys { it.startsWith("subscription:") }.map { (key, item) ->
            portableSubscription(item.jsonObject)
            val url = item.jsonObject.getValue("url").jsonPrimitive.contentOrNull
            require(url == publicUrl(url))
            val parsed = codec.decodeFromJsonElement<GkdRawSubscription>(item.jsonObject.getValue("body"))
            val sub = GkdSubscriptionParser.normalizeSubscription(parsed)
            require(key == "subscription:${sub.id}" && sub.id !in setOf(CUSTOM_RULES_SUB_ID, BUILTIN_SPLASH_SUB_ID))
            require(sub.updateUrl == null && sub.checkUpdateUrl == null && GkdRuleEngine.validateSubscription(sub).validRuleCount > 0)
            val old = repo.subscriptionMetas.value.find { it.id == sub.id }
            require(old == null || (old.version <= sub.version && publicUrl(old.url) == url))
            sub to url
        }
        return settings to subs
    }
    override fun apply(before: JsonObject, result: JsonObject, checkActive: () -> Unit) = repo.driveLock {
        check(snapshot() == before)
        val fields = result.valuesOnly()
        val (settings, subs) = validate(result)
        checkActive()
        if (fields != before.valuesOnly()) {
            stop()
            // Disarm before touching any subscription, including if a later write fails.
            repo.updateSettings { it.copy(enabled = false, reviewRestoredRules = it.enabled || it.reviewRestoredRules) }.getOrThrow()
            repo.subscriptionMetas.value.filter { !it.isBuiltIn && "subscription:${it.id}" !in fields }.forEach { repo.removeSubscription(it.id).getOrThrow() }
            subs.forEach { (sub, url) -> if (sub != repo.subscriptions.value[sub.id]) repo.installRules(sub, url) }
            repo.subscriptionMetas.value.forEach { meta ->
                fields["active:${meta.id}"]?.let { repo.setSubscriptionEnabled(meta.id, it.jsonPrimitive.boolean).getOrThrow() }
            }
            // Keep the portable preference, but never arm the local engine on restore or on the next boot.
            repo.updateSettings { settings.copy(enabled = false, reviewRestoredRules = settings.enabled) }.getOrThrow()
        }
        if (before != result) repo.saveClocks(result)
        result
    }
}
