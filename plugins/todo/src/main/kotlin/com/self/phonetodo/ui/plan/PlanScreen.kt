package com.self.phonetodo.ui.plan

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.self.phonetodo.data.TodoRepository
import com.self.phonetodo.domain.editedField
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.PlanMilestone
import com.self.phonetodo.model.PlanStatus
import com.self.phonetodo.ui.components.AnimatedTodoCheckbox
import com.self.phonetodo.ui.components.EditorSheetContainer
import com.self.phonetodo.ui.components.PointsField
import com.self.phonetodo.ui.components.SubtaskCheckbox
import com.self.phonetodo.ui.components.TodoHaptics
import com.self.phonetodo.ui.components.TodoMotion
import com.self.phonetodo.ui.components.firstLineOpticalOffsets
import com.self.phonetodo.ui.components.parsePointsInput
import com.self.phonetodo.ui.theme.WarmStudioAlertDialog
import com.self.phonetodo.ui.theme.contrastForegroundOn
import com.self.phonetodo.ui.theme.studioColors
import com.self.phonetodo.ui.theme.warmStudioFilterChipBorder
import com.self.phonetodo.ui.theme.warmStudioFilterChipColors
import com.self.phonetodo.ui.theme.warmStudioTextFieldColors
import java.util.UUID

@Composable
internal fun PlanScreen(
    repository: TodoRepository,
    expandSubplansByDefault: Boolean = false,
    openCreateTrigger: Int = 0,
    bottomPadding: Dp = 108.dp,
    send: (Plan) -> Unit,
) {
    val data by repository.data.collectAsState()
    val visiblePlans = remember(data) {
        data.activePlans()
            .filter { it.status != PlanStatus.ARCHIVED }
            .sortedWith(
                compareBy<Plan> { it.sortOrder ?: Int.MAX_VALUE }
                    .thenByDescending { it.createdAt }
                    .thenBy { it.id },
            )
    }

    PlanScreenContent(
        plans = visiblePlans,
        expandSubplansByDefault = expandSubplansByDefault,
        openCreateTrigger = openCreateTrigger,
        bottomPadding = bottomPadding,
        onToggleDone = { repository.togglePlanDone(it) },
        onSendToToday = send,
        onMoveUp = { id, siblings -> repository.movePlanUp(id, siblings) },
        onCreatePlan = { title, note, parentId, points, milestones ->
            repository.addPlan(
                title = title,
                note = note,
                parentId = parentId,
                rewardPoints = points,
                milestones = milestones,
            )
        },
        onUpdatePlan = { initial, title, note, points, milestones ->
            repository.updatePlan(initial.id) { current ->
                current.copy(
                    title = editedField(initial.title, title.trim(), current.title),
                    note = editedField(initial.note, note.trim(), current.note),
                    rewardPoints = editedField(initial.rewardPoints, points, current.rewardPoints),
                    milestones = editedField(initial.milestones, milestones, current.milestones),
                )
            }
        },
        onDeletePlan = { repository.deletePlan(it) },
    )
}

