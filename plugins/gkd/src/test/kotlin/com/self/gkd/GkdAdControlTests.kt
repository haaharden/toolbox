package com.self.gkd

import com.self.gkd.data.GkdRepository
import com.self.gkd.engine.NodeAdapter
import com.self.gkd.model.*
import com.self.gkd.runtime.*
import java.io.File
import java.util.zip.ZipFile
import kotlinx.serialization.json.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GkdAdControlTests {
    @get:Rule val storage = TemporaryFolder()

    @Test fun upgradeV3DoesNotBypassAppOrGroupDisables() {
        val folder = storage.newFolder()
        val old = GkdRepository(folder)
        val sub = old.subscriptions.value.getValue(BUILTIN_SPLASH_SUB_ID)
        val v3 = sub.copy(version = 3, apps = emptyList())
        File(folder, "subs/sub_-2.json").writeText(Json.encodeToString(v3))
        old.setGlobalGroupEnabledForApp(sub.id, 0, WECHAT, false).getOrThrow()
        old.toggleExcludedApp(MUSIC).getOrThrow()
        val updated = GkdRepository(folder)
        val rules = compileRules(updated.ruleInputs.value)
        assertTrue(rules.byAppId[WECHAT].isNullOrEmpty())
        assertTrue(MUSIC in updated.settings.value.excludedAppIds)
        assertTrue(rules.byAppId.getValue(MUSIC).all { it.timing.matchTime == null && it.timing.forcedTime in 4500..8000 })
        updated.setGroupEnabled(sub.id, null, 0, false).getOrThrow()
        assertTrue(compileRules(updated.ruleInputs.value).byAppId.isEmpty())
        updated.setGroupEnabled(sub.id, MUSIC, 11, true).getOrThrow()
        assertEquals(11, compileRules(updated.ruleInputs.value).byAppId.getValue(MUSIC).single().group.key)
        updated.setSubscriptionEnabled(sub.id, false).getOrThrow()
        assertEquals(0, compileRules(GkdRepository(folder).ruleInputs.value).ruleCount)
    }

    @Test fun previewIsReadOnlyRejectsDuplicatesAndKeepsDisabledState() = runBlocking {
        val repo = GkdRepository(storage.newFolder())
        val json = """{id:123,name:'示例',version:1,globalGroups:[{key:1,name:'开屏',rules:'[text="跳过"]'}]}"""
        val preview = repo.previewImport(json, false)
        assertNull(repo.subscriptions.value[123])
        repo.confirmImport(preview).getOrThrow()
        repo.setSubscriptionEnabled(123, false).getOrThrow()
        assertTrue(runCatching { repo.previewImport(json, false) }.isFailure)
        assertTrue(runCatching { repo.previewImport("{wrong", false) }.isFailure)
        val next = repo.previewImport(json.replace("version:1", "version:2"), false)
        repo.confirmImport(next).getOrThrow()
        assertTrue(repo.confirmImport(next).isFailure)
        assertFalse(repo.subscriptionMetas.value.single { it.id == 123L }.enabled)
        assertTrue(runCatching { repo.previewImport(json, false) }.isFailure)
    }

    @Test fun previewProtectsExistingLocalRulesAgainstLateSave() = runBlocking {
        val repo = GkdRepository(storage.newFolder())
        val raw = """{key:1,name:'我的规则',rules:'[text="关闭广告"]'}"""
        val preview = repo.previewImport(raw, false)
        assertEquals(CUSTOM_RULES_SUB_ID, preview.sub.id)
        repo.saveCustomRules(raw.replace("我的规则", "新规则")).getOrThrow()
        assertTrue(repo.confirmImport(preview).isFailure)
        assertTrue(repo.settings.value.customRulesJson5.contains("新规则"))
    }

    @Test fun miniPagesAreBoundToExactPackageAndKnownSuffix() {
        for (page in listOf(MINI, MINI + "00", MINI + "4", PROXY)) assertTrue(supportedPage(WECHAT, page))
        for (page in listOf("", "com.tencent.mm.ui.LauncherUI", MINI + "Pay", MINI + "123", PROXY + "Login")) {
            assertFalse(supportedPage(WECHAT, page))
        }
        assertFalse(supportedPage("com.tencent.mm.fake", MINI))
        assertFalse(supportedPage(WECHAT, PLAYER))
    }

    @Test fun miniSkipRequiresVisiblePairAndDoesNotChooseCapsule() {
        val skip = label("跳过", 225)
        val root = mini(skip)
        assertSame(skip, inspectAd(root, WECHAT, MINI).control?.node)
        assertNull(inspectAd(root, WECHAT, "com.tencent.mm.ui.LauncherUI").control)
        assertNull(inspectAd(mini(label("跳过", 225).apply { visibleToUser = false }), WECHAT, MINI).control)
        assertNull(inspectAd(mini(label("跳过", 225).apply { enabled = false }), WECHAT, MINI).control)
        assertNull(inspectAd(mini(label("关闭", 225)), WECHAT, MINI).control)
        val overlay = N("Button", 220, 120, 330, 205, clickable = true)
        assertNull(inspectAd(mini(label("跳过", 225)).add(overlay), WECHAT, MINI).control)
        assertNull(inspectAd(mini(label("跳过", 225), "消息"), WECHAT, MINI).control)
        assertNull(inspectAd(mini(label("跳过", 225), "广告").apply { isIncomplete = true }, WECHAT, MINI).control)
        assertNull(inspectAd(mini(label("跳过", 225).apply { packageName = MUSIC }), WECHAT, MINI).control)
        for (s in listOf("登录", "授权", "确认支付", "权限引导", "同意", "举报", "广告反馈", "领取奖励", "转账")) {
            assertNull(s, inspectAd(mini(label("跳过", 225)).add(label(s, 300)), WECHAT, MINI).control)
        }
    }

    @Test fun musicDescriptionNeedsFrameAndNoBroadParentClick() {
        val skip = N("View", 820, 100, 1030, 175, desc = "跳过", packageName = MUSIC)
        val frame = N(desc = "GdtAdFrame", packageName = MUSIC).add(N(clickable = true, packageName = MUSIC).add(skip))
        assertSame(skip, inspectAd(frame, MUSIC, SPLASH).control?.node)
        assertNull(inspectAd(frame, MUSIC, PLAYER + "Pay").control)
        assertNull(inspectAd(N(packageName = MUSIC).add(skip), MUSIC, SPLASH).control)
        assertNull(inspectAd(N(packageName = MUSIC).add(label("关闭", 110)), MUSIC, PLAYER).control)
    }

    @Test fun miniPopupRequiresDetachedCrossAboveAdAndNoSkip() {
        val icon = N(left = 900, top = 550, right = 990, bottom = 640)
        val inner = N(left = 900, top = 550, right = 990, bottom = 640).add(N("ImageView", 900, 550, 990, 640))
        val bar = N(top = 550, bottom = 640).add(N("TextView"), icon.add(inner))
        val card = N(left = 90, top = 660, right = 990, bottom = 1800).add(N("TextView", 100, 674, 160, 720, text = "广告"))
        val root = N().add(card, bar)
        assertSame(icon, inspectAd(root, WECHAT, MINI).control?.node)
        assertNull(inspectAd(root.add(label("跳过", 450)), WECHAT, MINI).control)
        assertSame(icon, inspectAd(N().add(bar, card), WECHAT, MINI).control?.node)
        inner.packageName = MUSIC
        assertNull(inspectAd(N().add(bar, card), WECHAT, MINI).control)
    }

    @Test fun webCountdownRequiresSeparateFullscreenImageInEitherChildOrder() {
        val timer = label("3跳过", 820)
        val image = N("Image")
        fun web(vararg children: N) = N("WebView").add(N("View").add(*children))
        assertSame(timer, inspectAd(web(image, timer), WECHAT, MINI).control?.node)
        assertSame(timer, inspectAd(web(timer, image), WECHAT, MINI).control?.node)
        assertNull(inspectAd(web(timer, N("Image", bottom = 300)), WECHAT, MINI).control)
        assertNull(inspectAd(web(image, timer).add(N("ImageButton", 800, 120, 1000, 190)), WECHAT, MINI).control)
    }

    @Test fun unrelatedSearchAndTabsDoNotSuppressAnAdButTypingDoes() {
        val root = mini(label("跳过", 225))
        val input = N("EditText", left = 50, top = 700, right = 920, bottom = 842).apply { editable = true }
        root.add(input, N().apply { checkable = true })
        assertNotNull(inspectAd(root, WECHAT, MINI).control)
        input.inputFocused = true
        assertNull(inspectAd(root, WECHAT, MINI).control)
    }

    // Optional integration pass over public snapshots outside the checkout. No screenshots are read.
    @Test fun publicSnapshotTargetsWhenProvided() {
        val dir = System.getenv("GKD_PUBLIC_SNAPSHOTS") ?: return
        for ((number, expected) in mapOf(12775410 to 6, 13426030 to 9, 13468987 to 8, 15520336 to 145,
            18207953 to 120, 15024812 to 236, 16114590 to null, 15108441 to 63, 16943989 to 225,
            16920797 to 218, 26677309 to 20, 13199282 to null, 16958795 to 74, 14609953 to null)) {
            val data = ZipFile(File(dir, "$number.zip")).use { zip ->
                val entry = zip.entries().asSequence().single { it.name.endsWith(".json") }
                Json.parseToJsonElement(zip.getInputStream(entry).bufferedReader().readText()).jsonObject
            }
            fun JsonObject.str(key: String) = get(key)?.jsonPrimitive?.contentOrNull
            fun JsonObject.int(key: String) = getValue(key).jsonPrimitive.int
            val nodes = mutableMapOf<Int, N>()
            val pkg = data.str("appId")!!
            for (n in data.getValue("nodes").jsonArray.map { it.jsonObject }.sortedBy { it.int("id") }) {
                val a = n.getValue("attr").jsonObject
                val node = N(a.str("name").orEmpty(), a.int("left"), a.int("top"), a.int("right"), a.int("bottom"),
                    a.str("text"), a.str("desc"), a.str("clickable").toBoolean(), pkg).apply {
                    visibleToUser = a.str("visibleToUser") != "false"
                    checkable = a.str("checkable").toBoolean()
                    editable = a.str("editable").toBoolean()
                    enabled = a.str("enabled") != "false"
                    longClickable = a.str("longClickable").toBoolean()
                }
                nodes[n.int("id")] = node
                nodes[n.int("pid")]?.add(node)
            }
            val result = inspectAd(nodes.getValue(0), pkg, data.str("activityId").orEmpty())
            assertEquals("$number · ${result.reason}", expected, nodes.entries.find { it.value === result.control?.node }?.key)
        }
    }

    private fun label(text: String, left: Int) = N("TextView", left, 129, left + 84, 184, text = text)
    private fun mini(skip: N, ad: String = "广告") = N().add(
        N(left = 33, top = 113, right = 347, bottom = 201).add(label(ad, 65), skip),
        N("ImageButton", 923, 111, 1055, 199, desc = "关闭", clickable = true),
    )

    private class N(
        override val className: String = "FrameLayout", override val left: Int = 0, override val top: Int = 0,
        override val right: Int = 1080, override val bottom: Int = 2400, override val text: String? = null,
        override val desc: String? = null, override val clickable: Boolean = false, override var packageName: String = WECHAT,
    ) : NodeAdapter {
        override val viewIdResourceName: String? = null
        override var isIncomplete = false
        override val focusable = false
        override var checkable = false
        override var longClickable = false
        override var inputFocused = false
        override val checked = false
        override var editable = false
        override var enabled = true
        override var visibleToUser = true
        override var parent: N? = null
        private val nodes = mutableListOf<N>()
        override val childCount get() = nodes.size
        override val index get() = parent?.nodes?.indexOf(this) ?: 0
        override val depth: Int get() = parent?.let { it.depth + 1 } ?: 0
        override fun childAt(index: Int) = nodes.getOrNull(index)
        override fun children() = nodes
        fun add(vararg children: N) = apply { children.forEach { it.parent = this; nodes.add(it) } }
    }
}
