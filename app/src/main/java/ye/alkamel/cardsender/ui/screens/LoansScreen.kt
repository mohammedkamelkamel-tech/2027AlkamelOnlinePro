package ye.alkamel.cardsender.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import ye.alkamel.cardsender.AutoWalletDb
import ye.alkamel.cardsender.LoanManager
import ye.alkamel.cardsender.LoanRecord
import ye.alkamel.cardsender.SalafniMessageTemplateKey
import ye.alkamel.cardsender.SalafniMessageTemplates
import ye.alkamel.cardsender.SubscriberCreditManager
import ye.alkamel.cardsender.SubscriberCreditRecord
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelConfirmDialog
import ye.alkamel.cardsender.ui.components.AlKamelDangerButton
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelFilterChip
import ye.alkamel.cardsender.ui.components.AlKamelListItem
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelSearchBar
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LoansScreen(
    onBack: () -> Unit,
    onDataChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    var refreshKey by remember { mutableIntStateOf(0) }
    val loanVersion by LoanManager.changes.collectAsStateWithLifecycle()
    val creditVersion by SubscriberCreditManager.changes.collectAsStateWithLifecycle()
    val templatesVersion by SalafniMessageTemplates.changes.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        refreshKey++
    }

    var tab by rememberSaveable { mutableStateOf("ACTIVE") } // ACTIVE | CREDITS | HISTORY | ELIGIBLE | TEMPLATES
    var query by rememberSaveable { mutableStateOf("") }
    var pendingPayLoan by remember { mutableStateOf<LoanRecord?>(null) }
    var pendingClearCredit by remember { mutableStateOf<SubscriberCreditRecord?>(null) }
    var pendingDispenseCredit by remember { mutableStateOf<SubscriberCreditRecord?>(null) }
    var showClearClosedConfirm by remember { mutableStateOf(false) }
    var showResetAllTemplatesConfirm by remember { mutableStateOf(false) }

    val savedSalafniTemplates = remember(refreshKey, templatesVersion) {
        SalafniMessageTemplates.loadAll(context)
    }
    val salafniTemplatesEnabled = remember(refreshKey, templatesVersion) {
        SalafniMessageTemplates.loadAllEnabled(context)
    }
    val templateDrafts = remember {
        mutableStateMapOf<SalafniMessageTemplateKey, String>().apply {
            putAll(SalafniMessageTemplates.loadAll(context))
        }
    }
    var lastSyncedSavedTemplates by remember { mutableStateOf(savedSalafniTemplates) }
    LaunchedEffect(templatesVersion) {
        val latest = SalafniMessageTemplates.loadAll(context)
        SalafniMessageTemplateKey.entries.forEach { key ->
            val prevSaved = lastSyncedSavedTemplates[key] ?: key.defaultTemplate
            val currentDraft = templateDrafts[key] ?: prevSaved
            val newSaved = latest[key] ?: key.defaultTemplate
            if (currentDraft == prevSaved) {
                templateDrafts[key] = newSaved
            }
        }
        lastSyncedSavedTemplates = latest
    }
    val tabsListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val serviceEnabled = remember(refreshKey, loanVersion) { LoanManager.isServiceEnabled(context) }
    val allRecords = remember(refreshKey, loanVersion) { LoanManager.records(context) }
    val activeLoans = remember(allRecords) { allRecords.filter { it.status in listOf("ACTIVE", "SETTLING", "PENDING") } }
    val closedLoans = remember(allRecords) { allRecords.filter { it.status !in listOf("ACTIVE", "SETTLING", "PENDING") } }
    val creditRecords = remember(refreshKey, creditVersion, loanVersion) { SubscriberCreditManager.allPositive(context) }
    val customers = remember(refreshKey, loanVersion, creditVersion) { LoanManager.customerCounts(context) }
    val subscriberNames = remember(refreshKey, loanVersion, creditVersion) {
        runCatching { AutoWalletDb(context).use { it.getSubscriberNamesByPhone() } }.getOrDefault(emptyMap())
    }
    val eligibleCount = remember(customers, allRecords) {
        customers.count { LoanManager.eligibility(context, it.first).eligible }
    }

    val q = query.trim()
    val filteredActive = remember(activeLoans, subscriberNames, q) {
        if (q.isEmpty()) activeLoans else activeLoans.filter {
            val subName = subscriberNames[LoanManager.normalizePhone(it.phone)].orEmpty()
            it.phone.contains(q) ||
                subName.contains(q, ignoreCase = true) ||
                it.card.contains(q) ||
                it.amount.toString().contains(q) ||
                (if (it.isManual) "سلفة يدوية" else "سلفة تلقائية").contains(q)
        }
    }
    val filteredCredits = remember(creditRecords, subscriberNames, q) {
        if (q.isEmpty()) creditRecords else creditRecords.filter {
            val subName = subscriberNames[SubscriberCreditManager.normalizePhone(it.phone)].orEmpty()
            it.phone.contains(q) ||
                subName.contains(q, ignoreCase = true) ||
                it.balance.toString().contains(q) ||
                it.lastNote.contains(q)
        }
    }
    val filteredClosed = remember(closedLoans, subscriberNames, q) {
        if (q.isEmpty()) closedLoans else closedLoans.filter {
            val subName = subscriberNames[LoanManager.normalizePhone(it.phone)].orEmpty()
            it.phone.contains(q) ||
                subName.contains(q, ignoreCase = true) ||
                it.card.contains(q) ||
                it.amount.toString().contains(q) ||
                (if (it.isManual) "سلفة يدوية" else "سلفة تلقائية").contains(q)
        }
    }
    val filteredCustomers = remember(customers, subscriberNames, q) {
        if (q.isEmpty()) customers else customers.filter {
            val subName = subscriberNames[LoanManager.normalizePhone(it.first)].orEmpty()
            it.first.contains(q) || subName.contains(q, ignoreCase = true)
        }
    }
    val filteredTemplates = remember(q, savedSalafniTemplates) {
        if (q.isEmpty()) {
            SalafniMessageTemplateKey.entries
        } else {
            SalafniMessageTemplateKey.entries.filter { key ->
                val currentText = savedSalafniTemplates[key].orEmpty()
                key.title.contains(q, ignoreCase = true) ||
                    key.description.contains(q, ignoreCase = true) ||
                    currentText.contains(q, ignoreCase = true) ||
                    key.defaultTemplate.contains(q, ignoreCase = true)
            }
        }
    }
    val customizedTemplatesCount = remember(savedSalafniTemplates) {
        SalafniMessageTemplateKey.entries.count { key ->
            val saved = savedSalafniTemplates[key]?.replace("\r\n", "\n")?.trim().orEmpty()
            saved.isNotEmpty() && saved != key.defaultTemplate.trim()
        }
    }
    val hasUnsavedTemplateChanges = SalafniMessageTemplateKey.entries.any { key ->
        val draft = (templateDrafts[key] ?: savedSalafniTemplates[key] ?: key.defaultTemplate).replace("\r\n", "\n").trim()
        val saved = (savedSalafniTemplates[key] ?: key.defaultTemplate).replace("\r\n", "\n").trim()
        draft != saved
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "سلفني والمتسلفون",
            subtitle = "طلب المشترك ${ArabicTextFormat.riyal(LoanManager.LOAN_AMOUNT)} (${ArabicTextFormat.number(LoanManager.REQUIRED_PURCHASES)} مشتريات) • السلفة اليدوية بأي فئة",
            onBack = onBack
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("loans_main_list"),
            contentPadding = PaddingValues(
                horizontal = AlKamelSpacing.screenHorizontal,
                vertical = AlKamelSpacing.sm
            ),
            verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
        ) {
            item {
                AlKamelCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("صرف سلف جديدة («سلفني»)", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (serviceEnabled) "مفعّل للعملاء المؤهلين (10 كروت فأكثر)."
                                else "متوقف للسلف الجديدة فقط — التحصيل التلقائي للسلف القائمة مستمر.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = serviceEnabled,
                            onCheckedChange = { checked ->
                                LoanManager.setServiceEnabled(context, checked)
                                refreshKey++
                                onDataChanged()
                                Toast.makeText(
                                    context,
                                    if (checked) "تم تفعيل صرف سلف جديدة" else "تم إيقاف صرف السلف الجديدة مع استمرار التحصيل",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            modifier = Modifier.testTag("loans_toggle_switch")
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ye.alkamel.cardsender.ui.theme.AlkamelDimens.GridSpacing)
                ) {
                    ye.alkamel.cardsender.ui.components.BentoQuickShortcutTile(
                        title = "السلف القائمة",
                        value = ArabicTextFormat.number(activeLoans.size),
                        subtitle = ArabicTextFormat.riyal(activeLoans.sumOf { it.effectiveRemaining }),
                        icon = AlKamelIcons.Collection,
                        accentColor = ext.brandOrange,
                        modifier = Modifier.weight(1f)
                    )
                    ye.alkamel.cardsender.ui.components.BentoQuickShortcutTile(
                        title = "المؤهلون للسلفة",
                        value = ArabicTextFormat.number(eligibleCount),
                        subtitle = "من أصل ${ArabicTextFormat.number(customers.size)} عميل",
                        icon = AlKamelIcons.License,
                        accentColor = ext.brandBlue,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                AlKamelSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = if (tab == "TEMPLATES") "ابحث في صيغ رسائل سلفني…" else "ابحث برقم العميل أو رقم الكرت…",
                    tag = "loans_search_bar"
                )
            }

            item {
                val tabItems = listOf(
                    "ACTIVE" to "القائمة (${ArabicTextFormat.number(activeLoans.size)})",
                    "CREDITS" to "الأرصدة الدائنة (${ArabicTextFormat.number(creditRecords.size)})",
                    "HISTORY" to "المسددة (${ArabicTextFormat.number(closedLoans.size)})",
                    "ELIGIBLE" to "عداد المشتريات (${ArabicTextFormat.number(customers.size)})",
                    "TEMPLATES" to "جميع صيغ الرسائل الخاصة بسلفني (${ArabicTextFormat.number(SalafniMessageTemplateKey.entries.size)})"
                )
                LazyRow(
                    state = tabsListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp)
                        .testTag("loans_tabs_row"),
                    horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs),
                    contentPadding = PaddingValues(horizontal = 2.dp)
                ) {
                    itemsIndexed(tabItems, key = { _, pair -> pair.first }) { index, (tabKey, label) ->
                        AlKamelFilterChip(
                            label = label,
                            selected = tab == tabKey,
                            icon = if (tabKey == "TEMPLATES") AlKamelIcons.SmsTemplate else null,
                            tag = "loans_tab_$tabKey",
                            onClick = {
                                tab = tabKey
                                refreshKey++
                                coroutineScope.launch {
                                    tabsListState.animateScrollToItem(index)
                                }
                            }
                        )
                    }
                }
            }

            when (tab) {
                "ACTIVE" -> {
                    item { SectionHeader(title = "السلف القائمة حالياً") }
                    if (filteredActive.isEmpty()) {
                        item {
                            AlKamelEmptyState(
                                icon = AlKamelIcons.Loans,
                                title = "لا توجد سلف قائمة",
                                description = "عند إرسال عميل مؤهل لكلمة «سلفني» عبر SMS ستظهر سلفته هنا."
                            )
                        }
                    } else {
                        items(filteredActive, key = { it.id }) { loan ->
                            AlKamelCard(modifier = Modifier.testTag("loan_active_item_${loan.id}")) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = if (loan.hasPartialPayments) {
                                                "${ArabicTextFormat.ltr(loan.phone)} • متبقي ${ArabicTextFormat.riyal(loan.effectiveRemaining)}"
                                            } else {
                                                "${ArabicTextFormat.ltr(loan.phone)} • ${ArabicTextFormat.riyal(loan.effectiveRemaining)}"
                                            },
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            AlKamelBadge(
                                                label = if (loan.isManual) "سلفة يدوية" else "سلفة تلقائية",
                                                tone = if (loan.isManual) BadgeTone.GOLD else BadgeTone.INFO,
                                                modifier = Modifier.testTag("loan_source_badge_${loan.id}")
                                            )
                                            AlKamelBadge(
                                                label = "فئة ${ArabicTextFormat.riyal(loan.amount)}",
                                                tone = if (loan.isManual) BadgeTone.DANGER else BadgeTone.NEUTRAL,
                                                showDot = false,
                                                modifier = Modifier.testTag("loan_amount_badge_${loan.id}")
                                            )
                                            if (loan.hasPartialPayments) {
                                                AlKamelBadge(
                                                    label = "متبقي ${ArabicTextFormat.riyal(loan.effectiveRemaining)}",
                                                    tone = BadgeTone.WARNING,
                                                    showDot = false,
                                                    modifier = Modifier.testTag("loan_remaining_badge_${loan.id}")
                                                )
                                            }
                                        }
                                        if (loan.hasPartialPayments) {
                                            Text(
                                                text = "تم خصم ${ArabicTextFormat.riyal(loan.paidAmount)} من أصل ${ArabicTextFormat.riyal(loan.amount)} • المتبقي ${ArabicTextFormat.riyal(loan.effectiveRemaining)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = ext.brandOrange
                                            )
                                        }
                                        Text(
                                            text = "كرت: ${ArabicTextFormat.ltr(loan.card.ifBlank { "—" })} • ${ArabicTextFormat.simLabel(loan.sim)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = ArabicTextFormat.ltr(loan.time),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ext.textMuted
                                        )
                                    }
                                    AlKamelBadge(
                                        label = when {
                                            loan.status == "SETTLING" || loan.hasPartialPayments -> "قيد التحصيل"
                                            loan.status == "PENDING" -> "قيد الإرسال"
                                            else -> "نشطة"
                                        },
                                        tone = BadgeTone.WARNING
                                    )
                                }
                                if (loan.status in listOf("ACTIVE", "SETTLING")) {
                                    Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                                    AlKamelPrimaryButton(
                                        text = "تأكيد السداد اليدوي",
                                        icon = AlKamelIcons.Success,
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = { pendingPayLoan = loan }
                                    )
                                }
                            }
                        }
                    }
                }

                "CREDITS" -> {
                    item {
                        SectionHeader(
                            title = "الأرصدة الدائنة المحفوظة (${ArabicTextFormat.riyal(creditRecords.sumOf { it.balance })})"
                        )
                    }
                    if (filteredCredits.isEmpty()) {
                        item {
                            AlKamelEmptyState(
                                icon = AlKamelIcons.Sales,
                                title = "لا توجد أرصدة دائنة محفوظة",
                                description = "عند وصول مبلغ جزئي لا يطابق فئة كرت متاحة في المخزون أو وجود فائض بعد سداد سلفة المشترك، يُحفظ تلقائياً هنا ويُجمع مع تحويلاته اللاحقة لصرف الكرت عند اكتمال فئة متاحة."
                            )
                        }
                    } else {
                        items(filteredCredits, key = { it.phone }) { credit ->
                            val subscriberName = subscriberNames[SubscriberCreditManager.normalizePhone(credit.phone)]
                            AlKamelCard(modifier = Modifier.testTag("credit_balance_item_${credit.phone}")) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = if (!subscriberName.isNullOrBlank()) {
                                                "$subscriberName • ${ArabicTextFormat.ltr(credit.phone)}"
                                            } else {
                                                ArabicTextFormat.ltr(credit.phone)
                                            },
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            AlKamelBadge(
                                                label = "رصيد دائن ${ArabicTextFormat.riyal(credit.balance)}",
                                                tone = BadgeTone.SUCCESS,
                                                modifier = Modifier.testTag("credit_balance_badge_${credit.phone}")
                                            )
                                            AlKamelBadge(
                                                label = ArabicTextFormat.simLabel(credit.sim),
                                                tone = BadgeTone.INFO,
                                                showDot = false
                                            )
                                        }
                                        if (credit.lastNote.isNotBlank()) {
                                            Text(
                                                text = credit.lastNote,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = "يُضاف تلقائياً لأي تحويل لاحق حتى تكتمل فئة كرت مطابقة تماماً • ${ArabicTextFormat.ltr(credit.updatedTime)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ext.textMuted
                                        )
                                    }
                                    AlKamelBadge(
                                        label = "فائض محفوظ",
                                        tone = BadgeTone.GOLD,
                                        showDot = false
                                    )
                                }
                                val eligibleCategories = SubscriberCreditManager.availableCategoriesWithinBalance(
                                    context = context,
                                    balance = credit.balance,
                                    sim = credit.sim
                                )
                                if (eligibleCategories.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                                    AlKamelPrimaryButton(
                                        text = "صرف كرت من الرصيد",
                                        icon = AlKamelIcons.Sales,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("credit_dispense_btn_${credit.phone}"),
                                        onClick = { pendingDispenseCredit = credit }
                                    )
                                }
                                Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                                AlKamelDangerButton(
                                    text = "تصفية الرصيد يدوياً",
                                    icon = AlKamelIcons.Success,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("credit_clear_btn_${credit.phone}"),
                                    onClick = { pendingClearCredit = credit }
                                )
                            }
                        }
                    }
                }

                "HISTORY" -> {
                    item {
                        SectionHeader(
                            title = "سجل السلف المغلقة",
                            actionLabel = if (closedLoans.isNotEmpty()) "تنظيف السجل" else null,
                            onAction = { showClearClosedConfirm = true }
                        )
                    }
                    if (filteredClosed.isEmpty()) {
                        item {
                            AlKamelEmptyState(
                                icon = AlKamelIcons.Success,
                                title = "لا يوجد سجل سلف مغلقة",
                                description = "تنتقل السلف هنا تلقائياً بعد خصمها من حوالة العميل أو سدادها يدوياً."
                            )
                        }
                    } else {
                        items(filteredClosed, key = { it.id }) { loan ->
                            AlKamelCard(modifier = Modifier.testTag("loan_history_item_${loan.id}")) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "${ArabicTextFormat.ltr(loan.phone)} • ${ArabicTextFormat.riyal(loan.amount)}",
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            AlKamelBadge(
                                                label = if (loan.isManual) "سلفة يدوية" else "سلفة تلقائية",
                                                tone = if (loan.isManual) BadgeTone.GOLD else BadgeTone.INFO,
                                                modifier = Modifier.testTag("loan_source_badge_${loan.id}")
                                            )
                                            AlKamelBadge(
                                                label = "فئة ${ArabicTextFormat.riyal(loan.amount)}",
                                                tone = if (loan.isManual) BadgeTone.DANGER else BadgeTone.NEUTRAL,
                                                showDot = false,
                                                modifier = Modifier.testTag("loan_amount_badge_${loan.id}")
                                            )
                                        }
                                        if (loan.lastPaymentNote.isNotBlank()) {
                                            Text(
                                                text = loan.lastPaymentNote,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = ext.success
                                            )
                                        }
                                        Text(
                                            text = "كرت: ${ArabicTextFormat.ltr(loan.card.ifBlank { "—" })} • ${ArabicTextFormat.simLabel(loan.sim)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = ArabicTextFormat.ltr(loan.time),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ext.textMuted
                                        )
                                    }
                                    AlKamelBadge(
                                        label = when (loan.status) {
                                            "PAID" -> "مسددة"
                                            "FAILED" -> "فشلت"
                                            else -> loan.status
                                        },
                                        tone = when (loan.status) {
                                            "PAID" -> BadgeTone.SUCCESS
                                            "FAILED" -> BadgeTone.DANGER
                                            else -> BadgeTone.NEUTRAL
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                "TEMPLATES" -> {
                    salafniMessageTemplatesItems(
                        templates = filteredTemplates,
                        drafts = templateDrafts,
                        savedTemplates = savedSalafniTemplates,
                        enabledStates = salafniTemplatesEnabled,
                        hasUnsavedChanges = hasUnsavedTemplateChanges,
                        customizedCount = customizedTemplatesCount,
                        onDraftChange = { key, value ->
                            templateDrafts[key] = value
                        },
                        onToggleEnabled = { key, enabled ->
                            if (SalafniMessageTemplates.setEnabled(context, key, enabled)) {
                                refreshKey++
                                onDataChanged()
                                Toast.makeText(
                                    context,
                                    if (enabled) "تم تفعيل «${key.title}»" else "تم تعطيل «${key.title}» — لن تُرسل تلقائياً",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        onSaveSingle = { key ->
                            val text = templateDrafts[key].orEmpty()
                            if (SalafniMessageTemplates.save(context, key, text)) {
                                templateDrafts[key] = SalafniMessageTemplates.load(context, key)
                                refreshKey++
                                onDataChanged()
                                Toast.makeText(context, "تم حفظ «${key.title}» بنجاح", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onResetSingle = { key ->
                            if (SalafniMessageTemplates.reset(context, key)) {
                                templateDrafts[key] = key.defaultTemplate
                                refreshKey++
                                onDataChanged()
                                Toast.makeText(context, "تمت استعادة الصيغة الافتراضية لـ «${key.title}»", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onSaveAll = {
                            val blankKey = SalafniMessageTemplateKey.entries.firstOrNull { key ->
                                (templateDrafts[key] ?: savedSalafniTemplates[key] ?: key.defaultTemplate).isBlank()
                            }
                            if (blankKey != null) {
                                Toast.makeText(
                                    context,
                                    "لا يمكن ترك «${blankKey.title}» فارغة — استخدم استعادة الافتراضي",
                                    Toast.LENGTH_LONG
                                ).show()
                            } else {
                                val toSave = SalafniMessageTemplateKey.entries.associateWith { key ->
                                    templateDrafts[key] ?: savedSalafniTemplates[key] ?: key.defaultTemplate
                                }
                                if (SalafniMessageTemplates.saveAll(context, toSave)) {
                                    refreshKey++
                                    onDataChanged()
                                    Toast.makeText(context, "تم حفظ جميع صيغ رسائل سلفني بنجاح", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        onRequestResetAll = { showResetAllTemplatesConfirm = true }
                    )
                }

                else -> {
                    item { SectionHeader(title = "مشتريات العملاء والأهلية") }
                    if (filteredCustomers.isEmpty()) {
                        item {
                            AlKamelEmptyState(
                                icon = AlKamelIcons.Sales,
                                title = "لا توجد مشتريات مسجلة بعد",
                                description = "يُحسب عدد الكروت المشتراة لكل عميل تلقائياً لتحديد أهليته لخدمة سلفني."
                            )
                        }
                    } else {
                        items(filteredCustomers.take(150), key = { it.first }) { (phone, count) ->
                            val status = LoanManager.eligibility(context, phone)
                            AlKamelListItem(
                                title = ArabicTextFormat.ltr(phone),
                                subtitle = buildString {
                                    append("المشتريات المؤكدة: ${ArabicTextFormat.number(count)} كرت")
                                    if (!status.eligible && status.reason.isNotBlank()) {
                                        append(" • ${status.reason}")
                                    }
                                },
                                leadingIcon = AlKamelIcons.License,
                                accentColor = if (status.eligible) ext.success else ext.info,
                                trailingBadgeLabel = if (status.eligible) "مؤهل" else "${count}/${LoanManager.REQUIRED_PURCHASES}",
                                trailingBadgeTone = if (status.eligible) BadgeTone.SUCCESS else BadgeTone.NEUTRAL
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
    }

    pendingPayLoan?.let { loan ->
        AlKamelConfirmDialog(
            title = "تأكيد سداد السلفة يدوياً",
            message = "هل استلمت المبلغ المتبقي من السلفة ${if (loan.isManual) "اليدوية" else "التلقائية"} (${ArabicTextFormat.riyal(loan.effectiveRemaining)} من أصل ${ArabicTextFormat.riyal(loan.amount)}) من الرقم ${ArabicTextFormat.ltr(loan.phone)} وتريد إغلاقها؟",
            confirmLabel = "تأكيد السداد",
            onConfirm = {
                val ok = LoanManager.markPaid(context, loan.phone)
                pendingPayLoan = null
                refreshKey++
                onDataChanged()
                Toast.makeText(context, if (ok) "تم تسجيل سداد السلفة بنجاح" else "تعذر تحديث حالة السلفة", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { pendingPayLoan = null }
        )
    }

    pendingDispenseCredit?.let { credit ->
        val categories = SubscriberCreditManager.availableCategoriesWithinBalance(
            context = context,
            balance = credit.balance,
            sim = credit.sim
        )
        AlertDialog(
            onDismissRequest = { pendingDispenseCredit = null },
            title = { Text("صرف كرت من الرصيد الدائن", style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "الرقم: ${ArabicTextFormat.ltr(credit.phone)} • الرصيد الحالي: ${ArabicTextFormat.riyal(credit.balance)} (${ArabicTextFormat.simLabel(credit.sim)})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (categories.isEmpty()) {
                        Text(
                            text = "لا توجد فئات كروت متوفرة في المخزون ضمن الرصيد الحالي.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        categories.forEach { cat ->
                            val remaining = (credit.balance - cat).coerceAtLeast(0)
                            val label = if (remaining > 0) {
                                "صرف فئة ${ArabicTextFormat.riyal(cat)} • المتبقي: ${ArabicTextFormat.riyal(remaining)}"
                            } else {
                                "صرف فئة ${ArabicTextFormat.riyal(cat)} • تصفير الرصيد"
                            }
                            AlKamelPrimaryButton(
                                text = label,
                                icon = AlKamelIcons.Sales,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("credit_dispense_cat_${credit.phone}_$cat"),
                                onClick = {
                                    val outcome = ye.alkamel.cardsender.ui.components.QuickCardDispatcher.enqueueCardFromSavedCredit(
                                        context = context,
                                        rawPhone = credit.phone,
                                        cardAmount = cat,
                                        sim = credit.sim
                                    )
                                    pendingDispenseCredit = null
                                    refreshKey++
                                    onDataChanged()
                                    Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
                                }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pendingDispenseCredit = null }) {
                    Text("إغلاق")
                }
            }
        )
    }

    pendingClearCredit?.let { credit ->
        AlKamelConfirmDialog(
            title = "تصفية الرصيد الدائن يدوياً",
            message = "هل تريد تصفير الرصيد الدائن المحفوظ (${ArabicTextFormat.riyal(credit.balance)}) للرقم ${ArabicTextFormat.ltr(credit.phone)}؟",
            confirmLabel = "تصفية الرصيد",
            isDestructive = true,
            onConfirm = {
                val ok = SubscriberCreditManager.clearBalance(context, credit.phone)
                pendingClearCredit = null
                refreshKey++
                onDataChanged()
                Toast.makeText(
                    context,
                    if (ok) "تم تصفية الرصيد الدائن بنجاح" else "تعذر تحديث الرصيد الدائن",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDismiss = { pendingClearCredit = null }
        )
    }

    if (showClearClosedConfirm) {
        AlKamelConfirmDialog(
            title = "حذف سجل السلف المغلقة",
            message = "سيتم حذف سجل السلف المسددة والملغاة فقط، ولن تتأثر أي سلفة قائمة حالياً.",
            confirmLabel = "تنظيف السجل",
            isDestructive = true,
            onConfirm = {
                val phones = closedLoans.map { it.phone }.toSet()
                val removed = LoanManager.deleteClosedHistoryPhones(context, phones)
                showClearClosedConfirm = false
                refreshKey++
                Toast.makeText(context, "تم تنظيف $removed سجل مغلق", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showClearClosedConfirm = false }
        )
    }

    if (showResetAllTemplatesConfirm) {
        AlKamelConfirmDialog(
            title = "استعادة جميع صيغ سلفني للافتراضي",
            message = "هل تريد إعادة جميع صيغ رسائل خدمة «سلفني» إلى نصوصها الافتراضية وتفعيلها جميعاً؟",
            confirmLabel = "استعادة الكل",
            isDestructive = true,
            onConfirm = {
                SalafniMessageTemplates.resetAll(context)
                SalafniMessageTemplateKey.entries.forEach { key ->
                    templateDrafts[key] = key.defaultTemplate
                }
                showResetAllTemplatesConfirm = false
                refreshKey++
                onDataChanged()
                Toast.makeText(context, "تمت استعادة جميع صيغ رسائل سلفني للافتراضي", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showResetAllTemplatesConfirm = false }
        )
    }
}
