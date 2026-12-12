package com.self.gkd.data

import com.self.toolbox.pluginapi.CloudFiles
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RulesCloudTest {
    @get:Rule val storage = TemporaryFolder()
    private val files = object : CloudFiles {
        override fun checkActive() {}
        override fun names() = emptySet<String>()
        override fun read(name: String): ByteArray = error("Unexpected read")
        override fun put(name: String, bytes: ByteArray) = error("Unexpected write")
    }
    @Test fun classNamesAreAllowedOnlyInActivityListsAndCredentialsNeverReachClocks() {
        fun rules(name: String, page: String) = """{id:123,name:'$name',version:1,apps:[{id:'com.example',groups:[{key:18,name:'关闭',enable:false,activityIds:['$page'],rules:'[text="跳过"]'}]}]}"""
        val page = "com.example.auth.AuthorizationRequestUI"
        val repo = GkdRepository(storage.newFolder())
        repo.importSubscriptionJson(rules("公开规则", page)).getOrThrow()
        val cloud = RulesCloud(repo) {}
        assertTrue(cloud.snapshot().toString().contains(page))
        val before = repo.clockData()
        for (secret in listOf("Authorization: Bearer synthetic", "password=synthetic", "https://internal.example/?access_token=synthetic", "api_key=synthetic", page)) {
            repo.importSubscriptionJson(rules(secret, page)).getOrThrow()
            assertThrows(com.self.toolbox.pluginapi.MigrationIssue::class.java) { cloud.snapshot() }
            assertTrue(before == repo.clockData())
        }
    }

    @Test fun damagedSubscriptionsCannotBecomeCloudDeletions() {
        for (name in listOf("subscriptions_meta.json", "subs/sub_123.json", "rule-clocks.json")) {
            val dir = storage.newFolder()
            val repo = GkdRepository(dir)
            repo.importSubscriptionJson("""{id:123,name:'示例',version:1,globalGroups:[{key:1,name:'开屏',rules:'[text="跳过"]'}]}""").getOrThrow()
            RulesCloud(repo) {}.snapshot()
            val file = dir.resolve(name)
            dir.resolve("$name.bak").delete()
            file.writeText("broken")
            val meta = dir.resolve("subscriptions_meta.json").readText()
            val next = GkdRepository(dir)
            assertThrows(com.self.toolbox.pluginapi.MigrationIssue::class.java) { RulesCloud(next) {}.snapshot() }
            assertTrue(meta == dir.resolve("subscriptions_meta.json").readText())
            assertEquals("broken", file.readText())
        }
    }

    @Test fun restoreRulesWithoutLogsOrAccessLinks() = runBlocking {
        val repo = GkdRepository(storage.newFolder())
        val uri = "https://example.com/rules.json?token=synthetic"
        val raw = """{id:123,name:'示例',version:1,globalGroups:[{key:1,name:'开屏',rules:'[text="跳过"]'}]}"""
        repo.importSubscriptionJson(raw, uri).getOrThrow()
        repo.setSubscriptionEnabled(123, false).getOrThrow()
        repo.saveCustomRulesWithReport("""{key:1,name:'我的规则',rules:'[text="关闭广告"]'}""").getOrThrow()
        repo.toggleExcludedApp("com.example.app").getOrThrow()
        repo.updateSettings { it.copy(showSkipToast = true, lastAutoUpdateMs = 111111111L) }.getOrThrow()
        val original = RulesCloud(repo) { error("unexpected start") }.snapshot()
        assertFalse(original.toString().contains("synthetic"))
        assertFalse(original.toString().contains("111111111"))
        assertFalse(original.toString().contains("logs"))
        val folder = storage.newFolder()
        var stopped = false
        val target = GkdRepository(folder)
        val b = RulesCloud(target) { stopped = true }
        val empty = b.snapshot()
        val bad = Json.parseToJsonElement(original.toString().replace("我的规则", "bearer synthetic")).let { it as kotlinx.serialization.json.JsonObject }
        assertTrue(runCatching { b.reconcile(empty, listOf(bad), true, files, null) }.isFailure)
        assertFalse(stopped)
        val merged = b.reconcile(empty, listOf(original), true, files, null)
        b.apply(empty, merged) {}
        assertTrue(stopped)
        val restored = GkdRepository(folder)
        assertTrue(restored.settings.value.customRulesJson5.contains("我的规则"))
        assertTrue(restored.settings.value.showSkipToast)
        assertFalse(restored.settings.value.enabled)
        assertTrue(restored.settings.value.reviewRestoredRules)
        assertEquals(setOf("com.example.app"), restored.settings.value.excludedAppIds)
        assertFalse(restored.subscriptionMetas.value.single { it.id == 123L }.enabled)
        assertNull(restored.subscriptionMetas.value.single { it.id == 123L }.url)
        assertEquals(merged, RulesCloud(restored) { error("changed twice") }.snapshot())
        target.toggleExcludedApp("com.example.app").getOrThrow()
        val removed = b.reconcile(b.snapshot(), listOf(original), false, files, null)
        b.apply(b.snapshot(), removed) {}
        assertTrue(target.settings.value.excludedAppIds.isEmpty())
    }
}
