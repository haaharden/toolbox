package com.self.phonetodo

import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.model.PlanHorizonType
import com.self.phonetodo.model.PlanScope
import com.self.phonetodo.model.PlanStatus
import com.self.toolbox.pluginapi.PluginAction
import com.self.toolbox.pluginapi.PluginActionResult
import org.json.JSONArray
import org.json.JSONObject

/**
 * Zero-coupling [PluginAction] capabilities published by [TodoPlugin] onto `PluginActionBus`.
 * Any other plugin (such as an AI assistant) can discover and invoke these actions without
 * importing `:plugin-todo`.
 */
internal fun createTodoPluginActions(plugin: TodoPlugin): List<PluginAction> = listOf(
    object : PluginAction {
        override val id: String = "todo_list_today"
        override val title: String = "查看今日待办与规划概览"
        override val description: String = "获取今天的未完成待办、进行中的个人规划、每日习惯打卡进度与未收纳碎碎念条数。"
        override val paramsSchemaJson: String = """{"type":"object","properties":{"include_done":{"type":"boolean","description":"是否包含今日已完成待办，默认 false"}}}"""

        override suspend fun execute(argsJson: String): PluginActionResult {
            val repo = plugin.requireTodoRepository()
            val settings = plugin.requireSettingsRepository().settings.value
            val args = runCatching { JSONObject(argsJson.ifBlank { "{}" }) }.getOrDefault(JSONObject())
            val includeDone = args.optBoolean("include_done", false)
            val nowMs = System.currentTimeMillis()
            val todayKey = PlannerEngine.todayDayKey(nowMs)
            val data = repo.data.value
            val activePlans = data.activePlans().filter { it.status == PlanStatus.ACTIVE }
            val planTitleById = data.activePlans().associate { it.id to it.title }
            val todayTodos = data.activeTodos()
                .filter { it.parentId == null && PlannerEngine.matchesDayView(it, todayKey, nowMs) }
                .filter { includeDone || !it.done }
            val activeMemos = data.activeMemos()
            val tidy = PlannerEngine.evaluateMemoTidy(
                activeMemos = activeMemos,
                memoLastTidiedAt = data.memoLastTidiedAt,
                enabled = settings.memoTidyEnabled,
                threshold = settings.memoTidyThreshold,
                maxDays = settings.memoTidyMaxDays,
                lastRemindedDay = settings.memoLastRemindedDay,
                nowMs = nowMs,
            )
            val habitsSummary = PlannerEngine.habitDaySummary(data.activeHabits(), todayKey)

            val todosArr = JSONArray()
            todayTodos.forEach { t ->
                val obj = JSONObject()
                    .put("id", t.id)
                    .put("text", t.text)
                    .put("done", t.done)
                    .put("pinned", t.pinned)
                if (t.planId != null) {
                    obj.put("plan_id", t.planId)
                    planTitleById[t.planId]?.let { obj.put("plan_title", it) }
                }
                todosArr.put(obj)
            }
            val plansArr = JSONArray()
            activePlans.forEach { p ->
                val linked = data.activeTodos().filter { it.parentId == null && it.planId == p.id }
                val prog = PlannerEngine.computePlanProgress(p, linked)
                plansArr.put(
                    JSONObject()
                        .put("id", p.id)
                        .put("title", p.title)
                        .put("percent", prog.percent)
                        .put("progress_label", prog.sourceLabel),
                )
            }
            val payload = JSONObject()
                .put("today", todayKey)
                .put("pending_count", todayTodos.count { !it.done })
                .put("todos", todosArr)
                .put("active_plans_count", activePlans.size)
                .put("active_plans", plansArr)
                .put("habits_done", habitsSummary.completedCount)
                .put("habits_total", habitsSummary.totalCount)
                .put("active_memos_count", activeMemos.size)
                .put("memos_need_tidy", tidy.needsTidy)

            val summary = buildString {
                append("今日（$todayKey）有 ${todayTodos.count { !it.done }} 项未完成待办")
                if (activePlans.isNotEmpty()) {
                    append("，进行中规划 ${activePlans.size} 项")
                }
                if (habitsSummary.totalCount > 0) {
                    append("，习惯已完成 ${habitsSummary.completedCount}/${habitsSummary.totalCount}")
                }
                append("，未收纳碎碎念 ${activeMemos.size} 条")
                if (tidy.needsTidy) append("（已触发收纳提醒）")
            }
            return PluginActionResult(ok = true, summary = summary, payloadJson = payload.toString())
        }
    },

    object : PluginAction {
        override val id: String = "todo_add_task"
        override val title: String = "添加待办"
        override val description: String = "新建一条待办事项，可安排到今天/明天/指定日期或放入所有待办（不限日期），并可选关联到某个个人规划。"
        override val paramsSchemaJson: String =
            """{"type":"object","properties":{"text":{"type":"string","description":"待办内容"},"scope":{"type":"string","enum":["day","backlog"],"description":"是否安排执行日期：day=安排日期（默认），backlog=不限日期仅放所有待办"},"day_offset":{"type":"integer","description":"当 scope 为 day 时的日期偏移：0=今天，1=明天，2=后天，默认 0"},"pinned":{"type":"boolean","description":"是否置顶，默认 false"},"plan_id":{"type":"string","description":"可选：关联的规划 ID"},"plan_title":{"type":"string","description":"可选：按名称模糊匹配关联的规划"}},"required":["text"]}"""

        override suspend fun execute(argsJson: String): PluginActionResult {
            val repo = plugin.requireTodoRepository()
            val args = runCatching { JSONObject(argsJson) }.getOrNull()
                ?: return PluginActionResult(ok = false, summary = "参数 JSON 无效")
            val text = args.optString("text", "").trim()
            if (text.isBlank()) {
                return PluginActionResult(ok = false, summary = "待办内容不能为空")
            }
            val nowMs = System.currentTimeMillis()
            val todayKey = PlannerEngine.todayDayKey(nowMs)
            val scopeStr = args.optString("scope", "day").lowercase()
            val dayOffset = args.optInt("day_offset", 0).toLong()
            val pinned = args.optBoolean("pinned", false)
            val rawPlanId = args.optString("plan_id", "").trim()
            val rawPlanTitle = args.optString("plan_title", "").trim()

            val activePlans = repo.data.value.activePlans()
            val matchedPlan = when {
                rawPlanId.isNotBlank() -> activePlans.firstOrNull { it.id == rawPlanId }
                rawPlanTitle.isNotBlank() -> activePlans.firstOrNull { it.title.contains(rawPlanTitle, ignoreCase = true) }
                else -> null
            }

            val (planScope, planTarget, label) = when (scopeStr) {
                "backlog", "none", "all" -> Triple(PlanScope.BACKLOG, null, "所有待办")
                else -> {
                    val targetDay = PlannerEngine.shiftDayKey(todayKey, dayOffset)
                    val dayLabel = when (dayOffset) {
                        0L -> "今天"
                        1L -> "明天"
                        else -> targetDay
                    }
                    Triple(PlanScope.DAY, targetDay, dayLabel)
                }
            }

            val created = repo.addTodo(
                text = text,
                categoryId = null,
                reminder = null,
                strongAlert = false,
                pinned = pinned,
                planScope = planScope,
                planTarget = planTarget,
                planId = matchedPlan?.id,
            ) ?: return PluginActionResult(ok = false, summary = "创建待办失败")
            val payload = JSONObject()
                .put("id", created.id)
                .put("text", created.text)
                .put("scope", planScope.name)
                .put("target", planTarget)
            if (matchedPlan != null) {
                payload.put("plan_id", matchedPlan.id).put("plan_title", matchedPlan.title)
            }
            val planSuffix = matchedPlan?.let { "（已关联规划「${it.title}」）" }.orEmpty()
            return PluginActionResult(
                ok = true,
                summary = "已添加待办「${created.text}」到$label$planSuffix",
                payloadJson = payload.toString(),
            )
        }
    },

    object : PluginAction {
        override val id: String = "todo_complete_task"
        override val title: String = "完成待办"
        override val description: String = "根据待办 ID 或标题关键词将一条未完成待办标记为已完成。"
        override val paramsSchemaJson: String =
            """{"type":"object","properties":{"todo_id":{"type":"string","description":"待办 ID（可选）"},"keyword":{"type":"string","description":"待办标题关键词（当未提供 todo_id 时用于匹配）"}}}"""

        override suspend fun execute(argsJson: String): PluginActionResult {
            val repo = plugin.requireTodoRepository()
            val args = runCatching { JSONObject(argsJson) }.getOrNull()
                ?: return PluginActionResult(ok = false, summary = "参数 JSON 无效")
            val todoId = args.optString("todo_id", "").trim()
            val keyword = args.optString("keyword", "").trim()
            val pending = repo.data.value.activeTodos().filter { !it.done }
            val target = when {
                todoId.isNotBlank() -> pending.firstOrNull { it.id == todoId }
                keyword.isNotBlank() -> pending.firstOrNull { it.text.contains(keyword, ignoreCase = true) }
                else -> null
            } ?: return PluginActionResult(ok = false, summary = "未找到匹配的未完成待办")

            repo.toggleTodoDone(target.id)
            return PluginActionResult(
                ok = true,
                summary = "已完成待办「${target.text}」",
                payloadJson = JSONObject().put("id", target.id).put("text", target.text).toString(),
            )
        }
    },

    object : PluginAction {
        override val id: String = "plan_list"
        override val title: String = "查看个人规划"
        override val description: String = "列出当前个人规划列表、进度、阶段焦点及关联待办统计。"
        override val paramsSchemaJson: String =
            """{"type":"object","properties":{"status":{"type":"string","enum":["all","active","idea","completed"],"description":"按状态筛选，默认 active"}}}"""

        override suspend fun execute(argsJson: String): PluginActionResult {
            val repo = plugin.requireTodoRepository()
            val args = runCatching { JSONObject(argsJson.ifBlank { "{}" }) }.getOrDefault(JSONObject())
            val statusFilter = args.optString("status", "active").lowercase()
            val todayKey = PlannerEngine.todayDayKey()
            val data = repo.data.value
            val allPlans = PlannerEngine.sortPlans(data.activePlans())
            val filtered = when (statusFilter) {
                "all" -> allPlans
                "idea" -> allPlans.filter { it.status == PlanStatus.IDEA }
                "completed" -> allPlans.filter { it.status == PlanStatus.COMPLETED || it.status == PlanStatus.ARCHIVED }
                else -> allPlans.filter { it.status == PlanStatus.ACTIVE }
            }
            val arr = JSONArray()
            filtered.forEach { p ->
                val linked = data.activeTodos().filter { it.parentId == null && it.planId == p.id }
                val prog = PlannerEngine.computePlanProgress(p, linked)
                arr.put(
                    JSONObject()
                        .put("id", p.id)
                        .put("title", p.title)
                        .put("status", p.status.name)
                        .put("horizon", PlannerEngine.formatPlanHorizonBadge(p, todayKey))
                        .put("percent", prog.percent)
                        .put("progress_label", prog.sourceLabel)
                        .put("note", p.note),
                )
            }
            val payload = JSONObject()
                .put("stage_focus", data.stageFocus.text)
                .put("total", filtered.size)
                .put("plans", arr)
            return PluginActionResult(
                ok = true,
                summary = "当前共有 ${filtered.size} 项规划",
                payloadJson = payload.toString(),
            )
        }
    },

    object : PluginAction {
        override val id: String = "plan_create"
        override val title: String = "新建个人规划"
        override val description: String = "创建一条独立的个人规划（目标/项目/方向），与日常待办解耦，可附带思路说明和目标周期。"
        override val paramsSchemaJson: String =
            """{"type":"object","properties":{"title":{"type":"string","description":"规划标题"},"note":{"type":"string","description":"规划思路、达成标准或备注（可选）"},"status":{"type":"string","enum":["active","idea"],"description":"状态，默认 active"},"horizon":{"type":"string","enum":["open","month","quarter","year"],"description":"目标周期类型，默认 open（长期不限）"}},"required":["title"]}"""

        override suspend fun execute(argsJson: String): PluginActionResult {
            val repo = plugin.requireTodoRepository()
            val args = runCatching { JSONObject(argsJson) }.getOrNull()
                ?: return PluginActionResult(ok = false, summary = "参数 JSON 无效")
            val title = args.optString("title", "").trim()
            if (title.isBlank()) {
                return PluginActionResult(ok = false, summary = "规划标题不能为空")
            }
            val note = args.optString("note", "").trim()
            val status = if (args.optString("status", "active").equals("idea", ignoreCase = true)) {
                PlanStatus.IDEA
            } else {
                PlanStatus.ACTIVE
            }
            val horizon = when (args.optString("horizon", "open").lowercase()) {
                "month" -> PlanHorizonType.MONTH
                "quarter" -> PlanHorizonType.QUARTER
                "year" -> PlanHorizonType.YEAR
                else -> PlanHorizonType.OPEN
            }
            val todayKey = PlannerEngine.todayDayKey()
            val periodKey = PlannerEngine.defaultPeriodKeyForHorizon(horizon, todayKey)
            val created = repo.addPlan(
                title = title,
                note = note,
                status = status,
                horizonType = horizon,
                periodKey = periodKey,
            ) ?: return PluginActionResult(ok = false, summary = "创建规划失败")
            return PluginActionResult(
                ok = true,
                summary = "已创建规划「${created.title}」",
                payloadJson = JSONObject()
                    .put("id", created.id)
                    .put("title", created.title)
                    .put("status", created.status.name)
                    .toString(),
            )
        }
    },

    object : PluginAction {
        override val id: String = "todo_add_memo"
        override val title: String = "记录碎碎念"
        override val description: String = "快速记录一条碎碎念（想法、备忘、灵感），不占用待办和规划列表。"
        override val paramsSchemaJson: String =
            """{"type":"object","properties":{"text":{"type":"string","description":"碎碎念内容"}},"required":["text"]}"""

        override suspend fun execute(argsJson: String): PluginActionResult {
            val repo = plugin.requireTodoRepository()
            val args = runCatching { JSONObject(argsJson) }.getOrNull()
                ?: return PluginActionResult(ok = false, summary = "参数 JSON 无效")
            val text = args.optString("text", "").trim()
            if (text.isBlank()) {
                return PluginActionResult(ok = false, summary = "碎碎念内容不能为空")
            }
            val created = repo.addMemo(text)
                ?: return PluginActionResult(ok = false, summary = "写入碎碎念失败")
            val activeCount = repo.data.value.activeMemos().size
            return PluginActionResult(
                ok = true,
                summary = "已记下碎碎念「${created.content}」（当前未收纳 $activeCount 条）",
                payloadJson = JSONObject()
                    .put("id", created.id)
                    .put("content", created.content)
                    .put("active_memos_count", activeCount)
                    .toString(),
            )
        }
    },

    object : PluginAction {
        override val id: String = "todo_list_memos"
        override val title: String = "查看未收纳碎碎念"
        override val description: String = "列出当前尚未收纳归档的碎碎念条目，便于回顾或整理。"
        override val paramsSchemaJson: String =
            """{"type":"object","properties":{"limit":{"type":"integer","description":"最多返回条数，默认 20"}}}"""

        override suspend fun execute(argsJson: String): PluginActionResult {
            val repo = plugin.requireTodoRepository()
            val args = runCatching { JSONObject(argsJson.ifBlank { "{}" }) }.getOrDefault(JSONObject())
            val limit = args.optInt("limit", 20).coerceIn(1, 100)
            val memos = repo.data.value.activeMemos()
            val arr = JSONArray()
            memos.take(limit).forEach { m ->
                arr.put(JSONObject().put("id", m.id).put("content", m.content).put("createdAt", m.createdAt))
            }
            return PluginActionResult(
                ok = true,
                summary = "当前共有 ${memos.size} 条未收纳碎碎念",
                payloadJson = JSONObject()
                    .put("total", memos.size)
                    .put("items", arr)
                    .toString(),
            )
        }
    },
)
