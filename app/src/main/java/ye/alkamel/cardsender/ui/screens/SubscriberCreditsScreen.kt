package ye.alkamel.cardsender.ui.screens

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ye.alkamel.cardsender.AutoWalletDb
import ye.alkamel.cardsender.SimRouting
import ye.alkamel.cardsender.SubscriberCreditManager
import ye.alkamel.cardsender.SubscriberCreditRecord
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelFilterChip
import ye.alkamel.cardsender.ui.components.AlKamelHeroCard
import ye.alkamel.cardsender.ui.components.AlKamelSearchBar
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelDimens
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

private enum class CreditSortMode(val label: String, val tag: String) {
    LATEST("الأحدث", "credits_sort_latest"),
    HIGHEST_BALANCE("الأعلى رصيداً", "credits_sort_highest"),
    LOWEST_BALANCE("الأقل رصيداً", "credits_sort_lowest")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubscriberCreditsScreen(
    onBack: () -> Unit,
    onDataChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    var refreshKey by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(CreditSortMode.LATEST) }
    var showSettledHistory by remember { mutableStateOf(false) }
    var selectedPhone by remember { mutableStateOf<String?>(null) }

    val creditVersion by SubscriberCreditManager.changes.collectAsStateWithLifecycle()

    val subscriberNames = remember(refreshKey, creditVersion) {
        runCatching { AutoWalletDb(context).use { it.getSubscriberNamesByPhone() } }.getOrDefault(emptyMap())
    }

    val allRecords = remember(refreshKey, creditVersion) {
        SubscriberCreditManager.allRecords(context)
    }
    val positiveRecords = remember(allRecords) {
        allRecords.filter { it.balance > 0 }
    }
    val totalPositiveBalance = remember(positiveRecords) {
        positiveRecords.sumOf { it.balance }
    }
    val readyCount = remember(positiveRecords, refreshKey, creditVersion) {
        positiveRecords.count { rec ->
            SubscriberCreditManager.availableCategoriesWithinBalance(
                context = context,
                balance = rec.balance,
                sim = SimRouting.SIM1
            ).isNotEmpty()
        }
    }

    // Detail drill-down screen when a subscriber is selected
    selectedPhone?.let { activePhone ->
        SubscriberCreditDetailView(
            phone = activePhone,
            subscriberName = subscriberNames[SubscriberCreditManager.normalizePhone(activePhone)],
            onBack = {
                selectedPhone = null
                refreshKey++
            },
            onDataChanged = {
                refreshKey++
                onDataChanged()
            }
        )
        return
    }

