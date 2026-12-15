package ye.alkamel.cardsender.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alkamel.sales.ui.graphics3d.Interactive3DBentoCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import ye.alkamel.cardsender.CardStore
import ye.alkamel.cardsender.ContestGroupManager
import ye.alkamel.cardsender.ContestManager
import ye.alkamel.cardsender.ContestQuestion
import ye.alkamel.cardsender.ContestQuestionGroup
import ye.alkamel.cardsender.ContestQuestionStatus
import ye.alkamel.cardsender.ui.components.AlKamelConfirmDialog
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelSecondaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.KpiStatCard
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

private const val STANDALONE_GROUP_KEY = "__standalone_questions__"

private data class ContestStatusTab(
    val status: ContestQuestionStatus?,
    val label: String,
    val tag: String
)

private val contestStatusTabs = listOf(
    ContestStatusTab(null, "الكل", "contest_filter_all"),
    ContestStatusTab(ContestQuestionStatus.SCHEDULED, "مجدول", "contest_filter_scheduled"),
    ContestStatusTab(ContestQuestionStatus.ACTIVE, "نشط", "contest_filter_active"),
    ContestStatusTab(ContestQuestionStatus.ENDED, "منتهي", "contest_filter_ended"),
    ContestStatusTab(ContestQuestionStatus.SETTLED, "تم الفرز والصرف", "contest_filter_settled")
)

private fun matchesStatusTab(
    question: ContestQuestion,
    tabStatus: ContestQuestionStatus?,
    nowMillis: Long
): Boolean = when (tabStatus) {
    null -> true
    ContestQuestionStatus.SCHEDULED -> question.status == ContestQuestionStatus.SCHEDULED && !isQuestionEnded(question, nowMillis)
    ContestQuestionStatus.ACTIVE -> question.status == ContestQuestionStatus.ACTIVE && !isQuestionEnded(question, nowMillis)
    ContestQuestionStatus.ENDED -> isQuestionEnded(question, nowMillis)
    ContestQuestionStatus.SETTLED -> question.status == ContestQuestionStatus.SETTLED
}

