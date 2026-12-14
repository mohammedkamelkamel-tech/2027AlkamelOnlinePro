package ye.alkamel.cardsender.ui.screens

import android.widget.Toast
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alkamel.sales.ui.graphics3d.Interactive3DBentoCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import ye.alkamel.cardsender.CardStore
import ye.alkamel.cardsender.ContestEntryStatus
import ye.alkamel.cardsender.ContestGroupManager
import ye.alkamel.cardsender.ContestManager
import ye.alkamel.cardsender.ContestQuestion
import ye.alkamel.cardsender.ContestQuestionGroup
import ye.alkamel.cardsender.ContestQuestionStatus
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelConfirmDialog
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelIconActionButton
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelSecondaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.KpiStatCard
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelRadius
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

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

    val scheduledCount = remember(questions) { questions.count { it.status == ContestQuestionStatus.SCHEDULED } }
    val activeCount = remember(questions) { questions.count { it.status == ContestQuestionStatus.ACTIVE } }
    val totalParticipants = remember(questions) { questions.sumOf { it.entries.size } }
    val totalAwarded = remember(questions) { questions.sumOf { it.awardedCount } }
    val totalWinners = remember(questions) { questions.sumOf { it.winnersCount } }

    val filteredQuestions = remember(questions, selectedFilter) {
        if (selectedFilter == null) questions else questions.filter { it.status == selectedFilter }
    }
    val viewingQuestion = remember(questions, viewingParticipantsQuestionId) {
        viewingParticipantsQuestionId?.let { id -> questions.firstOrNull { it.id == id } }
    }
    val titleContrastColor = if (ext.isDark) AlkamelColors.DarkTextPrimary else AlkamelColors.LightTextPrimary

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("contest_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "المسابقة والجوائز",
            subtitle = when {
                activeCount > 0 && scheduledCount > 0 ->
                    "${ArabicTextFormat.number(activeCount)} نشط • ${ArabicTextFormat.number(scheduledCount)} مجدول • ${ArabicTextFormat.number(totalAwarded)} جائزة"
                activeCount > 0 ->
                    "${ArabicTextFormat.number(activeCount)} سؤال نشط • ${ArabicTextFormat.number(totalAwarded)} جائزة مصروفة"
                scheduledCount > 0 ->
                    "${ArabicTextFormat.number(scheduledCount)} سؤال مجدول • ${ArabicTextFormat.number(totalAwarded)} جائزة مصروفة"
                else -> "إدارة أسئلة المسابقة والجدولة والفرز وصرف الجوائز تلقائياً"
            },
            onBack = onBack
        )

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
                        title = "النشطة والمجدولة",
                        value = ArabicTextFormat.number(activeCount + scheduledCount),
                        subtitle = if (scheduledCount > 0) "نشط ${ArabicTextFormat.number(activeCount)} • مجدول ${ArabicTextFormat.number(scheduledCount)}" else "الإجمالي: ${ArabicTextFormat.number(questions.size)}",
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

            // 3. Primary Actions
            item {
                Column(verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)) {
                    AlKamelPrimaryButton(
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

            // 3.5 Question Groups (Independent Daily Schedules)
            if (groups.isNotEmpty()) {
                item {
                    SectionHeader(
                        title = "مجموعات الأسئلة اليومية (${ArabicTextFormat.number(groups.size)})"
                    )
                }
                items(groups, key = { "group_${it.id}" }) { group ->
                    val groupQuestions = remember(questions, group.id) {
                        questions.filter { it.groupId == group.id }
                    }
                    ContestGroupCard(
                        group = group,
                        groupQuestions = groupQuestions,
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
            }

            // 4. Filter Chips
            item {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(contestStatusTabs, key = { it.tag }) { tab ->
                        val isSelected = selectedFilter == tab.status
                        val count = if (tab.status == null) questions.size else questions.count { it.status == tab.status }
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
                    title = "أسئلة المسابقة (${ArabicTextFormat.number(filteredQuestions.size)})"
                )
            }

            if (filteredQuestions.isEmpty()) {
                item {
                    AlKamelEmptyState(
                        icon = AlKamelIcons.Contest,
                        title = if (questions.isEmpty()) "لا توجد أسئلة مسابقة بعد" else "لا توجد أسئلة ضمن هذا التبويب",
                        description = "أنشئ سؤالاً جديداً وحدد الإجابة الرقمية وفئة كرت الجائزة ومدة السؤال، وسيتولى التطبيق استقبال الإجابات والفرز وصرف الجوائز تلقائياً."
                    )
                }
            } else {
                items(filteredQuestions, key = { it.id }) { question ->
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

@Composable
private fun ContestRuleLine(number: String, text: String) {
    val ext = AlKamelTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(ext.brandBlue.copy(alpha = if (ext.isDark) 0.18f else 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Black,
                color = ext.brandBlue
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (ext.isDark) AlkamelColors.DarkTextSecondary else AlkamelColors.LightTextSecondary,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ContestQuestionCard(
    question: ContestQuestion,
    nowMillis: Long,
    availableStock: Int,
    onViewParticipants: () -> Unit,
    onEdit: () -> Unit,
    onEndEarly: () -> Unit,
    onRetryPrizes: () -> Unit,
    onDelete: () -> Unit
) {
    val ext = AlKamelTheme.colors
    val titleColor = if (ext.isDark) AlkamelColors.DarkTextPrimary else AlkamelColors.LightTextPrimary
    val accent = when (question.status) {
        ContestQuestionStatus.SCHEDULED -> ext.brandBlue
        ContestQuestionStatus.ACTIVE -> ext.brandOrange
        ContestQuestionStatus.ENDED -> ext.brandRed
        ContestQuestionStatus.SETTLED -> ext.success
    }
    val statusTone = when (question.status) {
        ContestQuestionStatus.SCHEDULED -> BadgeTone.INFO
        ContestQuestionStatus.ACTIVE -> BadgeTone.GOLD
        ContestQuestionStatus.ENDED -> BadgeTone.WARNING
        ContestQuestionStatus.SETTLED -> BadgeTone.SUCCESS
    }
    val retryableCount = question.entries.count {
        it.status == ContestEntryStatus.WINNER_NO_STOCK ||
            (it.status == ContestEntryStatus.WINNER_SEND_FAILED && it.prizeCard.isBlank())
    }
    val startsIn = question.startsInMillis(nowMillis)
    val remaining = question.remainingMillis(nowMillis)

    AlKamelCard(
        accentColor = accent,
        tag = "contest_question_card_${question.id}"
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row: status + countdown + edit/delete
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    AlKamelBadge(
                        label = question.status.labelAr,
                        tone = statusTone,
                        showDot = true
                    )
                    if (question.status == ContestQuestionStatus.SCHEDULED) {
                        AlKamelBadge(
                            label = "يبدأ: ${formatRemainingCountdown(startsIn)}",
                            tone = BadgeTone.INFO,
                            showDot = false
                        )
                    } else if (question.status == ContestQuestionStatus.ACTIVE) {
                        AlKamelBadge(
                            label = formatRemainingCountdown(remaining),
                            tone = BadgeTone.INFO,
                            showDot = false
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (question.status == ContestQuestionStatus.ACTIVE || question.status == ContestQuestionStatus.SCHEDULED) {
                        AlKamelIconActionButton(
                            icon = AlKamelIcons.Edit,
                            contentDescription = "تعديل السؤال",
                            tint = ext.brandBlue,
                            containerColor = ext.infoContainer,
                            tag = "contest_edit_${question.id}",
                            onClick = onEdit
                        )
                    }
                    AlKamelIconActionButton(
                        icon = AlKamelIcons.Delete,
                        contentDescription = "حذف السؤال",
                        tint = ext.brandRed,
                        containerColor = ext.dangerContainer,
                        tag = "contest_delete_${question.id}",
                        onClick = onDelete
                    )
                }
            }

            // Optional Group Membership Badge
            if (question.groupName.isNotBlank()) {
                AlKamelBadge(
                    label = "مجموعة: ${question.groupName}",
                    tone = BadgeTone.INFO,
                    showDot = false
                )
            }

            // Question text
            Text(
                text = question.questionText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                color = titleColor
            )

            // Answer + Prize + SIM Stock details row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ContestInfoChip(
                    label = "الإجابة الصحيحة",
                    value = "ج ${ArabicTextFormat.ltr(question.correctAnswer)}",
                    accent = ext.brandBlue,
                    modifier = Modifier.weight(1f)
                )
                ContestInfoChip(
                    label = "الجائزة",
                    value = "${ArabicTextFormat.riyal(question.prizeCategory)} • متاح ${ArabicTextFormat.number(availableStock)}",
                    accent = if (availableStock > 0) ext.brandOrange else ext.brandRed,
                    modifier = Modifier.weight(1.35f)
                )
            }

            // Timing line (+ duplicate ignored / daily cap indicators if any)
            val dupSuffix = if (question.duplicateIgnoredCount > 0) {
                " • مكررة غير معتمدة: ${ArabicTextFormat.number(question.duplicateIgnoredCount)}"
            } else {
                ""
            }
            val dailyCapSuffix = if (question.alreadyAwardedTodayCount > 0) {
                " • فائز سابق اليوم: ${ArabicTextFormat.number(question.alreadyAwardedTodayCount)}"
            } else {
                ""
            }
            Text(
                text = when (question.status) {
                    ContestQuestionStatus.SCHEDULED ->
                        "يبدأ: ${ArabicTextFormat.ltr(question.formattedStartsTime())} • ينتهي: ${ArabicTextFormat.ltr(question.formattedEndsTime())} (${formatDurationMinutesAr(question.durationMinutes)})"
                    ContestQuestionStatus.ACTIVE ->
                        (if (question.isScheduledMode) {
                            "بدأ: ${ArabicTextFormat.ltr(question.formattedStartsTime())} • ينتهي: ${ArabicTextFormat.ltr(question.formattedEndsTime())}"
                        } else {
                            "المدة: ${formatDurationMinutesAr(question.durationMinutes)} • ينتهي: ${ArabicTextFormat.ltr(question.formattedEndsTime())}"
                        }) + dupSuffix
                    ContestQuestionStatus.ENDED,
                    ContestQuestionStatus.SETTLED ->
                        "انتهى: ${ArabicTextFormat.ltr(question.formattedEndsTime())}" +
                            (if (question.formattedSettledTime().isNotBlank()) " • تم الفرز: ${ArabicTextFormat.ltr(question.formattedSettledTime())}" else "") +
                            dupSuffix + dailyCapSuffix
                },
                style = MaterialTheme.typography.labelSmall,
                color = ext.textMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            // Participant & Winner counters row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ContestMiniCounter("مؤهلون", question.acceptedCount, ext.brandBlue, Modifier.weight(1f))
                ContestMiniCounter("غير مؤهل", question.rejectedIneligibleCount, ext.textMuted, Modifier.weight(1f))
                ContestMiniCounter("الفائزون", question.winnersCount, ext.brandOrange, Modifier.weight(1f))
                ContestMiniCounter("تم الصرف", question.awardedCount, ext.success, Modifier.weight(1f))
            }

            // Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AlKamelSecondaryButton(
                    text = "المشاركون والفائزون (${ArabicTextFormat.number(question.entries.size)})",
                    icon = AlKamelIcons.Subscribers,
                    modifier = Modifier.weight(1f),
                    tag = "contest_participants_${question.id}",
                    onClick = onViewParticipants
                )
                if (question.status == ContestQuestionStatus.ACTIVE) {
                    AlKamelPrimaryButton(
                        text = "فرز الآن",
                        icon = AlKamelIcons.Success,
                        modifier = Modifier.weight(0.75f),
                        tag = "contest_end_early_${question.id}",
                        onClick = onEndEarly
                    )
                }
            }

            if (retryableCount > 0) {
                AlKamelPrimaryButton(
                    text = "إعادة صرف الجوائز المتبقية (${ArabicTextFormat.number(retryableCount)})",
                    icon = AlKamelIcons.Refresh,
                    modifier = Modifier.fillMaxWidth(),
                    tag = "contest_retry_prizes_${question.id}",
                    onClick = onRetryPrizes
                )
            }
        }
    }
}

@Composable
private fun ContestInfoChip(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val ext = AlKamelTheme.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(AlKamelRadius.md),
        color = accent.copy(alpha = if (ext.isDark) 0.14f else 0.09f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.30f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = ext.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Black,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ContestMiniCounter(
    label: String,
    value: Int,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val ext = AlKamelTheme.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = if (ext.isDark) 0.55f else 0.70f),
        border = BorderStroke(1.dp, ext.cardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = ArabicTextFormat.number(value),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Black,
                color = accent
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = ext.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ContestGroupCard(
    group: ContestQuestionGroup,
    groupQuestions: List<ContestQuestion>,
    onEdit: () -> Unit,
    onToggleEnabled: () -> Unit,
    onDelete: () -> Unit
) {
    val ext = AlKamelTheme.colors
    val titleColor = if (ext.isDark) AlkamelColors.DarkTextPrimary else AlkamelColors.LightTextPrimary
    val accent = if (group.enabled) ext.brandBlue else ext.textMuted
    val activeInGroup = groupQuestions.count { it.status == ContestQuestionStatus.ACTIVE }
    val scheduledInGroup = groupQuestions.count { it.status == ContestQuestionStatus.SCHEDULED }
    val awardedInGroup = groupQuestions.sumOf { it.awardedCount }

    AlKamelCard(
        accentColor = accent,
        tag = "contest_group_card_${group.id}"
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    AlKamelBadge(
                        label = if (group.enabled) "نشطة يومياً" else "متوقفة مؤقتاً",
                        tone = if (group.enabled) BadgeTone.SUCCESS else BadgeTone.WARNING,
                        showDot = true
                    )
                    AlKamelBadge(
                        label = "${ArabicTextFormat.number(group.items.size)} أسئلة",
                        tone = BadgeTone.INFO,
                        showDot = false
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    AlKamelIconActionButton(
                        icon = AlKamelIcons.Edit,
                        contentDescription = "تعديل المجموعة",
                        tint = ext.brandBlue,
                        containerColor = ext.infoContainer,
                        tag = "contest_group_edit_${group.id}",
                        onClick = onEdit
                    )
                    AlKamelIconActionButton(
                        icon = AlKamelIcons.Maintenance,
                        contentDescription = if (group.enabled) "إيقاف المجموعة مؤقتاً" else "تفعيل المجموعة",
                        tint = if (group.enabled) ext.brandOrange else ext.success,
                        containerColor = if (group.enabled) ext.brandOrange.copy(alpha = 0.14f) else ext.success.copy(alpha = 0.14f),
                        tag = "contest_group_toggle_${group.id}",
                        onClick = onToggleEnabled
                    )
                    AlKamelIconActionButton(
                        icon = AlKamelIcons.Delete,
                        contentDescription = "حذف المجموعة",
                        tint = ext.brandRed,
                        containerColor = ext.dangerContainer,
                        tag = "contest_group_delete_${group.id}",
                        onClick = onDelete
                    )
                }
            }

            Text(
                text = group.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                color = titleColor
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ContestInfoChip(
                    label = "التوقيت اليومي",
                    value = ArabicTextFormat.ltr(group.formattedDailyWindow()),
                    accent = ext.brandBlue,
                    modifier = Modifier.weight(1.15f)
                )
                ContestInfoChip(
                    label = "تاريخ البدء",
                    value = ArabicTextFormat.ltr(group.startDateKey),
                    accent = ext.brandOrange,
                    modifier = Modifier.weight(0.85f)
                )
            }

            Text(
                text = "نشط الآن: ${ArabicTextFormat.number(activeInGroup)} • مجدول: ${ArabicTextFormat.number(scheduledInGroup)} • جوائز مصروفة: ${ArabicTextFormat.number(awardedInGroup)}",
                style = MaterialTheme.typography.labelSmall,
                color = ext.textMuted
            )

            if (group.items.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    group.items.take(2).forEachIndexed { idx, item ->
                        val dateKey = ContestGroupManager.itemDateKey(group.startDateKey, idx)
                        Text(
                            text = "• ${ArabicTextFormat.ltr(dateKey)}: ${item.questionText} (ج ${ArabicTextFormat.ltr(item.correctAnswer)} • ${ArabicTextFormat.riyal(item.prizeCategory)})",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (ext.isDark) AlkamelColors.DarkTextSecondary else AlkamelColors.LightTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (group.items.size > 2) {
                        Text(
                            text = "+ ${ArabicTextFormat.number(group.items.size - 2)} أسئلة أخرى داخل المجموعة",
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.brandBlue,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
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
