package ye.alkamel.cardsender.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ye.alkamel.cardsender.CardQueueProcessor
import ye.alkamel.cardsender.CreditMovementType
import ye.alkamel.cardsender.ServiceControl
import ye.alkamel.cardsender.SimRouting
import ye.alkamel.cardsender.SubscriberCreditManager
import ye.alkamel.cardsender.SubscriberCreditMovement
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelDangerButton
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelFilterChip
import ye.alkamel.cardsender.ui.components.AlKamelPrimaryButton
import ye.alkamel.cardsender.ui.components.AlKamelSecondaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTextField
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.QuickCardDispatcher
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelDimens
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SubscriberCreditDetailView(
    phone: String,
    subscriberName: String?,
    onBack: () -> Unit,
    onDataChanged: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    var refreshKey by remember { mutableIntStateOf(0) }
    var showDispenseDialog by remember { mutableStateOf(false) }
    var showManualSettleDialog by remember { mutableStateOf(false) }
    var lastCheckMessage by remember { mutableStateOf<String?>(null) }

    val creditVersion by SubscriberCreditManager.changes.collectAsStateWithLifecycle()

    val record = remember(phone, refreshKey, creditVersion) {
        SubscriberCreditManager.recordForPhone(context, phone)
    }
    val eligibility = remember(phone, refreshKey, creditVersion) {
        SubscriberCreditManager.recheckEligibility(context, phone)
    }
    val movements = remember(phone, refreshKey, creditVersion) {
        SubscriberCreditManager.historyForPhone(context, phone)
    }

    val currentBalance = eligibility.currentBalance
    val titleText = if (!subscriberName.isNullOrBlank()) {
        subscriberName
    } else {
        "تفاصيل رصيد المشترك"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("subscriber_credit_detail_view"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = titleText,
            subtitle = ArabicTextFormat.ltr(phone),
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
            // Subscriber Credit Summary Card
            item {
                AlKamelCard(
                    accentRightBarColor = when {
                        currentBalance <= 0 -> ext.textMuted
                        eligibility.bestReadyCategory != null -> ext.success
                        else -> ext.brandOrange
                    }
                ) {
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
                                text = "الرصيد الدائن الحالي",
                                style = MaterialTheme.typography.labelMedium,
                                color = ext.textMuted
                            )
                            Text(
                                text = ArabicTextFormat.riyal(currentBalance),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Black,
                                color = if (currentBalance > 0) ext.success else ext.textMuted,
                                modifier = Modifier.testTag("credit_detail_balance_text")
                            )
                            if (!record?.updatedTime.isNullOrBlank()) {
                                Text(
                                    text = "آخر تحديث: ${ArabicTextFormat.ltr(record!!.updatedTime)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ext.textMuted
                                )
                            }
                        }
                        AlKamelBadge(
                            label = "الشريحة 1 (SIM 1)",
                            tone = BadgeTone.SIM1,
                            showDot = true
                        )
                    }

                    Spacer(modifier = Modifier.height(AlKamelSpacing.xs))

                    val statusHint = when {
                        currentBalance <= 0 ->
                            "تمت تسوية رصيد هذا المشترك بالكامل ولا يوجد رصيد دائن متبقٍ حالياً."
                        eligibility.bestReadyCategory != null ->
                            "الرصيد الحالي يستوفي فئة كرت ${ArabicTextFormat.riyal(eligibility.bestReadyCategory!!)} متوفرة في مخزون الشريحة 1."
                        eligibility.lowestInStockCategory != null -> {
                            val needed = (eligibility.lowestInStockCategory!! - currentBalance).coerceAtLeast(0)
                            "أقل فئة كرت متوفرة حالياً ${ArabicTextFormat.riyal(eligibility.lowestInStockCategory!!)} — يتبقى ${ArabicTextFormat.riyal(needed)} للاستيفاء التلقائي عبر الشريحة 1."
                        }
                        else ->
                            "لا توجد كروت متوفرة في المخزون حالياً؛ سيُصرف تلقائياً عبر الشريحة 1 عند توفر فئة مستوفاة."
                    }
                    Text(
                        text = statusHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (eligibility.pendingQueueCount > 0) {
                        Spacer(modifier = Modifier.height(AlKamelSpacing.xxs))
                        AlKamelBadge(
                            label = "توجد ${ArabicTextFormat.number(eligibility.pendingQueueCount)} حوالة معلّقة في الطابور لهذا الرقم",
                            tone = BadgeTone.WARNING
                        )
                    }

                    lastCheckMessage?.let { msg ->
                        Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ext.brandBlue,
                            modifier = Modifier.testTag("credit_detail_reverify_result")
                        )
                    }

                    Spacer(modifier = Modifier.height(AlKamelSpacing.sm))

                    // Action Buttons
                    if (eligibility.availableCategories.isNotEmpty()) {
                        AlKamelPrimaryButton(
                            text = "صرف كرت من الرصيد عبر الشريحة 1",
                            icon = AlKamelIcons.Sales,
                            modifier = Modifier.fillMaxWidth(),
                            tag = "credit_detail_dispense_btn",
                            onClick = { showDispenseDialog = true }
                        )
                        Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                    ) {
                        AlKamelSecondaryButton(
                            text = "إعادة التحقق",
                            icon = AlKamelIcons.Refresh,
                            modifier = Modifier.weight(1f),
                            tag = "credit_detail_reverify_btn",
                            onClick = {
                                if (eligibility.pendingQueueCount > 0 && ServiceControl.isEnabled(context)) {
                                    CardQueueProcessor.process(context)
                                }
                                val latest = SubscriberCreditManager.recheckEligibility(context, phone)
                                val feedback = when {
                                    latest.currentBalance <= 0 ->
                                        "تم التحقق: رصيد المشترك الآن 0 ريال (تمت التسوية بالكامل)."
                                    latest.bestReadyCategory != null ->
                                        "تم التحقق: الرصيد (${ArabicTextFormat.riyal(latest.currentBalance)}) يستوفي كرت ${ArabicTextFormat.riyal(latest.bestReadyCategory!!)} متوفر على الشريحة 1 — يمكنك الصرف الآن."
                                    latest.lowestInStockCategory != null -> {
                                        val diff = (latest.lowestInStockCategory!! - latest.currentBalance).coerceAtLeast(0)
                                        "تم التحقق: الرصيد (${ArabicTextFormat.riyal(latest.currentBalance)}) أقل من أقل فئة متوفرة (${ArabicTextFormat.riyal(latest.lowestInStockCategory!!)}) بمقدار ${ArabicTextFormat.riyal(diff)}."
                                    }
                                    else ->
                                        "تم التحقق: الرصيد ${ArabicTextFormat.riyal(latest.currentBalance)} ولا توجد فئات متوفرة في المخزون حالياً."
                                }
                                lastCheckMessage = feedback
                                refreshKey++
                                onDataChanged()
                                Toast.makeText(context, feedback, Toast.LENGTH_LONG).show()
                            }
                        )
                        if (currentBalance > 0) {
                            AlKamelDangerButton(
                                text = "تسوية يدوية",
                                icon = AlKamelIcons.Edit,
                                modifier = Modifier.weight(1f),
                                tag = "credit_detail_manual_settle_btn",
                                onClick = { showManualSettleDialog = true }
                            )
                        }
                    }
                }
            }

            // Movement History Timeline
            item {
                SectionHeader(
                    title = "سجل حركات الرصيد (${ArabicTextFormat.number(movements.size)})"
                )
            }

            if (movements.isEmpty()) {
                item {
                    AlKamelEmptyState(
                        icon = AlKamelIcons.SalesReport,
                        title = "لا توجد حركات مسجّلة بعد",
                        description = "ستظهر هنا كل حركة إضافة رصيد مستحق أو تجميع مع تحويل لاحق أو خصم وصرف كرت أو تسوية يدوية."
                    )
                }
            } else {
                items(movements, key = { it.id }) { movement ->
                    CreditMovementCard(movement = movement)
                }
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
    }

    if (showDispenseDialog && currentBalance > 0) {
        val cats = eligibility.availableCategories
        AlertDialog(
            onDismissRequest = { showDispenseDialog = false },
            title = { Text("صرف كرت من الرصيد عبر الشريحة 1", style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "المشترك: ${ArabicTextFormat.ltr(phone)} • الرصيد الحالي: ${ArabicTextFormat.riyal(currentBalance)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (cats.isEmpty()) {
                        Text(
                            text = "لا توجد فئات كروت متوفرة في المخزون ضمن الرصيد الحالي.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    } else {
                        cats.sortedDescending().forEach { cat ->
                            val remaining = (currentBalance - cat).coerceAtLeast(0)
                            val label = if (remaining > 0) {
                                "صرف فئة ${ArabicTextFormat.riyal(cat)} • المتبقي: ${ArabicTextFormat.riyal(remaining)}"
                            } else {
                                "صرف فئة ${ArabicTextFormat.riyal(cat)} • تصفير الرصيد"
                            }
                            AlKamelPrimaryButton(
                                text = label,
                                icon = AlKamelIcons.Sales,
                                modifier = Modifier.fillMaxWidth(),
                                tag = "credit_detail_dispense_cat_$cat",
                                onClick = {
                                    val outcome = QuickCardDispatcher.enqueueCardFromSavedCredit(
                                        context = context,
                                        rawPhone = phone,
                                        cardAmount = cat,
                                        sim = SimRouting.SIM1
                                    )
                                    showDispenseDialog = false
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
                TextButton(onClick = { showDispenseDialog = false }) {
                    Text("إغلاق")
                }
            }
        )
    }

    if (showManualSettleDialog && currentBalance > 0) {
        ManualCreditSettlementDialog(
            phone = phone,
            currentBalance = currentBalance,
            onDismiss = { showManualSettleDialog = false },
            onConfirm = { settleAmount, note ->
                val outcome = SubscriberCreditManager.manualSettle(
                    context = context,
                    phone = phone,
                    amount = settleAmount,
                    note = note
                )
                showManualSettleDialog = false
                refreshKey++
                onDataChanged()
                val toastMsg = if (outcome.applied) {
                    if (outcome.newBalance > 0) {
                        "تمت التسوية اليدوية بنجاح • الرصيد المتبقي: ${ArabicTextFormat.riyal(outcome.newBalance)}"
                    } else {
                        "تمت تصفية الرصيد الدائن للمشترك بنجاح"
                    }
                } else {
                    "تعذر تنفيذ التسوية اليدوية"
                }
                Toast.makeText(context, toastMsg, Toast.LENGTH_LONG).show()
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreditMovementCard(movement: SubscriberCreditMovement) {
    val ext = AlKamelTheme.colors
    val (badgeTone, accentColor) = when (movement.type) {
        CreditMovementType.ADD_CREDIT -> BadgeTone.INFO to ext.brandBlue
        CreditMovementType.COMBINE_TRANSFER -> BadgeTone.GOLD to ext.brandOrange
        CreditMovementType.CARD_DISPENSED -> BadgeTone.SUCCESS to ext.success
        CreditMovementType.MANUAL_SETTLEMENT -> BadgeTone.NEUTRAL to ext.textMuted
    }
    val deltaText = when {
        movement.amountDelta > 0 -> "+${ArabicTextFormat.riyal(movement.amountDelta)}"
        movement.amountDelta < 0 -> "-${ArabicTextFormat.riyal(-movement.amountDelta)}"
        else -> ArabicTextFormat.riyal(0)
    }

    AlKamelCard(
        accentRightBarColor = accentColor,
        tag = "credit_movement_${movement.id}"
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            AlKamelBadge(
                label = movement.type.labelAr,
                tone = badgeTone
            )
            Text(
                text = deltaText,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold,
                color = if (movement.amountDelta >= 0) ext.success else ext.brandOrange
            )
        }
        Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (movement.transferAmount > 0) {
                Text(
                    text = "تحويل: ${ArabicTextFormat.riyal(movement.transferAmount)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (movement.cardAmount > 0) {
                Text(
                    text = "كرت مصروف: ${ArabicTextFormat.riyal(movement.cardAmount)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = ext.success
                )
            }
            Text(
                text = "الرصيد: ${ArabicTextFormat.riyal(movement.previousBalance)} ← ${ArabicTextFormat.riyal(movement.newBalance)}",
                style = MaterialTheme.typography.labelMedium,
                color = ext.textMuted
            )
        }
        if (movement.note.isNotBlank()) {
            Spacer(modifier = Modifier.height(AlKamelSpacing.xxs))
            Text(
                text = movement.note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (movement.time.isNotBlank()) {
            Spacer(modifier = Modifier.height(AlKamelSpacing.xxs))
            Text(
                text = "${ArabicTextFormat.ltr(movement.time)} • ${ArabicTextFormat.simLabel(movement.sim)}",
                style = MaterialTheme.typography.labelSmall,
                color = ext.textMuted
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManualCreditSettlementDialog(
    phone: String,
    currentBalance: Int,
    onDismiss: () -> Unit,
    onConfirm: (amount: Int, note: String) -> Unit
) {
    var fullSettlement by remember { mutableStateOf(true) }
    var amountText by remember { mutableStateOf(currentBalance.toString()) }
    var noteText by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("تسوية يدوية لرصيد المشترك", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "الرقم: ${ArabicTextFormat.ltr(phone)} • الرصيد الحالي: ${ArabicTextFormat.riyal(currentBalance)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AlKamelFilterChip(
                        label = "تصفية كاملة",
                        selected = fullSettlement,
                        tag = "manual_settle_full_chip",
                        onClick = {
                            fullSettlement = true
                            amountText = currentBalance.toString()
                            errorMsg = null
                        }
                    )
                    AlKamelFilterChip(
                        label = "خصم جزئي",
                        selected = !fullSettlement,
                        tag = "manual_settle_partial_chip",
                        onClick = {
                            fullSettlement = false
                            amountText = ""
                            errorMsg = null
                        }
                    )
                }
                if (!fullSettlement) {
                    AlKamelTextField(
                        value = amountText,
                        onValueChange = { raw ->
                            amountText = raw.filter { it.isDigit() }
                            errorMsg = null
                        },
                        label = "مبلغ التسوية (ريال)",
                        placeholder = "مثال: 50",
                        forceLtrContent = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        tag = "manual_settle_amount_input"
                    )
                }
                AlKamelTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = "ملاحظة (اختياري)",
                    placeholder = "مثال: تم التسليم نقداً للزبون",
                    tag = "manual_settle_note_input"
                )
                errorMsg?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelSmall,
                        color = AlKamelTheme.colors.danger
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                modifier = Modifier.testTag("manual_settle_confirm_btn"),
                onClick = {
                    val parsed = if (fullSettlement) currentBalance else amountText.toIntOrNull() ?: 0
                    if (parsed <= 0 || parsed > currentBalance) {
                        errorMsg = "أدخل مبلغاً صحيحاً بين 1 و ${ArabicTextFormat.riyal(currentBalance)}"
                    } else {
                        onConfirm(parsed, noteText)
                    }
                }
            ) {
                Text("تأكيد التسوية")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("إلغاء")
            }
        }
    )
}