    val q = searchQuery.trim()
    val filteredSortedRecords = remember(allRecords, q, sortMode, showSettledHistory, subscriberNames) {
        val base = if (showSettledHistory) allRecords else allRecords.filter { it.balance > 0 }
        val searched = if (q.isEmpty()) {
            base
        } else {
            val digitsQ = q.filter { it.isDigit() }
            base.filter { rec ->
                val name = subscriberNames[SubscriberCreditManager.normalizePhone(rec.phone)].orEmpty()
                rec.phone.contains(q, ignoreCase = true) ||
                    (digitsQ.isNotEmpty() && rec.phone.contains(digitsQ)) ||
                    name.contains(q, ignoreCase = true) ||
                    rec.lastNote.contains(q, ignoreCase = true)
            }
        }
        when (sortMode) {
            CreditSortMode.LATEST -> searched.sortedByDescending { it.updatedTime }
            CreditSortMode.HIGHEST_BALANCE -> searched.sortedWith(
                compareByDescending<SubscriberCreditRecord> { it.balance }
                    .thenByDescending { it.updatedTime }
            )
            CreditSortMode.LOWEST_BALANCE -> searched.sortedWith(
                compareBy<SubscriberCreditRecord> { it.balance }
                    .thenByDescending { it.updatedTime }
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("subscriber_credits_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "رصيد المشتركين",
            subtitle = "الأرصدة الدائنة المستحقة واستيفاؤها تلقائياً عبر الشريحة 1",
            onBack = onBack
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(
                horizontal = AlkamelDimens.ScreenPadding,
                vertical = AlKamelSpacing.sm
            ),
            verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
        ) {
            // Hero Summary KPI Card
            item {
                AlKamelHeroCard(enableTilt = true) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "إجمالي رصيد المشتركين الدائن",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White.copy(alpha = 0.86f)
                            )
                            Text(
                                text = ArabicTextFormat.riyal(totalPositiveBalance),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Black,
                                color = Color.White,
                                modifier = Modifier.testTag("subscriber_credits_total_balance")
                            )
                        }
                        AlKamelBadge(
                            label = "الشريحة 1 (SIM 1)",
                            tone = BadgeTone.SIM1,
                            showDot = true
                        )
                    }
                    Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                    ) {
                        CreditHeroStatPill(
                            label = "مشتركون برصيد",
                            value = ArabicTextFormat.number(positiveRecords.size),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("subscriber_credits_count_pill")
                        )
                        CreditHeroStatPill(
                            label = "جاهزون للصرف",
                            value = ArabicTextFormat.number(readyCount),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("subscriber_credits_ready_pill")
                        )
                    }
                    Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                    Text(
                        text = "يُحتسب الرصيد للحالات المستحقة فقط ويُستوفى تلقائياً عند وصول تحويل لاحق يطابق أو يغطي فئة كرت متوفرة (ولا يُحتسب عند تجاهل الطابور أو البيع الناجح).",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.82f)
                    )
                }
            }

            // Quick Search by Phone / Name
            item {
                AlKamelSearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    placeholder = "ابحث برقم المشترك أو الاسم…",
                    tag = "subscriber_credits_search"
                )
            }

            // Sort & Scope Filter Chips
            item {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                ) {
                    CreditSortMode.entries.forEach { mode ->
                        AlKamelFilterChip(
                            label = mode.label,
                            selected = sortMode == mode,
                            tag = mode.tag,
                            onClick = { sortMode = mode }
                        )
                    }
                    AlKamelFilterChip(
                        label = if (showSettledHistory) "عرض: الكل مع المسوّى" else "الرصيد الموجب فقط",
                        selected = showSettledHistory,
                        tag = "credits_toggle_settled",
                        onClick = { showSettledHistory = !showSettledHistory }
                    )
                }
            }

            item {
                SectionHeader(
                    title = if (showSettledHistory) {
                        "جميع سجلات أرصدة المشتركين (${ArabicTextFormat.number(filteredSortedRecords.size)})"
                    } else {
                        "المشتركون ذوو الرصيد الدائن (${ArabicTextFormat.number(filteredSortedRecords.size)})"
                    }
                )
            }

            if (filteredSortedRecords.isEmpty()) {
                item {
                    AlKamelEmptyState(
                        icon = AlKamelIcons.Loans,
                        title = if (q.isNotBlank()) "لا توجد نتائج مطابقة للبحث" else "لا توجد أرصدة دائنة محفوظة حالياً",
                        description = if (q.isNotBlank()) {
                            "تحقق من رقم الجوال أو امسح نص البحث لعرض جميع المشتركين."
                        } else {
                            "عند وجود مبلغ مستحق غير مستوفى بكرت (مثل مبلغ أقل من أقل فئة متوفرة أو متبقٍ مستحق)، سيظهر المشترك هنا تلقائياً لمتابعة رصيده واستيفائه عبر الشريحة 1."
                        }
                    )
                }
            } else {
                items(filteredSortedRecords, key = { it.phone }) { record ->
                    val normalizedPhone = SubscriberCreditManager.normalizePhone(record.phone)
                    val displayName = subscriberNames[normalizedPhone]
                    val eligibleCats = remember(record.phone, record.balance, refreshKey, creditVersion) {
                        SubscriberCreditManager.availableCategoriesWithinBalance(
                            context = context,
                            balance = record.balance,
                            sim = SimRouting.SIM1
                        )
                    }
                    val bestReady = eligibleCats.maxOrNull()
                    val rightAccent = when {
                        record.balance <= 0 -> ext.textMuted
                        bestReady != null -> ext.success
                        else -> ext.brandOrange
                    }

                    AlKamelCard(
                        onClick = { selectedPhone = record.phone },
                        tag = "subscriber_credit_card_${record.phone}",
                        accentRightBarColor = rightAccent
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (!displayName.isNullOrBlank()) {
                                        "$displayName • ${ArabicTextFormat.ltr(record.phone)}"
                                    } else {
                                        ArabicTextFormat.ltr(record.phone)
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    AlKamelBadge(
                                        label = if (record.balance > 0) {
                                            "رصيد دائن ${ArabicTextFormat.riyal(record.balance)}"
                                        } else {
                                            "تمت التسوية (0 ريال)"
                                        },
                                        tone = if (record.balance > 0) BadgeTone.SUCCESS else BadgeTone.NEUTRAL,
                                        modifier = Modifier.testTag("subscriber_credit_amount_${record.phone}")
                                    )
                                    if (bestReady != null) {
                                        AlKamelBadge(
                                            label = "جاهز لصرف ${ArabicTextFormat.riyal(bestReady)}",
                                            tone = BadgeTone.GOLD,
                                            showDot = false
                                        )
                                    } else if (record.balance > 0) {
                                        AlKamelBadge(
                                            label = "بانتظار استيفاء فئة",
                                            tone = BadgeTone.INFO,
                                            showDot = false
                                        )
                                    }
                                }
                                if (record.lastNote.isNotBlank()) {
                                    Text(
                                        text = record.lastNote,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (record.updatedTime.isNotBlank()) {
                                    Text(
                                        text = "آخر تحديث: ${ArabicTextFormat.ltr(record.updatedTime)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ext.textMuted
                                    )
                                }
                            }
                            Icon(
                                imageVector = AlKamelIcons.Chevron,
                                contentDescription = "عرض تفاصيل رصيد المشترك",
                                tint = ext.textMuted,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
    }
}

@Composable
private fun CreditHeroStatPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = Color.White.copy(alpha = 0.14f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.82f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White
            )
        }
    }
}
