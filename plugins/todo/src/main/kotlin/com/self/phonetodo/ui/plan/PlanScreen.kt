package com.self.phonetodo.ui.plan

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.self.phonetodo.data.TodoRepository
import com.self.phonetodo.domain.editedField
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.PlanStatus
import com.self.phonetodo.ui.components.PointsField

@Composable
internal fun PlanScreen(repository: TodoRepository, send: (Plan) -> Unit) {
    val data by repository.data.collectAsState()
    val plans =
        data
            .activePlans()
            .filter { it.status != PlanStatus.ARCHIVED }
            .sortedWith(
                compareBy<Plan> { it.sortOrder ?: Int.MAX_VALUE }
                    .thenByDescending { it.createdAt }
                    .thenBy { it.id }
            )
    val categories = plans.filter { it.parentId == null }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val category = categories.firstOrNull { it.id == selected } ?: categories.firstOrNull()
    var draft by remember { mutableStateOf<Plan?>(null) }
    fun newPlan(parent: String?) {
        draft = Plan(id = "", title = "", parentId = parent)
    }
    LazyColumn(
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("分类", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { newPlan(null) }) { Text("添加分类") }
            }
        }
        item {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                categories.forEach { plan ->
                    FilterChip(
                        plan.id == category?.id,
                        { selected = plan.id },
                        label = { Text(plan.title) },
                    )
                }
            }
        }
        if (category != null) {
            item {
                PlanRow(
                    category,
                    { draft = category },
                    { repository.togglePlanDone(category.id) },
                    { send(category) },
                    categories.indexOf(category) > 0,
                ) {
                    repository.movePlanUp(category.id, categories.map { it.id })
                }
            }
            item {
                HorizontalDivider()
                TextButton(onClick = { newPlan(category.id) }) { Text("添加规划") }
            }
            val children = plans.filter { it.parentId == category.id }
            itemsIndexed(children, key = { _, p -> p.id }) { index, plan ->
                PlanRow(
                    plan,
                    { draft = plan },
                    { repository.togglePlanDone(plan.id) },
                    { send(plan) },
                    index > 0,
                ) {
                    repository.movePlanUp(plan.id, children.map { it.id })
                }
                val subs = plans.filter { it.parentId == plan.id }
                subs.forEachIndexed { i, sub ->
                    Box(Modifier.padding(start = 14.dp)) {
                        PlanRow(
                            sub,
                            { draft = sub },
                            { repository.togglePlanDone(sub.id) },
                            { send(sub) },
                            i > 0,
                        ) {
                            repository.movePlanUp(sub.id, subs.map { it.id })
                        }
                    }
                }
            }
        }
    }
    draft?.let { plan ->
        var title by remember(plan) { mutableStateOf(plan.title) }
        var note by remember(plan) { mutableStateOf(plan.note) }
        var points by remember(plan) { mutableStateOf(plan.rewardPoints.toString()) }
        var confirmDelete by remember(plan) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { draft = null },
            title = { Text(if (plan.parentId == null) "规划分类" else "规划") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        title,
                        { title = it },
                        label = { Text("名称") },
                        singleLine = true,
                    )
                    OutlinedTextField(note, { note = it }, label = { Text("备注") })
                    PointsField(points, { points = it })
                    if (plan.id.isNotEmpty())
                        TextButton(
                            onClick = {
                                if (confirmDelete) {
                                    repository.deletePlan(plan.id)
                                    draft = null
                                } else confirmDelete = true
                            }
                        ) {
                            Text(if (confirmDelete) "确认删除" else "删除")
                        }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = title.isNotBlank(),
                    onClick = {
                        val value = points.toIntOrNull() ?: 0
                        if (plan.id.isEmpty()) {
                            val created =
                                repository.addPlan(
                                    title,
                                    note,
                                    parentId = plan.parentId,
                                    rewardPoints = value,
                                )
                            if (plan.parentId == null) selected = created?.id
                        } else
                            repository.updatePlan(plan.id) {
                                it.copy(
                                    title = editedField(plan.title, title.trim(), it.title),
                                    note = editedField(plan.note, note.trim(), it.note),
                                    rewardPoints =
                                        editedField(plan.rewardPoints, value, it.rewardPoints),
                                )
                            }
                        draft = null
                    },
                ) {
                    Text("保存")
                }
            },
            dismissButton = { TextButton(onClick = { draft = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun PlanRow(
    plan: Plan,
    edit: () -> Unit,
    toggle: () -> Unit,
    send: () -> Unit,
    canMove: Boolean,
    move: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(plan.isCompleted(), { toggle() })
        Column(Modifier.weight(1f).clickable(onClick = edit)) {
            Text(plan.title)
            if (plan.note.isNotBlank())
                Text(plan.note, style = MaterialTheme.typography.bodySmall, maxLines = 2)
        }
        if (canMove) TextButton(onClick = move) { Text("上移") }
        TextButton(onClick = send) { Text("→ 今日") }
    }
}
