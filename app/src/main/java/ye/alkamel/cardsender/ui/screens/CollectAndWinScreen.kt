package ye.alkamel.cardsender.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.alkamel.sales.ui.graphics3d.Interactive3DBentoCard
import ye.alkamel.cardsender.CardStore
import ye.alkamel.cardsender.RewardGiftSender
import ye.alkamel.cardsender.RewardManager
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelBottomSheet
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelConfirmDialog
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelIconActionButton
import ye.alkamel.cardsender.ui.components.AlKamelListItem
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelSecondaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTextField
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

@Composable
fun CollectAndWinScreen(
    onBack: () -> Unit,
    onDataChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    var refreshKey by remember { mutableIntStateOf(0) }
    var showAddRuleSheet by remember { mutableStateOf(false) }
    var pendingDeleteRule by remember { mutableStateOf<RewardManager.Rule?>(null) }
    var showClearHistoryConfirm by remember { mutableStateOf(false) }

    var selectedRuleType by remember { mutableStateOf(RewardManager.RuleType.CUSTOM_CATEGORY) }
    var purchaseAmountText by remember { mutableStateOf("") }
    var requiredCountText by remember { mutableStateOf("") }
    var giftAmountText by remember { mutableStateOf("") }

    val enabled = remember(refreshKey) { RewardManager.isEnabled(context) }
    val rules = remember(refreshKey) { RewardManager.rules(context) }
    val activeRulesCount = remember(rules) { rules.count { it.enabled } }
    val history = remember(refreshKey) { RewardManager.history(context) }
    val pendingGifts = remember(refreshKey) { RewardManager.pending(context) }
    val categoriesHint = remember {
        CardStore.categories(context, 1).joinToString("، ") { "$it" }
    }

    val titleContrastColor = if (ext.isDark) AlkamelColors.DarkTextPrimary else AlkamelColors.LightTextPrimary

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "برنامج اجمع واربح",
            subtitle = "مكافآت تلقائية للعملاء المتكررين",
            onBack = onBack
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(
                horizontal = AlKamelSpacing.screenHorizontal,
                vertical = AlKamelSpacing.sm
            ),
            verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
        ) {
            // 1. Master Program Toggle Card with Bright Crisp Title & Live Status Pill
            item {
                Interactive3DBentoCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    darkTheme = ext.isDark
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "تفعيل برنامج المكافآت",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Black,
                                    color = titleContrastColor,
                                    modifier = Modifier.testTag("rewards_master_title")
                                )
                                // Live status indicator badge («مفعّل الآن» vs «ملغى / متوقف»)
                                val statusColor = if (enabled) ext.brandOrange else ext.brandRed
                                Surface(
                                    shape = RoundedCornerShape(AlKamelRadius.pill),
                                    color = statusColor.copy(alpha = if (ext.isDark) 0.18f else 0.12f),
                                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f)),
                                    modifier = Modifier.testTag("rewards_status_badge")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(CircleShape)
                                                .background(statusColor)
                                        )
                                        Text(
                                            text = if (enabled) "مفعّل الآن" else "ملغى / متوقف",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = statusColor
                                        )
                                    }
                                }
                            }
                            Switch(
                                checked = enabled,
                                onCheckedChange = { checked ->
                                    RewardManager.setEnabled(context, checked)
                                    refreshKey++
                                    onDataChanged()
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = ext.brandOrange,
                                    uncheckedThumbColor = Color.White,
                                    uncheckedTrackColor = ext.brandRed.copy(alpha = 0.35f),
                                    uncheckedBorderColor = ext.brandRed.copy(alpha = 0.65f)
                                ),
                                modifier = Modifier.testTag("rewards_toggle_switch")
                            )
                        }
                        Text(
                            text = if (enabled) {
                                "يتم إرسال كرت الهدية تلقائياً وفق كل قاعدة مفعّلة عند بلوغ عدد المشتريات المطلوب."
                            } else {
                                "البرنامج متوقف حالياً ولن تُرسل هدايا تلقائية حتى إعادة التفعيل."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (ext.isDark) AlkamelColors.DarkTextSecondary else AlkamelColors.LightTextSecondary
                        )
                    }
                }
            }

            // 2. KPI Summary Cards
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)
                ) {
                    KpiStatCard(
                        title = "القواعد النشطة",
                        value = ArabicTextFormat.number(activeRulesCount),
                        subtitle = "الإجمالي: ${ArabicTextFormat.number(rules.size)} • قيد الإرسال: ${ArabicTextFormat.number(pendingGifts.size)}",
                        icon = AlKamelIcons.Rewards,
                        accentColor = ext.brandOrange,
                        modifier = Modifier.weight(1f)
                    )
                    KpiStatCard(
                        title = "الهدايا المرسلة",
                        value = ArabicTextFormat.number(history.size),
                        subtitle = "مكافآت مكتملة",
                        icon = AlKamelIcons.Success,
                        accentColor = ext.brandBlue,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 3. Primary Actions
            item {
                Column(verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)) {
                    AlKamelPrimaryButton(
                        text = "إضافة قاعدة مكافأة جديدة",
                        icon = AlKamelIcons.AddCard,
                        modifier = Modifier.fillMaxWidth(),
                        tag = "rewards_add_rule_btn",
                        onClick = { showAddRuleSheet = true }
                    )
                    AlKamelSecondaryButton(
                        text = "فحص وإرسال الهدايا المستحقة الآن",
                        icon = AlKamelIcons.Refresh,
                        enabled = enabled && activeRulesCount > 0,
                        modifier = Modifier.fillMaxWidth(),
                        tag = "rewards_process_eligible_btn",
                        onClick = {
                            val gifts = RewardManager.processEligible(context)
                            var sent = 0
                            gifts.forEach { gift ->
                                if (RewardGiftSender.send(context, gift)) sent++
                            }
                            refreshKey++
                            onDataChanged()
                            val msg = if (gifts.isEmpty()) {
                                "لا توجد هدايا مستحقة جاهزة للإرسال حالياً"
                            } else {
                                "تم إرسال $sent من أصل ${gifts.size} هدية مستحقة"
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }
                    )
                }
            }

            item {
                SectionHeader(
                    title = "قواعد المكافآت (${ArabicTextFormat.number(activeRulesCount)}/${ArabicTextFormat.number(rules.size)})"
                )
            }

            if (rules.isEmpty()) {
                item {
                    AlKamelEmptyState(
                        icon = AlKamelIcons.Rewards,
                        title = "لا توجد قواعد مكافآت بعد",
                        description = "يمكنك إضافة قاعدة بفئة مخصصة أو قاعدة من نفس الفئة، وتفعيل كل قاعدة أو إيقافها بشكل مستقل."
                    )
                }
            } else {
                items(rules, key = { it.id }) { rule ->
                    val isSameCategory = rule.ruleType == RewardManager.RuleType.SAME_CATEGORY
                    val ruleAccent = when {
                        !rule.enabled -> ext.brandRed
                        isSameCategory -> ext.brandOrange
                        else -> ext.brandBlue
                    }
                    AlKamelCard(
                        accentColor = ruleAccent,
                        tag = "reward_rule_card_${rule.id}"
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AlKamelBadge(
                                        label = rule.ruleType.labelAr,
                                        tone = if (isSameCategory) BadgeTone.GOLD else BadgeTone.INFO,
                                        showDot = false
                                    )
                                    AlKamelBadge(
                                        label = if (rule.enabled) "مفعّلة" else "متوقفة",
                                        tone = if (rule.enabled) BadgeTone.SUCCESS else BadgeTone.DANGER,
                                        showDot = true
                                    )
                                }
                                AlKamelIconActionButton(
                                    icon = AlKamelIcons.Delete,
                                    contentDescription = "حذف القاعدة",
                                    tint = ext.brandRed,
                                    containerColor = ext.dangerContainer,
                                    tag = "reward_rule_delete_${rule.id}",
                                    onClick = { pendingDeleteRule = rule }
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = "شراء ${ArabicTextFormat.number(rule.requiredCount)}× فئة ${ArabicTextFormat.riyal(rule.purchaseAmount)}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = titleContrastColor
                                    )
                                    Text(
                                        text = if (isSameCategory) {
                                            "المكافأة التلقائية: كرت مجاني من نفس الفئة (${ArabicTextFormat.riyal(rule.purchaseAmount)})"
                                        } else {
                                            "المكافأة المخصصة: كرت هدية بقيمة ${ArabicTextFormat.riyal(rule.giftAmount)}"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (rule.enabled) ruleAccent else ext.textMuted
                                    )
                                }
                                Switch(
                                    checked = rule.enabled,
                                    onCheckedChange = { checked ->
                                        RewardManager.setRuleEnabled(context, rule.id, checked)
                                        refreshKey++
                                        onDataChanged()
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = if (isSameCategory) ext.brandOrange else ext.brandBlue,
                                        uncheckedThumbColor = Color.White,
                                        uncheckedTrackColor = ext.brandRed.copy(alpha = 0.30f),
                                        uncheckedBorderColor = ext.brandRed.copy(alpha = 0.55f)
                                    ),
                                    modifier = Modifier.testTag("reward_rule_toggle_${rule.id}")
                                )
                            }
                        }
                    }
                }
            }

            item {
                SectionHeader(
                    title = "سجل الهدايا المرسلة (${ArabicTextFormat.number(history.size)})",
                    actionLabel = if (history.isNotEmpty()) "مسح السجل" else null,
                    onAction = { showClearHistoryConfirm = true }
                )
            }

            if (history.isEmpty()) {
                item {
                    AlKamelEmptyState(
                        icon = AlKamelIcons.Card,
                        title = "لا توجد هدايا مرسلة بعد",
                        description = "سيظهر هنا كل كرت مكافأة يتم تسليمه للعملاء مع الوقت ورقم الكرت."
                    )
                }
            } else {
                items(history.take(80)) { item ->
                    AlKamelListItem(
                        title = "${ArabicTextFormat.riyal(item.giftAmount)} • ${ArabicTextFormat.ltr(item.phone)}",
                        subtitle = "كرت الهدية: ${ArabicTextFormat.ltr(item.card)} (مقابل فئة ${ArabicTextFormat.riyal(item.purchaseAmount)})",
                        meta = "${ArabicTextFormat.ltr(item.time)} • ${ArabicTextFormat.simLabel(item.sim)}",
                        leadingIcon = AlKamelIcons.Rewards,
                        accentColor = ext.brandOrange,
                        trailingBadgeLabel = "مُرسلة",
                        trailingBadgeTone = BadgeTone.GOLD
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
    }

    if (showAddRuleSheet) {
        AlKamelBottomSheet(
            title = "إضافة قاعدة مكافأة جديدة",
            subtitle = "الفئات المتاحة حالياً: $categoriesHint",
            onDismiss = { showAddRuleSheet = false }
        ) {
            // Dual-Mode Rule Type Selector
            Text(
                text = "نوع قاعدة المكافأة",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = titleContrastColor
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RuleModeOptionChip(
                    title = "فئة مخصصة",
                    subtitle = "شراء فئة ← هدية بفئة أخرى",
                    selected = selectedRuleType == RewardManager.RuleType.CUSTOM_CATEGORY,
                    accentColor = ext.brandBlue,
                    tag = "reward_mode_custom",
                    modifier = Modifier.weight(1f),
                    onClick = { selectedRuleType = RewardManager.RuleType.CUSTOM_CATEGORY }
                )
                RuleModeOptionChip(
                    title = "من نفس الفئة",
                    subtitle = "كرت مجاني من نفس الفئة",
                    selected = selectedRuleType == RewardManager.RuleType.SAME_CATEGORY,
                    accentColor = ext.brandOrange,
                    tag = "reward_mode_same",
                    modifier = Modifier.weight(1f),
                    onClick = { selectedRuleType = RewardManager.RuleType.SAME_CATEGORY }
                )
            }

            AlKamelTextField(
                value = purchaseAmountText,
                onValueChange = { purchaseAmountText = it.filter(Char::isDigit) },
                label = "فئة الشراء (بالريال)",
                placeholder = "مثال: 250",
                forceLtrContent = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                tag = "reward_purchase_amount"
            )
            AlKamelTextField(
                value = requiredCountText,
                onValueChange = { requiredCountText = it.filter(Char::isDigit) },
                label = "عدد الكروت المطلوب شراؤها",
                placeholder = "مثال: 10",
                forceLtrContent = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                tag = "reward_required_count"
            )

            if (selectedRuleType == RewardManager.RuleType.CUSTOM_CATEGORY) {
                AlKamelTextField(
                    value = giftAmountText,
                    onValueChange = { giftAmountText = it.filter(Char::isDigit) },
                    label = "فئة كرت الهدية (بالريال)",
                    placeholder = "مثال: 100",
                    forceLtrContent = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    tag = "reward_gift_amount"
                )
            } else {
                val previewAmount = purchaseAmountText.toIntOrNull()
                val previewCount = requiredCountText.toIntOrNull()
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AlKamelRadius.md),
                    color = ext.brandOrange.copy(alpha = if (ext.isDark) 0.14f else 0.10f),
                    border = BorderStroke(1.dp, ext.brandOrange.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = AlKamelIcons.Rewards,
                            contentDescription = null,
                            tint = ext.brandOrange,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = if (previewAmount != null && previewAmount > 0 && previewCount != null && previewCount > 0) {
                                "عند شراء ${ArabicTextFormat.number(previewCount)} كروت من فئة ${ArabicTextFormat.riyal(previewAmount)}، يحصل العميل تلقائياً على كرت مجاني من نفس الفئة (${ArabicTextFormat.riyal(previewAmount)})."
                            } else {
                                "سيحصل العميل تلقائياً على كرت مجاني من نفس فئة الشراء فور إكمال العدد المطلوب."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = titleContrastColor
                        )
                    }
                }
            }

            AlKamelPrimaryButton(
                text = "حفظ القاعدة",
                icon = AlKamelIcons.Success,
                modifier = Modifier.fillMaxWidth(),
                tag = "reward_save_rule_btn",
                onClick = {
                    val p = purchaseAmountText.toIntOrNull() ?: 0
                    val c = requiredCountText.toIntOrNull() ?: 0
                    val g = if (selectedRuleType == RewardManager.RuleType.SAME_CATEGORY) p else (giftAmountText.toIntOrNull() ?: 0)
                    if (p <= 0 || c <= 0 || g <= 0) {
                        Toast.makeText(context, "أدخل قيماً صحيحة أكبر من صفر", Toast.LENGTH_SHORT).show()
                    } else {
                        val saved = RewardManager.saveRule(context, p, c, g, selectedRuleType)
                        if (saved) {
                            purchaseAmountText = ""
                            requiredCountText = ""
                            giftAmountText = ""
                            showAddRuleSheet = false
                            refreshKey++
                            onDataChanged()
                            Toast.makeText(context, "تم حفظ قاعدة المكافأة بنجاح", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "تعذر حفظ القاعدة", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            )
        }
    }

    pendingDeleteRule?.let { rule ->
        AlKamelConfirmDialog(
            title = "حذف قاعدة المكافأة",
            message = "هل تريد حذف قاعدة (${rule.ruleType.labelAr}) لفئة ${ArabicTextFormat.riyal(rule.purchaseAmount)} (${rule.requiredCount} كروت ← هدية ${ArabicTextFormat.riyal(rule.giftAmount)})؟",
            confirmLabel = "حذف القاعدة",
            isDestructive = true,
            onConfirm = {
                RewardManager.deleteRule(context, rule.id)
                pendingDeleteRule = null
                refreshKey++
                onDataChanged()
                Toast.makeText(context, "تم حذف القاعدة", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { pendingDeleteRule = null }
        )
    }

    if (showClearHistoryConfirm) {
        AlKamelConfirmDialog(
            title = "مسح سجل الهدايا",
            message = "سيتم حذف جميع سجلات الهدايا المرسلة السابقة مع الإبقاء على قواعد البرنامج.",
            confirmLabel = "مسح السجل",
            isDestructive = true,
            onConfirm = {
                val phones = history.map { it.phone }.toSet()
                val removed = RewardManager.deleteHistoryPhones(context, phones)
                showClearHistoryConfirm = false
                refreshKey++
                Toast.makeText(context, "تم مسح $removed سجل", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showClearHistoryConfirm = false }
        )
    }
}

@Composable
private fun RuleModeOptionChip(
    title: String,
    subtitle: String,
    selected: Boolean,
    accentColor: Color,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val ext = AlKamelTheme.colors
    Surface(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 60.dp)
            .testTag(tag),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) accentColor.copy(alpha = if (ext.isDark) 0.22f else 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) accentColor else ext.cardBorder
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Black,
                color = if (selected) accentColor else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = ext.textMuted
            )
        }
    }
}