@Composable
internal fun PlanScreenContent(
    plans: List<Plan>,
    expandSubplansByDefault: Boolean,
    openCreateTrigger: Int,
    bottomPadding: Dp,
    onToggleDone: (String) -> Unit,
    onSendToToday: (Plan) -> Unit,
    onMoveUp: (String, List<String>) -> Unit,
    onCreatePlan: (title: String, note: String, parentId: String?, points: Int, milestones: List<PlanMilestone>) -> Plan?,
    onUpdatePlan: (initial: Plan, title: String, note: String, points: Int, milestones: List<PlanMilestone>) -> Unit,
    onDeletePlan: (String) -> Unit,
) {
    val view = LocalView.current
    val colors = MaterialTheme.colorScheme
    val studio = MaterialTheme.studioColors
    val chipColors = warmStudioFilterChipColors()

    val categories = remember(plans) { plans.filter { it.parentId == null } }
    val childrenByParent = remember(plans) { plans.filter { it.parentId != null }.groupBy { it.parentId!! } }

    var selectedCategoryId by rememberSaveable { mutableStateOf<String?>(null) }
    val activeCategory = categories.firstOrNull { it.id == selectedCategoryId } ?: categories.firstOrNull()
    var toggledSubplanIds by remember(expandSubplansByDefault) { mutableStateOf(setOf<String>()) }
    var editingDraft by remember { mutableStateOf<Plan?>(null) }
    var pendingDeletePlan by remember { mutableStateOf<Plan?>(null) }
    var handledCreateTrigger by remember { mutableStateOf(openCreateTrigger) }

    fun isSubplansExpanded(planId: String): Boolean = (planId in toggledSubplanIds) xor expandSubplansByDefault

    fun toggleSubplansExpanded(planId: String) {
        TodoHaptics.tick(view)
        toggledSubplanIds = if (planId in toggledSubplanIds) toggledSubplanIds - planId else toggledSubplanIds + planId
    }

    LaunchedEffect(openCreateTrigger) {
        if (openCreateTrigger > handledCreateTrigger) {
            handledCreateTrigger = openCreateTrigger
            editingDraft = Plan(id = "", title = "", parentId = activeCategory?.id)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Category pill strip + "+ 分类"
            item(key = "category_strip") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    categories.forEach { cat ->
                        val catChildren = childrenByParent[cat.id].orEmpty()
                        val catDone = catChildren.count { it.isCompleted() }
                        val selected = cat.id == activeCategory?.id
                        val countSuffix = if (catChildren.isNotEmpty()) " $catDone/${catChildren.size}" else ""
                        FilterChip(
                            selected = selected,
                            onClick = {
                                TodoHaptics.tick(view)
                                selectedCategoryId = cat.id
                            },
                            label = {
                                Text(
                                    text = cat.title + countSuffix,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            colors = chipColors,
                            border = warmStudioFilterChipBorder(selected),
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = studio.surfaceSubtle,
                        contentColor = colors.onSurfaceVariant,
                        border = BorderStroke(0.5.dp, colors.outlineVariant),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable {
                                TodoHaptics.tick(view)
                                editingDraft = Plan(id = "", title = "", parentId = null)
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                tint = studio.terracotta,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "分类",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                color = colors.onSurface,
                            )
                        }
                    }
                }
            }

            if (activeCategory == null) {
                item(key = "plans_empty_root") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surface,
                        contentColor = colors.onSurface,
                        border = BorderStroke(0.5.dp, colors.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 22.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.primaryContainer,
                                modifier = Modifier.size(44.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Flag,
                                        contentDescription = null,
                                        tint = colors.onPrimaryContainer,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                            Text(
                                text = "还没有规划分类",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.onSurface,
                            )
                            Text(
                                text = "先建一个分类（如学习、工作、健康），再拆解长期规划与里程碑，需要执行时一键发送到今日待办。",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(4.dp))
                            Button(
                                onClick = {
                                    TodoHaptics.confirm(view)
                                    editingDraft = Plan(id = "", title = "", parentId = null)
                                },
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text("新建第一个分类", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            } else {
                val categoryPlans = childrenByParent[activeCategory.id].orEmpty()
                val doneCount = categoryPlans.count { it.isCompleted() }
                val totalCount = categoryPlans.size
                val progressFrac = if (totalCount > 0) doneCount.toFloat() / totalCount.toFloat() else 0f
                val catIndex = categories.indexOfFirst { it.id == activeCategory.id }

                // Category Header Card (NO dangerous select-all checkbox!)
                item(key = "cat_header_${activeCategory.id}") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surface,
                        contentColor = colors.onSurface,
                        border = BorderStroke(0.5.dp, colors.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = activeCategory.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colors.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (activeCategory.note.isNotBlank()) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = activeCategory.note,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (catIndex > 0) {
                                    IconButton(
                                        onClick = {
                                            TodoHaptics.tick(view)
                                            onMoveUp(activeCategory.id, categories.map { it.id })
                                        },
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ArrowUpward,
                                            contentDescription = "分类前移",
                                            tint = colors.onSurfaceVariant,
                                            modifier = Modifier.size(17.dp),
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        TodoHaptics.tap(view)
                                        editingDraft = activeCategory
                                    },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = "编辑分类",
                                        tint = colors.onSurfaceVariant,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        TodoHaptics.tick(view)
                                        pendingDeletePlan = activeCategory
                                    },
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "删除分类",
                                        tint = colors.error,
                                        modifier = Modifier.size(17.dp),
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(studio.surfaceSubtle),
                                ) {
                                    if (progressFrac > 0f) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(progressFrac)
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(studio.success),
                                        )
                                    }
                                }
                                Text(
                                    text = if (totalCount == 0) "尚未添加规划" else "已完成 $doneCount/$totalCount",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (totalCount > 0 && doneCount == totalCount) studio.success else colors.onSurfaceVariant,
                                )
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = colors.primary,
                                    contentColor = colors.onPrimary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable {
                                            TodoHaptics.confirm(view)
                                            editingDraft = Plan(id = "", title = "", parentId = activeCategory.id)
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Add,
                                            contentDescription = null,
                                            tint = colors.onPrimary,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = "规划",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.onPrimary,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Plans List under active category
                if (categoryPlans.isEmpty()) {
                    item(key = "cat_empty_${activeCategory.id}") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = colors.surface,
                            contentColor = colors.onSurface,
                            border = BorderStroke(0.5.dp, colors.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        TodoHaptics.tap(view)
                                        editingDraft = Plan(id = "", title = "", parentId = activeCategory.id)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    tint = studio.terracotta,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "在「${activeCategory.title}」下添加第一条规划",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    itemsIndexed(categoryPlans, key = { _, p -> p.id }) { index, plan ->
                        val subs = childrenByParent[plan.id].orEmpty()
                        val expanded = isSubplansExpanded(plan.id)
                        PlanGroupCard(
                            plan = plan,
                            subPlans = subs,
                            expanded = expanded,
                            canMoveUp = index > 0,
                            onToggleExpand = { toggleSubplansExpanded(plan.id) },
                            onEditPlan = { target ->
                                TodoHaptics.tap(view)
                                editingDraft = target
                            },
                            onToggleDone = onToggleDone,
                            onSendToToday = onSendToToday,
                            onMoveUp = { onMoveUp(plan.id, categoryPlans.map { it.id }) },
                            onMoveSubUp = { subId -> onMoveUp(subId, subs.map { it.id }) },
                            onAddSubPlan = {
                                TodoHaptics.tap(view)
                                editingDraft = Plan(id = "", title = "", parentId = plan.id)
                            },
                        )
                    }
                }
            }
        }

        // Warm Studio Bottom Sheet Editor (replaces AlertDialog)
        editingDraft?.let { draft ->
            PlanEditorSheet(
                draft = draft,
                isCategory = draft.parentId == null,
                onDismiss = { editingDraft = null },
                onSave = { title, note, points, milestones ->
                    if (draft.id.isEmpty()) {
                        val created = onCreatePlan(title, note, draft.parentId, points, milestones)
                        if (draft.parentId == null && created != null) {
                            selectedCategoryId = created.id
                        }
                    } else {
                        onUpdatePlan(draft, title, note, points, milestones)
                    }
                    editingDraft = null
                },
                onRequestDelete = if (draft.id.isNotEmpty()) {
                    {
                        editingDraft = null
                        pendingDeletePlan = draft
                    }
                } else {
                    null
                },
            )
        }
    }

    // Delete confirmation dialog explicitly listing affected child count
    pendingDeletePlan?.let { target ->
        val directChildren = childrenByParent[target.id].orEmpty()
        val grandChildrenCount = directChildren.sumOf { childrenByParent[it.id].orEmpty().size }
        val totalDescendants = directChildren.size + grandChildrenCount
        val titleText = if (target.parentId == null) "删除分类" else "删除规划"
        val bodyText = if (totalDescendants > 0) {
            "「${target.title}」下还有 $totalDescendants 项子内容，删除后将一并移除，确定继续吗？"
        } else {
            "确定删除「${target.title}」吗？"
        }
        WarmStudioAlertDialog(
            onDismissRequest = { pendingDeletePlan = null },
            title = { Text(titleText) },
            text = { Text(bodyText) },
            confirmButton = {
                TextButton(
                    onClick = {
                        TodoHaptics.confirm(view)
                        onDeletePlan(target.id)
                        pendingDeletePlan = null
                    },
                ) {
                    Text("删除", color = colors.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletePlan = null }) {
                    Text("取消", color = colors.onSurfaceVariant)
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlanGroupCard(
    plan: Plan,
    subPlans: List<Plan>,
    expanded: Boolean,
    canMoveUp: Boolean,
    onToggleExpand: () -> Unit,
    onEditPlan: (Plan) -> Unit,
    onToggleDone: (String) -> Unit,
    onSendToToday: (Plan) -> Unit,
    onMoveUp: () -> Unit,
    onMoveSubUp: (String) -> Unit,
    onAddSubPlan: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val studio = MaterialTheme.studioColors
    val done = plan.isCompleted()
    val (boxTop, textTop) = firstLineOpticalOffsets(MaterialTheme.typography.bodyLarge.lineHeight, 40.dp, minTextTopPadding = 8.dp)
    val textBottom = maxOf(textTop, 10.dp)
    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = TodoMotion.SpringSnappy,
        label = "planSubChevron",
    )

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.surface,
        contentColor = colors.onSurface,
        border = BorderStroke(0.5.dp, colors.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onEditPlan(plan) }
                    .padding(start = 8.dp, end = 10.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.Top,
            ) {
                AnimatedTodoCheckbox(
                    checked = done,
                    checkedFillColor = studio.success,
                    checkmarkColor = contrastForegroundOn(studio.success),
                    uncheckedBorderColor = colors.outline,
                    onToggle = { onToggleDone(plan.id) },
                    modifier = Modifier.padding(top = boxTop),
                )

                Spacer(Modifier.width(4.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = textTop, bottom = textBottom),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = plan.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = if (done) colors.onSurfaceVariant.copy(alpha = 0.60f) else colors.onSurface,
                        textDecoration = if (done) TextDecoration.LineThrough else TextDecoration.None,
                    )
                    if (plan.note.isNotBlank()) {
                        Text(
                            text = plan.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    val msDone = plan.milestones.count { it.done }
                    val msTotal = plan.milestones.size
                    val subDone = subPlans.count { it.isCompleted() }
                    val hasMeta = msTotal > 0 || subPlans.isNotEmpty() || plan.rewardPoints != 0

                    if (hasMeta) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (msTotal > 0) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (msDone == msTotal) studio.success.copy(alpha = 0.14f) else studio.surfaceSubtle,
                                    contentColor = if (msDone == msTotal) studio.success else colors.onSurfaceVariant,
                                ) {
                                    Text(
                                        text = "里程碑 $msDone/$msTotal",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = if (msDone == msTotal) studio.success else colors.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            if (subPlans.isNotEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = studio.surfaceSubtle,
                                    contentColor = colors.onSurfaceVariant,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable(onClick = onToggleExpand),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(start = 7.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "子项 $subDone/${subPlans.size}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.onSurfaceVariant,
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.ExpandMore,
                                            contentDescription = if (expanded) "收起子规划" else "展开子规划",
                                            tint = colors.onSurfaceVariant,
                                            modifier = Modifier
                                                .size(14.dp)
                                                .graphicsLayer { rotationZ = chevronRot },
                                        )
                                    }
                                }
                            }
                            if (plan.rewardPoints != 0) {
                                val pos = plan.rewardPoints > 0
                                val accent = if (pos) studio.success else studio.danger
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = accent.copy(alpha = if (studio.isDark) 0.18f else 0.10f),
                                ) {
                                    Text(
                                        text = (if (pos) "+" else "") + "${plan.rewardPoints} 分",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = accent,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Compact trailing controls — never squeeze title!
                Row(
                    modifier = Modifier.padding(top = (textTop - 4.dp).coerceAtLeast(2.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (!done) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = studio.terracotta.copy(alpha = if (studio.isDark) 0.18f else 0.11f),
                            contentColor = studio.terracotta,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onSendToToday(plan) },
                        ) {
                            Text(
                                text = "今日",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = studio.terracotta,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                    if (canMoveUp) {
                        IconButton(
                            onClick = onMoveUp,
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowUpward,
                                contentDescription = "上移",
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = onAddSubPlan,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "添加子规划",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            if (subPlans.isNotEmpty()) {
                AnimatedVisibility(
                    visible = expanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(studio.surfaceSubtle.copy(alpha = 0.7f)),
                    ) {
                        HorizontalDivider(thickness = 0.5.dp, color = colors.outlineVariant)
                        subPlans.forEachIndexed { subIdx, sub ->
                            if (subIdx > 0) {
                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = colors.outlineVariant.copy(alpha = 0.75f),
                                    modifier = Modifier.padding(start = 66.dp, end = 12.dp),
                                )
                            }
                            SubPlanRow(
                                sub = sub,
                                canMoveUp = subIdx > 0,
                                onEdit = { onEditPlan(sub) },
                                onToggleDone = { onToggleDone(sub.id) },
                                onSendToToday = { onSendToToday(sub) },
                                onMoveUp = { onMoveSubUp(sub.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubPlanRow(
    sub: Plan,
    canMoveUp: Boolean,
    onEdit: () -> Unit,
    onToggleDone: () -> Unit,
    onSendToToday: () -> Unit,
    onMoveUp: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val studio = MaterialTheme.studioColors
    val done = sub.isCompleted()
    val (boxTop, textTop) = firstLineOpticalOffsets(MaterialTheme.typography.bodyMedium.lineHeight, 36.dp, minTextTopPadding = 7.dp)
    val textBottom = maxOf(textTop, 9.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
            .padding(start = 26.dp, end = 10.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.Top,
    ) {
        SubtaskCheckbox(
            checked = done,
            onToggle = onToggleDone,
            modifier = Modifier.padding(top = boxTop),
        )
        Spacer(Modifier.width(4.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = textTop, bottom = textBottom),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = sub.title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (done) colors.onSurfaceVariant.copy(alpha = 0.60f) else colors.onSurface,
                textDecoration = if (done) TextDecoration.LineThrough else TextDecoration.None,
            )
            if (sub.note.isNotBlank()) {
                Text(
                    text = sub.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (sub.rewardPoints != 0) {
                val pos = sub.rewardPoints > 0
                val accent = if (pos) studio.success else studio.danger
                Text(
                    text = (if (pos) "+" else "") + "${sub.rewardPoints} 分",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = accent,
                )
            }
        }
        Row(
            modifier = Modifier.padding(top = (textTop - 3.dp).coerceAtLeast(2.dp)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (!done) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = studio.terracotta.copy(alpha = if (studio.isDark) 0.18f else 0.11f),
                    contentColor = studio.terracotta,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(onClick = onSendToToday),
                ) {
                    Text(
                        text = "今日",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = studio.terracotta,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            if (canMoveUp) {
                IconButton(
                    onClick = onMoveUp,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = "上移",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PlanEditorSheet(
    draft: Plan,
    isCategory: Boolean,
    onDismiss: () -> Unit,
    onSave: (title: String, note: String, points: Int, milestones: List<PlanMilestone>) -> Unit,
    onRequestDelete: (() -> Unit)?,
) {
    val view = LocalView.current
    val colors = MaterialTheme.colorScheme
    val studio = MaterialTheme.studioColors
    var title by remember(draft.id, draft.parentId) { mutableStateOf(draft.title) }
    var note by remember(draft.id, draft.parentId) { mutableStateOf(draft.note) }
    var points by remember(draft.id, draft.parentId) { mutableStateOf(draft.rewardPoints.toString()) }
    var milestones by remember(draft.id, draft.parentId) { mutableStateOf(draft.milestones) }
    var newMilestoneTitle by remember(draft.id, draft.parentId) { mutableStateOf("") }
    var savedOrCancelled by remember(draft.id, draft.parentId) { mutableStateOf(false) }

    val parsedPoints = parsePointsInput(points)
    val canSave = title.isNotBlank() && parsedPoints != null

    fun addMilestoneIfAny() {
        val clean = newMilestoneTitle.trim()
        if (clean.isNotEmpty()) {
            milestones = milestones + PlanMilestone(id = "ms_${UUID.randomUUID()}", title = clean, done = false)
            newMilestoneTitle = ""
        }
    }

    EditorSheetContainer(
        topInsetPadding = 92.dp,
        initialHeightDp = 560.dp,
        surfaceModifier = Modifier.imePadding(),
        onAutoSaveAndClose = { controller ->
            if (!savedOrCancelled) {
                savedOrCancelled = true
                addMilestoneIfAny()
                val pts = parsePointsInput(points)
                if (title.isNotBlank() && pts != null) {
                    onSave(title.trim(), note.trim(), pts, milestones)
                }
            }
            controller.closeWithAnimation(onDismiss)
        },
        headerContent = { controller ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when {
                        draft.id.isEmpty() && isCategory -> "新建分类"
                        draft.id.isEmpty() -> "新建规划"
                        isCategory -> "编辑分类"
                        else -> "编辑规划"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = {
                        savedOrCancelled = true
                        controller.closeWithAnimation(onDismiss)
                    },
                ) {
                    Text("取消", color = colors.onSurfaceVariant)
                }
                if (onRequestDelete != null) {
                    TextButton(
                        onClick = {
                            savedOrCancelled = true
                            controller.closeWithAnimation(onRequestDelete)
                        },
                    ) {
                        Text("删除", color = colors.error)
                    }
                }
            }
        },
        bodyContent = { controller ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(top = 4.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(if (isCategory) "分类名称" else "规划标题") },
                    placeholder = { Text(if (isCategory) "例如：学习、工作、健康" else "写下阶段目标或关键步骤…") },
                    singleLine = true,
                    colors = warmStudioTextFieldColors(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（可选）") },
                    minLines = 2,
                    maxLines = 4,
                    colors = warmStudioTextFieldColors(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                if (!isCategory) {
                    PointsField(points, { points = it })

                    // Milestones editor card
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = studio.surfaceSubtle,
                        contentColor = colors.onSurface,
                        border = BorderStroke(0.5.dp, colors.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "里程碑",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                if (milestones.isNotEmpty()) {
                                    Text(
                                        text = "${milestones.count { it.done }}/${milestones.size}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = studio.success,
                                    )
                                }
                            }

                            milestones.forEach { ms ->
                                val (msBoxTop, msTextTop) = firstLineOpticalOffsets(MaterialTheme.typography.bodySmall.lineHeight, 36.dp, minTextTopPadding = 6.dp)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    SubtaskCheckbox(
                                        checked = ms.done,
                                        onToggle = {
                                            milestones = milestones.map {
                                                if (it.id == ms.id) it.copy(done = !it.done) else it
                                            }
                                        },
                                        modifier = Modifier.padding(top = msBoxTop),
                                    )
                                    Text(
                                        text = ms.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (ms.done) colors.onSurfaceVariant.copy(alpha = 0.6f) else colors.onSurface,
                                        textDecoration = if (ms.done) TextDecoration.LineThrough else TextDecoration.None,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(top = msTextTop, bottom = msTextTop),
                                    )
                                    IconButton(
                                        onClick = { milestones = milestones.filterNot { it.id == ms.id } },
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "删除里程碑",
                                            tint = colors.onSurfaceVariant,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = newMilestoneTitle,
                                    onValueChange = { newMilestoneTitle = it },
                                    placeholder = { Text("添加里程碑…") },
                                    singleLine = true,
                                    colors = warmStudioTextFieldColors(),
                                    shape = RoundedCornerShape(10.dp),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                    keyboardActions = KeyboardActions(onDone = { addMilestoneIfAny() }),
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    enabled = newMilestoneTitle.isNotBlank(),
                                    onClick = {
                                        TodoHaptics.tick(view)
                                        addMilestoneIfAny()
                                    },
                                ) {
                                    Text("添加")
                                }
                            }
                        }
                    }
                }

                Button(
                    enabled = canSave && !controller.isClosing,
                    onClick = {
                        addMilestoneIfAny()
                        val pts = parsePointsInput(points) ?: return@Button
                        savedOrCancelled = true
                        TodoHaptics.confirm(view)
                        onSave(title.trim(), note.trim(), pts, milestones)
                        controller.closeWithAnimation(onDismiss)
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    Text(if (draft.id.isEmpty()) "添加" else "保存", fontWeight = FontWeight.SemiBold)
                }
            }
        },
    )
}