@Composable
fun ContestScreen(
    onBack: () -> Unit,
    onDataChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    val ledgerVersion by ContestManager.changes.collectAsStateWithLifecycle()
    val groupsVersion by ContestGroupManager.changes.collectAsStateWithLifecycle()
    var manualRefresh by remember { mutableIntStateOf(0) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // Drill-down navigation: null = groups list only; groupId or STANDALONE_GROUP_KEY = selected group's questions
    var selectedGroupId by remember { mutableStateOf<String?>(null) }
    var selectedFilter by remember { mutableStateOf<ContestQuestionStatus?>(null) }

    var showEditorSheet by remember { mutableStateOf(false) }
    var showGroupEditorSheet by remember { mutableStateOf(false) }
    var showOutOfWindowSheet by remember { mutableStateOf(false) }
    var editingQuestion by remember { mutableStateOf<ContestQuestion?>(null) }
    var editingGroup by remember { mutableStateOf<ContestQuestionGroup?>(null) }
    var viewingParticipantsQuestionId by remember { mutableStateOf<String?>(null) }
    var pendingDeleteQuestion by remember { mutableStateOf<ContestQuestion?>(null) }
    var pendingDeleteGroup by remember { mutableStateOf<ContestQuestionGroup?>(null) }
    var pendingEarlyEndQuestion by remember { mutableStateOf<ContestQuestion?>(null) }

    val questions = remember(ledgerVersion, manualRefresh) {
        ContestManager.questions(context)
    }
    val groups = remember(groupsVersion, manualRefresh) {
        ContestGroupManager.groups(context)
    }
    val outOfWindowEntries = remember(ledgerVersion, manualRefresh) {
        ContestManager.outOfWindowEntries(context)
    }

    val groupIdsSet = remember(groups) { groups.mapTo(mutableSetOf()) { it.id } }
    val standaloneQuestions = remember(questions, groupIdsSet) {
        questions
            .filter { it.groupId.isBlank() || it.groupId !in groupIdsSet }
            .sortedByDescending { it.createdAtMillis }
    }

    val selectedGroup = remember(groups, selectedGroupId) {
        if (selectedGroupId == null || selectedGroupId == STANDALONE_GROUP_KEY) null
        else groups.firstOrNull { it.id == selectedGroupId }
    }
    val isViewingStandalone = selectedGroupId == STANDALONE_GROUP_KEY
    val isViewingGroupDetail = selectedGroup != null || isViewingStandalone

    // Return to groups list cleanly if the selected group was deleted or standalone emptied
    LaunchedEffect(selectedGroupId, selectedGroup, standaloneQuestions.size) {
        if (selectedGroupId != null && selectedGroupId != STANDALONE_GROUP_KEY && selectedGroup == null) {
            selectedGroupId = null
            selectedFilter = null
        } else if (isViewingStandalone && standaloneQuestions.isEmpty()) {
            selectedGroupId = null
            selectedFilter = null
        }
    }

    BackHandler(enabled = isViewingGroupDetail) {
        selectedGroupId = null
        selectedFilter = null
    }

    val hasActiveOrScheduledQuestions = remember(questions) {
        questions.any {
            it.status == ContestQuestionStatus.ACTIVE || it.status == ContestQuestionStatus.SCHEDULED
        }
    }

    // Live 1-second countdown ticker while any question is scheduled or active; auto-activates & auto-settles off the main thread!
    LaunchedEffect(hasActiveOrScheduledQuestions) {
        if (!hasActiveOrScheduledQuestions) return@LaunchedEffect
        while (true) {
            val current = System.currentTimeMillis()
            nowMillis = current
            val changedCount = withContext(Dispatchers.IO) {
                if (ContestManager.hasScheduledDueOrExpiredQuestions(context, current)) {
                    val res = ContestManager.evaluateAndSettleExpired(context, current)
                    res.questionsEvaluated + res.questionsActivated
                } else {
                    0
                }
            }
            if (changedCount > 0) {
                onDataChanged()
            }
            delay(1_000L)
        }
    }

    val scheduledCount = remember(questions, nowMillis) {
        questions.count { it.status == ContestQuestionStatus.SCHEDULED && !isQuestionEnded(it, nowMillis) }
    }
    val activeCount = remember(questions, nowMillis) {
        questions.count { it.status == ContestQuestionStatus.ACTIVE && !isQuestionEnded(it, nowMillis) }
    }
    val totalParticipants = remember(questions) { questions.sumOf { it.entries.size } }
    val totalAwarded = remember(questions) { questions.sumOf { it.awardedCount } }
    val totalWinners = remember(questions) { questions.sumOf { it.winnersCount } }

    val selectedGroupQuestions = remember(questions, selectedGroup, isViewingStandalone, standaloneQuestions) {
        when {
            selectedGroup != null -> questions
                .filter { it.groupId == selectedGroup.id }
                .sortedWith(compareBy<ContestQuestion> { it.startsAtMillis }.thenBy { it.createdAtMillis })
            isViewingStandalone -> standaloneQuestions
            else -> emptyList()
        }
    }
    val filteredGroupQuestions = remember(selectedGroupQuestions, selectedFilter, nowMillis) {
        selectedGroupQuestions.filter { matchesStatusTab(it, selectedFilter, nowMillis) }
    }

    val viewingQuestion = remember(questions, viewingParticipantsQuestionId) {
        viewingParticipantsQuestionId?.let { id -> questions.firstOrNull { it.id == id } }
    }
    val titleContrastColor = if (ext.isDark) AlkamelColors.DarkTextPrimary else AlkamelColors.LightTextPrimary

    val totalGroupCardsCount = groups.size + if (standaloneQuestions.isNotEmpty()) 1 else 0

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("contest_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = when {
                selectedGroup != null -> selectedGroup.name
                isViewingStandalone -> "الأسئلة الفردية المستقلة"
                else -> "المسابقة والجوائز"
            },
            subtitle = when {
                selectedGroup != null ->
                    "${ArabicTextFormat.ltr(selectedGroup.formattedDailyWindow())} • ${ArabicTextFormat.number(selectedGroupQuestions.size)} أسئلة"
                isViewingStandalone ->
                    "${ArabicTextFormat.number(selectedGroupQuestions.size)} سؤال فردي"
                activeCount > 0 && scheduledCount > 0 ->
                    "${ArabicTextFormat.number(groups.size)} مجموعة • ${ArabicTextFormat.number(activeCount)} نشط • ${ArabicTextFormat.number(scheduledCount)} مجدول"
                activeCount > 0 ->
                    "${ArabicTextFormat.number(groups.size)} مجموعة • ${ArabicTextFormat.number(activeCount)} نشط • ${ArabicTextFormat.number(totalAwarded)} جائزة"
                scheduledCount > 0 ->
                    "${ArabicTextFormat.number(groups.size)} مجموعة • ${ArabicTextFormat.number(scheduledCount)} مجدول"
                else -> "إدارة مجموعات وأسئلة المسابقة والجدولة اليومية وصرف الجوائز تلقائياً"
            },
            onBack = {
                if (isViewingGroupDetail) {
                    selectedGroupId = null
                    selectedFilter = null
                } else {
                    onBack()
                }
            }
        )

        if (!isViewingGroupDetail) {
            // =========================================================================
            // LEVEL 1: GROUPS-ONLY VIEW (no flat unpacked questions in the main list)
            // =========================================================================
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp)
                    .testTag("contest_groups_list"),
                contentPadding = PaddingValues(
                    horizontal = AlKamelSpacing.screenHorizontal,
                    vertical = AlKamelSpacing.sm
                ),
                verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
            ) {
                // 1. Rules & Automation Overview Banner
                item {
                    Interactive3DBentoCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 22.dp,
                        darkTheme = ext.isDark
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(ext.brandOrange.copy(alpha = if (ext.isDark) 0.18f else 0.12f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = AlKamelIcons.Contest,
                                        contentDescription = "المسابقة والجوائز",
                                        tint = ext.brandOrange,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "قواعد المسابقة التلقائية",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Black,
                                        color = titleContrastColor
                                    )
                                    Text(
                                        text = "استقبال الإجابات والفرز وصرف الجوائز يعمل حتى عند إغلاق الواجهة",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ext.textMuted
                                    )
                                }
                            }

                            ContestRuleLine(
                                number = "1",
                                text = "الأهلية: يُشترط أن يكون المشترك قد اشترى ${ArabicTextFormat.number(ContestManager.REQUIRED_TRANSFER_PURCHASES)} كروت على الأقل عبر التحويل."
                            )
                            ContestRuleLine(
                                number = "2",
                                text = "صيغة الإجابة: رسالة تبدأ بحرف «ج» ثم الرقم فقط (مثال: ج 1945)."
                            )
                            ContestRuleLine(
                                number = "3",
                                text = "الأولى والفرز: تُعتمد الإجابة الأولى فقط لكل رقم في السؤال الواحد، وتُسجّل أي إجابة لاحقة/مكررة أو خارج الوقت بشكل مستقل، وتُصرف الجوائز تلقائياً بعد انتهاء وقت السؤال."
                            )
                            ContestRuleLine(
                                number = "4",
                                text = "حد الجائزة اليومي: يستحق المتسابق كرت جائزة واحداً فقط في اليوم الواحد؛ إن أخطأ في سؤال يمكنه مواصلة المسابقة والفوز في سؤال لاحق من نفس اليوم."
                            )
                        }
                    }
                }

                // 2. KPI Summary Row
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
                    ) {
                        KpiStatCard(
                            title = "المجموعات",
                            value = ArabicTextFormat.number(totalGroupCardsCount),
                            subtitle = "نشط ${ArabicTextFormat.number(activeCount)} • مجدول ${ArabicTextFormat.number(scheduledCount)}",
                            icon = AlKamelIcons.Contest,
                            accentColor = ext.brandOrange,
                            modifier = Modifier.weight(1f)
                        )
                        KpiStatCard(
                            title = "المشاركون",
                            value = ArabicTextFormat.number(totalParticipants),
                            subtitle = "إجابات مسجلة",
                            icon = AlKamelIcons.Subscribers,
                            accentColor = ext.brandBlue,
                            modifier = Modifier.weight(1f)
                        )
                        KpiStatCard(
                            title = "الفائزون",
                            value = ArabicTextFormat.number(totalAwarded),
                            subtitle = "من ${ArabicTextFormat.number(totalWinners)} فائز",
                            icon = AlKamelIcons.Success,
                            accentColor = ext.success,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // 3. Primary Actions (all preserved!)
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)) {
                        AlKamelPrimaryButton(
                            text = "إنشاء مجموعة أسئلة بجدولة يومية",
                            icon = AlKamelIcons.Calendar,
                            modifier = Modifier.fillMaxWidth(),
                            tag = "contest_add_group_button",
                            onClick = {
                                editingGroup = null
                                showGroupEditorSheet = true
                            }
                        )
                        AlKamelSecondaryButton(
                            text = "إنشاء سؤال مسابقة جديد",
                            icon = AlKamelIcons.AddCard,
                            modifier = Modifier.fillMaxWidth(),
                            tag = "contest_add_question_button",
                            onClick = {
                                editingQuestion = null
                                showEditorSheet = true
                            }
                        )
                        AlKamelSecondaryButton(
                            text = "فحص الأسئلة المجدولة والمنتهية الآن",
                            icon = AlKamelIcons.Refresh,
                            enabled = questions.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                            tag = "contest_refresh_button",
                            onClick = {
                                nowMillis = System.currentTimeMillis()
                                val summary = ContestManager.evaluateAndSettleExpired(context, nowMillis)
                                manualRefresh++
                                onDataChanged()
                                val dailyCapNote = if (summary.skippedAlreadyAwardedToday > 0) {
                                    " • ${summary.skippedAlreadyAwardedToday} فائز سابق اليوم"
                                } else {
                                    ""
                                }
                                val msg = when {
                                    summary.questionsEvaluated > 0 && summary.questionsActivated > 0 ->
                                        "تفعيل ${summary.questionsActivated} مجدول • فرز ${summary.questionsEvaluated} منتهي • ${summary.prizesSubmitted} كرت$dailyCapNote"
                                    summary.questionsEvaluated > 0 ->
                                        "تم فرز ${summary.questionsEvaluated} سؤال • ${summary.winnersFound} فائز • أُرسل ${summary.prizesSubmitted} كرت$dailyCapNote"
                                    summary.questionsActivated > 0 ->
                                        "تم تفعيل ${summary.questionsActivated} سؤال مجدول تلقائياً"
                                    else -> "تم تحديث حالة المسابقات؛ لا توجد أسئلة مجدولة أو منتهية بانتظار التنفيذ"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                        )
                        if (outOfWindowEntries.isNotEmpty()) {
                            AlKamelSecondaryButton(
                                text = "سجل الإجابات خارج وقت السؤال (${ArabicTextFormat.number(outOfWindowEntries.size)})",
                                icon = AlKamelIcons.Warning,
                                modifier = Modifier.fillMaxWidth(),
                                tag = "contest_out_of_window_button",
                                onClick = { showOutOfWindowSheet = true }
                            )
                        }
                    }
                }

                // 4. Groups List Section (Groups ONLY!)
                item {
                    SectionHeader(
                        title = "مجموعات الأسئلة (${ArabicTextFormat.number(totalGroupCardsCount)})"
                    )
                }

                if (groups.isEmpty() && standaloneQuestions.isEmpty()) {
                    item {
                        AlKamelEmptyState(
                            icon = AlKamelIcons.Contest,
                            title = "لا توجد مجموعات أو أسئلة مسابقة بعد",
                            description = "أنشئ مجموعة أسئلة بجدولة يومية أو سؤالاً فردياً، واضغط على أي مجموعة لعرض أسئلتها وتواريخها وحالاتها بالتفصيل."
                        )
                    }
                } else {
                    items(groups, key = { "group_${it.id}" }) { group ->
                        val groupQuestions = remember(questions, group.id) {
                            questions.filter { it.groupId == group.id }
                        }
                        ContestGroupCard(
                            group = group,
                            groupQuestions = groupQuestions,
                            nowMillis = nowMillis,
                            onOpen = {
                                selectedGroupId = group.id
                                selectedFilter = null
                            },
                            onEdit = {
                                editingGroup = group
                                showGroupEditorSheet = true
                            },
                            onToggleEnabled = {
                                val toggled = ContestGroupManager.setGroupEnabled(
                                    context = context,
                                    groupId = group.id,
                                    enabled = !group.enabled
                                )
                                nowMillis = System.currentTimeMillis()
                                manualRefresh++
                                onDataChanged()
                                if (toggled != null) {
                                    Toast.makeText(
                                        context,
                                        if (toggled.enabled) "تم تفعيل مجموعة «${toggled.name}»" else "تم إيقاف مجموعة «${toggled.name}» مؤقتاً",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            onDelete = { pendingDeleteGroup = group }
                        )
                    }

                    if (standaloneQuestions.isNotEmpty()) {
                        item(key = "group_standalone") {
                            StandaloneQuestionsGroupCard(
                                standaloneQuestions = standaloneQuestions,
                                nowMillis = nowMillis,
                                onOpen = {
                                    selectedGroupId = STANDALONE_GROUP_KEY
                                    selectedFilter = null
                                }
                            )
                        }
                    }
                }

                item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
            }
        } else {
            // =========================================================================
            // LEVEL 2: SELECTED GROUP QUESTIONS VIEW (ONLY this group's questions!)
            // =========================================================================
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 760.dp)
                    .testTag("contest_questions_list"),
                contentPadding = PaddingValues(
                    horizontal = AlKamelSpacing.screenHorizontal,
                    vertical = AlKamelSpacing.sm
                ),
                verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
            ) {
                // Back to groups + group quick action
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AlKamelSecondaryButton(
                            text = "العودة للمجموعات",
                            icon = AlKamelIcons.Back,
                            modifier = Modifier.weight(1f),
                            tag = "contest_back_to_groups_button",
                            onClick = {
                                selectedGroupId = null
                                selectedFilter = null
                            }
                        )
                        if (selectedGroup != null) {
                            AlKamelPrimaryButton(
                                text = "تعديل المجموعة",
                                icon = AlKamelIcons.Edit,
                                modifier = Modifier.weight(1f),
                                tag = "contest_selected_group_edit_button",
                                onClick = {
                                    editingGroup = selectedGroup
                                    showGroupEditorSheet = true
                                }
                            )
                        } else {
                            AlKamelPrimaryButton(
                                text = "إضافة سؤال فردي",
                                icon = AlKamelIcons.AddCard,
                                modifier = Modifier.weight(1f),
                                tag = "contest_standalone_add_question_button",
                                onClick = {
                                    editingQuestion = null
                                    showEditorSheet = true
                                }
                            )
                        }
                    }
                }

                // Scoped Status Summary Strip for this group
                item {
                    val activeHere = selectedGroupQuestions.count { it.status == ContestQuestionStatus.ACTIVE && !isQuestionEnded(it, nowMillis) }
                    val scheduledHere = selectedGroupQuestions.count { it.status == ContestQuestionStatus.SCHEDULED && !isQuestionEnded(it, nowMillis) }
                    val endedHere = selectedGroupQuestions.count { isQuestionEnded(it, nowMillis) }
                    val awardedHere = selectedGroupQuestions.sumOf { it.awardedCount }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ContestMiniCounter("نشط", activeHere, ext.brandOrange, Modifier.weight(1f))
                        ContestMiniCounter("مجدول", scheduledHere, ext.brandBlue, Modifier.weight(1f))
                        ContestMiniCounter("منتهي", endedHere, ext.brandRed, Modifier.weight(1f))
                        ContestMiniCounter("تم الصرف", awardedHere, ext.success, Modifier.weight(1f))
                    }
                }

                // Status Filter Chips (scoped strictly to the selected group's questions)
                item {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(contestStatusTabs, key = { it.tag }) { tab ->
                            val isSelected = selectedFilter == tab.status
                            val count = selectedGroupQuestions.count { matchesStatusTab(it, tab.status, nowMillis) }
                            val accent = when (tab.status) {
                                ContestQuestionStatus.SCHEDULED -> ext.brandBlue
                                ContestQuestionStatus.ACTIVE -> ext.brandOrange
                                ContestQuestionStatus.ENDED -> ext.brandRed
                                ContestQuestionStatus.SETTLED -> ext.success
                                null -> ext.brandBlue
                            }
                            val shape = RoundedCornerShape(14.dp)
                            Surface(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(tab.tag)
                                    .clip(shape)
                                    .clickable { selectedFilter = tab.status },
                                shape = shape,
                                color = if (isSelected) accent else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (isSelected) Color.White.copy(alpha = 0.25f) else if (ext.isDark) ext.cardBorder else ext.cardBorderStrong
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "(${ArabicTextFormat.number(count)})",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Black,
                                        color = if (isSelected) Color.White.copy(alpha = 0.9f) else accent
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    SectionHeader(
                        title = "أسئلة المجموعة (${ArabicTextFormat.number(filteredGroupQuestions.size)})"
                    )
                }

                if (filteredGroupQuestions.isEmpty()) {
                    item {
                        AlKamelEmptyState(
                            icon = AlKamelIcons.Contest,
                            title = if (selectedGroupQuestions.isEmpty()) "لا توجد أسئلة مفعّلة في هذه المجموعة حالياً" else "لا توجد أسئلة ضمن هذا التبويب",
                            description = if (selectedGroup != null && !selectedGroup.enabled) {
                                "المجموعة متوقفة مؤقتاً؛ قم بتفعيلها أو تعديلها لجدولة أسئلتها."
                            } else {
                                "جرّب اختيار تبويب آخر أو إضافة أسئلة جديدة داخل المجموعة."
                            }
                        )
                    }
                } else {
                    items(filteredGroupQuestions, key = { it.id }) { question ->
                        val availableStock = remember(question.prizeCategory, question.sim, ledgerVersion, manualRefresh) {
                            CardStore.count(context, question.prizeCategory, question.sim)
                        }
                        ContestQuestionCard(
                            question = question,
                            nowMillis = nowMillis,
                            availableStock = availableStock,
                            onViewParticipants = { viewingParticipantsQuestionId = question.id },
                            onEdit = {
                                editingQuestion = question
                                showEditorSheet = true
                            },
                            onEndEarly = { pendingEarlyEndQuestion = question },
                            onRetryPrizes = {
                                val summary = ContestManager.retryPendingWinnerPrizes(context, question.id)
                                manualRefresh++
                                onDataChanged()
                                val msg = if (summary.prizesSubmitted > 0) {
                                    "تم إرسال ${summary.prizesSubmitted} جائزة متبقية للفائزين" +
                                        if (summary.skippedAlreadyAwardedToday > 0) " • ${summary.skippedAlreadyAwardedToday} فائز سابق اليوم" else ""
                                } else if (summary.skippedAlreadyAwardedToday > 0) {
                                    "تم تحديث الحالة: ${summary.skippedAlreadyAwardedToday} فائز سبق صرف جائزة له اليوم فلا يُصرف له كرت إضافي"
                                } else if (summary.outOfStockWinners > 0) {
                                    "لا يزال مخزون فئة ${question.prizeCategory} ريال غير كافٍ لصرف الجوائز المتبقية"
                                } else {
                                    "لا توجد جوائز معلّقة قابلة لإعادة المحاولة حالياً"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            },
                            onDelete = { pendingDeleteQuestion = question }
                        )
                    }
                }

                item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
            }
        }
    }

    if (showEditorSheet) {
        ContestQuestionEditorSheet(
            existing = editingQuestion,
            onDismiss = {
                showEditorSheet = false
                editingQuestion = null
            },
            onSaved = {
                showEditorSheet = false
                editingQuestion = null
                nowMillis = System.currentTimeMillis()
                manualRefresh++
                onDataChanged()
            }
        )
    }

    viewingQuestion?.let { q ->
        ContestParticipantsSheet(
            question = q,
            onDismiss = { viewingParticipantsQuestionId = null }
        )
    }

    if (showOutOfWindowSheet) {
        ContestOutOfWindowSheet(
            entries = outOfWindowEntries,
            onClear = {
                ContestManager.clearOutOfWindowEntries(context)
                manualRefresh++
                showOutOfWindowSheet = false
                Toast.makeText(context, "تم مسح سجل الإجابات خارج وقت السؤال", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showOutOfWindowSheet = false }
        )
    }

    pendingEarlyEndQuestion?.let { q ->
        AlKamelConfirmDialog(
            title = "إنهاء السؤال والفرز الآن",
            message = "هل تريد إنهاء مدة السؤال «${q.questionText.take(60)}» الآن وفرز جميع الإجابات المعتمدة (${q.acceptedCount}) وصرف كروت الجوائز للفائزين فوراً؟",
            confirmLabel = "إنهاء وفرز الآن",
            isDestructive = false,
            onConfirm = {
                val summary = ContestManager.endQuestionEarlyAndSettle(context, q.id)
                pendingEarlyEndQuestion = null
                nowMillis = System.currentTimeMillis()
                manualRefresh++
                onDataChanged()
                val dailyCapNote = if (summary.skippedAlreadyAwardedToday > 0) {
                    " • ${summary.skippedAlreadyAwardedToday} فائز سابق اليوم"
                } else {
                    ""
                }
                Toast.makeText(
                    context,
                    "تم الفرز: ${summary.winnersFound} فائز • أُرسل ${summary.prizesSubmitted} كرت جائزة$dailyCapNote",
                    Toast.LENGTH_LONG
                ).show()
            },
            onDismiss = { pendingEarlyEndQuestion = null }
        )
    }

    if (showGroupEditorSheet) {
        ContestGroupEditorSheet(
            existing = editingGroup,
            onDismiss = {
                showGroupEditorSheet = false
                editingGroup = null
            },
            onSaved = {
                showGroupEditorSheet = false
                editingGroup = null
                nowMillis = System.currentTimeMillis()
                manualRefresh++
                onDataChanged()
            }
        )
    }

    pendingDeleteGroup?.let { g ->
        AlKamelConfirmDialog(
            title = "حذف مجموعة الأسئلة",
            message = "سيتم حذف مجموعة «${g.name}» وإزالة أسئلتها المجدولة التي لم تبدأ بعد فقط، مع الإبقاء على سجل الأسئلة المنتهية والمجموعات الأخرى دون تأثر. هل تريد المتابعة؟",
            confirmLabel = "حذف المجموعة",
            isDestructive = true,
            onConfirm = {
                ContestGroupManager.deleteGroup(context, g.id)
                if (selectedGroupId == g.id) {
                    selectedGroupId = null
                    selectedFilter = null
                }
                pendingDeleteGroup = null
                nowMillis = System.currentTimeMillis()
                manualRefresh++
                onDataChanged()
                Toast.makeText(context, "تم حذف مجموعة «${g.name}»", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { pendingDeleteGroup = null }
        )
    }

    pendingDeleteQuestion?.let { q ->
        AlKamelConfirmDialog(
            title = "حذف سؤال المسابقة",
            message = "سيتم حذف السؤال «${q.questionText.take(60)}» مع قائمة مشاركيه (${q.entries.size}). هل تريد المتابعة؟",
            confirmLabel = "حذف السؤال",
            isDestructive = true,
            onConfirm = {
                ContestManager.deleteQuestion(context, q.id)
                if (viewingParticipantsQuestionId == q.id) viewingParticipantsQuestionId = null
                pendingDeleteQuestion = null
                manualRefresh++
                onDataChanged()
                Toast.makeText(context, "تم حذف السؤال", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { pendingDeleteQuestion = null }
        )
    }
}

internal fun formatRemainingCountdown(remainingMs: Long): String {
    if (remainingMs <= 0L) return "جاري الفرز..."
    val totalSec = remainingMs / 1000L
    val hours = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hours > 0L) {
        String.format(java.util.Locale.US, "%02d:%02d:%02d", hours, mins, secs)
    } else {
        String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
    }
}

internal fun formatDurationMinutesAr(totalMinutes: Int): String {
    val h = totalMinutes / 60
    val m = totalMinutes % 60
    return when {
        h > 0 && m > 0 -> "${ArabicTextFormat.number(h)} ساعة و ${ArabicTextFormat.number(m)} دقيقة"
        h > 0 -> "${ArabicTextFormat.number(h)} ساعة"
        else -> "${ArabicTextFormat.number(m)} دقيقة"
    }
}
