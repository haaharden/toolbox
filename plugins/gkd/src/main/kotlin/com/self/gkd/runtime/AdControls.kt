package com.self.gkd.runtime

import com.self.gkd.engine.NodeAdapter
import com.self.gkd.model.BUILTIN_SPLASH_SUB_ID
import kotlin.math.abs

internal const val MUSIC = "com.kugou.android"
internal const val WECHAT = "com.tencent.mm"
internal const val PLAYER = "$MUSIC.app.MediaActivity"
internal const val SPLASH = "$MUSIC.app.splash.SplashActivity"
internal const val WARM_SPLASH = "$MUSIC.app.splash.foresplash.ForeNoBgSplashActivity"
internal const val MINI = "$WECHAT.plugin.appbrand.ui.AppBrandUI"
internal const val PROXY = "$WECHAT.plugin.appbrand.launching.AppBrandLaunchProxyUI"

internal fun protectedApp(pkg: String) = pkg == WECHAT || pkg == MUSIC

internal fun supportedPage(pkg: String, page: String) = when (pkg) {
    WECHAT -> page == PROXY || (page.startsWith(MINI) && page.removePrefix(MINI).let { suffix ->
        suffix.length <= 2 && suffix.all { it in '0'..'9' }
    })
    MUSIC -> page == SPLASH || page == WARM_SPLASH || page == PLAYER
    else -> false
}

internal enum class AdKind(val key: Int) { START(10), CARD(11), POPUP(12) }

internal data class AdControl(val kind: AdKind, val node: NodeAdapter, val panel: NodeAdapter) {
    fun accepts(rule: CompiledRule, candidate: NodeAdapter): Boolean =
        rule.action in listOf(RuleAction.CLICK, RuleAction.CLICK_NODE, RuleAction.CLICK_CENTER) &&
            rule.position == null && node.sameNode(candidate) &&
            (rule.subId != BUILTIN_SPLASH_SUB_ID || (!rule.isGlobal && rule.group.key == kind.key))
}

internal data class AdInspection(
    val control: AdControl? = null,
    val reason: String = "未找到可确认的广告关闭按钮",
    val clear: Boolean = false,
)

private val sensitive = Regex("登录|登陆|授权|支付|付款|转账|验证码|权限|隐私|同意|举报|反馈|不感兴趣|奖励|激励|看完视频|领取金币|继续观看|跳过引导|跳过此步|跳过验证")
private val countdown = Regex("(?:跳[过過]\\s*[0-9]{1,2}[sS秒]?|[0-9]{1,2}[sS秒]?\\s*跳[过過])")
private val skipLabels = setOf("跳过", "跳過", "GdtCountDownView")
private val adLabels = setOf("广告", "廣告")
private val musicFrames = setOf("SplashCard", "GdtAdFrame")
private fun NodeAdapter.type(name: String) = className?.substringAfterLast('.') == name
private fun NodeAdapter.hasLabel(labels: Set<String>) = text in labels || desc in labels
private fun NodeAdapter.isSkip() = hasLabel(skipLabels) || countdown.matches(text.orEmpty().trim()) ||
    countdown.matches(desc.orEmpty().trim())
private fun NodeAdapter.blank() = text.isNullOrBlank() && desc.isNullOrBlank()
private fun NodeAdapter.contains(n: NodeAdapter) = n.left >= left - 2 && n.right <= right + 2 &&
    n.top >= top - 2 && n.bottom <= bottom + 2
private fun NodeAdapter.parents() = generateSequence(parent) { it.parent }.take(7)
private fun NodeAdapter.visible() = visibleToUser && width > 0 && height > 0
private fun NodeAdapter.valid() = visible() && enabled && !editable && !checkable && !scrollable && !longClickable

/** Narrow, local evidence. Never fall back to an ancestor covering the creative or to a fixed point. */
internal fun inspectAd(root: NodeAdapter, pkg: String, page: String): AdInspection {
    if (!supportedPage(pkg, page)) return AdInspection(reason = if (page.isEmpty()) "尚未确认当前页面" else "当前页面不在支持范围内")
    if (root.packageName != pkg || !root.visible() || root.childCount == 0) return AdInspection(reason = "页面没有提供可读控件")
    val visible = ArrayList<NodeAdapter>()
    val queue = ArrayDeque<NodeAdapter>()
    var visited = 0
    queue.add(root)
    while (queue.isNotEmpty()) {
        val n = queue.removeFirst()
        if (n.visible()) {
            if (n.editable && n.inputFocused || listOfNotNull(n.text, n.desc).any { sensitive.containsMatchIn(it) }) {
                return AdInspection(reason = "页面含敏感操作，已停止自动点击")
            }
            visible.add(n)
        }
        if (++visited + n.childCount + queue.size > 1000 || n.depth >= 60 || root.isIncomplete) {
            return AdInspection(reason = "页面控件读取不完整")
        }
        queue.addAll(n.children())
    }
    if (root.isIncomplete) return AdInspection(reason = "页面控件读取不完整")
    val ads = visible.filter { it.hasLabel(adLabels) && it.packageName == pkg }
    val skips = visible.filter { it.isSkip() && it.packageName == pkg }
    val candidates = mutableListOf<AdControl>()
    fun offer(kind: AdKind, target: NodeAdapter, panel: NodeAdapter) {
        val x = target.left + target.width / 2
        val y = target.top + target.height / 2
        // Reject overlapping controls. A full-screen background often belongs to the page under a modal.
        val obscured = visible.any { other ->
            (other.editable || (other.clickable || other.longClickable) && other.width < root.width * .4 &&
                other.height < root.height * .3) && x in other.left until other.right &&
                y in other.top until other.bottom && !target.sameNode(other) && target.parents().none { it.sameNode(other) }
        }
        if (!obscured && target.valid() && target.packageName == pkg && root.contains(target) && panel.contains(target) &&
            panel.visible() && panel.packageName == pkg && target.parents().none { !it.enabled || it.editable || it.checkable } &&
            candidates.none { it.node.sameNode(target) }
        ) candidates.add(AdControl(kind, target, panel))
    }
    for (skip in skips) {
        if (!skip.valid() || skip.childCount != 0 || skip.width > root.width * .45 || skip.height > root.height * .23 ||
            skip.top > root.top + root.height * .22 || listOfNotNull(skip.text, skip.desc).any {
                it.isNotBlank() && it !in skipLabels && !countdown.matches(it.trim())
            }) continue
        val parent = skip.parent ?: continue
        if (pkg == MUSIC) {
            val frame = skip.parents().firstOrNull { it.desc in musicFrames } ?: continue
            if (skip.left > root.left + root.width / 2 && (skip.clickable || parent.clickable && parent.childCount == 1)) {
                offer(AdKind.START, skip, frame)
            }
        } else if (skip.type("TextView") && skip.height < root.height * .09) {
            // Native mini-program pill. Both labels must be inside the same small, top-left container.
            val pill = skip.parents().firstOrNull { p ->
                p.type("FrameLayout") && p.width < root.width * .55 && p.height < root.height * .1 &&
                    p.right < root.left + root.width * .65 && ads.any { ad ->
                        ad.type("TextView") && ad.right <= skip.left && ad.bottom > skip.top && ad.top < skip.bottom &&
                            ad.parents().any { it.sameNode(p) } && p.contains(ad)
                    }
            }
            if (pill != null) offer(AdKind.START, skip, pill)
            // WebView countdown and a full-screen image, below and separate from the system capsule.
            if (countdown.matches(skip.text.orEmpty()) && parent.type("View") && parent.childCount == 2 &&
                parent.parent?.type("WebView") == true && skip.index in 0..1 && skip.left > root.left + root.width * .6 &&
                parent.childAt(1 - skip.index)?.let { it.type("Image") && it.visible() && it.packageName == pkg &&
                    it.width >= root.width * .9 && it.height >= root.height * .85 && it.contains(skip) } == true &&
                visible.none { it.type("ImageButton") && it.bottom > skip.top && it.top < skip.bottom && it.right > skip.left }
            ) offer(AdKind.START, skip, parent)
        }
    }
    if (page == PLAYER) {
        for (ad in ads) {
            val row = ad.parent ?: continue
            val card = if (row.type("LinearLayout") && row.childCount == 1) row.parent ?: continue else row
            val anchor = if (card === row) ad else row
            val icon = card.childAt(anchor.index + 1) ?: continue
            if (ad.type("TextView") && icon.clickable && icon.blank() && icon.childCount == 0 &&
                icon.width <= root.width * .16 && icon.height <= root.width * .16 && icon.left >= ad.right - ad.width / 3 &&
                icon.bottom > ad.top && icon.top < ad.bottom && icon.index == card.childCount - 1 &&
                ((card.type("FrameLayout") && card.clickable && icon.type("ImageView") && card.childCount == 5) ||
                    (card.type("RelativeLayout") && card.childCount == 2 && icon.type("ImageButton") && anchor === row))
            ) offer(AdKind.CARD, icon, card)
        }
        visible.filter { it.text == "关闭广告" || it.desc == "关闭广告" }.forEach { close ->
            if (close.clickable && close.width < root.width * .35 && close.height < root.height * .12 &&
                listOfNotNull(close.text, close.desc).all { it == "关闭广告" }) {
                close.parent?.let { offer(AdKind.CARD, close, it) }
            }
        }
    }
    if (pkg == WECHAT && skips.isEmpty()) {
        for (ad in ads.filter { it.type("TextView") }) {
            for (card in ad.parents()) {
                if (!card.type("FrameLayout") || card.width !in (root.width * .65).toInt()..(root.width * .95).toInt() ||
                    card.height < root.height * .25 || ad.left > card.left + card.width * .2 || ad.top > card.top + card.height * .1) continue
                // Framework views can be sorted by screen position while virtual nodes keep drawing order.
                val container = card.parent ?: continue
                val bar = listOf(card.index - 1, card.index + 1).filter { it in 0 until container.childCount }
                    .mapNotNull { container.childAt(it) }.singleOrNull {
                        it.type("FrameLayout") && it.childCount == 2 && it.visible() && it.bottom <= card.top &&
                            it.packageName == pkg && it.blank() && it.enabled && it.right >= card.right - 3
                    } ?: continue
                val icon = bar.childAt(1) ?: continue
                val inner = icon.childAt(0) ?: continue
                val image = inner.childAt(0) ?: continue
                if (bar.childAt(0)?.let { it.type("TextView") && it.blank() } == true &&
                    icon.type("FrameLayout") && inner.type("FrameLayout") && icon.childCount == 1 && inner.childCount == 1 &&
                    image.type("ImageView") && image.childCount == 0 && image.valid() && image.blank() && inner.blank() && icon.blank() &&
                    image.packageName == pkg && inner.packageName == pkg && inner.valid() &&
                    abs(icon.width - icon.height) <= 3 && icon.width in root.width / 20..root.width / 8 &&
                    abs(card.right - icon.right) <= 3 && icon.bottom <= card.top && card.top - icon.bottom <= icon.height / 2 &&
                    icon.top > root.top + root.height * .15 && icon.contains(image) && bar.contains(icon)
                ) offer(AdKind.POPUP, icon, container)
            }
        }
    }
    return when {
        root.isIncomplete -> AdInspection(reason = "页面控件读取不完整")
        candidates.size > 1 -> AdInspection(reason = "多个疑似按钮，已停止自动点击")
        candidates.size == 1 -> AdInspection(candidates.single(), "已找到广告控件")
        ads.isNotEmpty() -> AdInspection(reason = "发现广告，但没有可靠的关闭按钮")
        else -> AdInspection(clear = skips.isEmpty())
    }
}
