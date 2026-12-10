package ye.alkamel.cardsender.ui.screens

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ye.alkamel.cardsender.CardQueueProcessor
import ye.alkamel.cardsender.IncomingSmsReconciler
import ye.alkamel.cardsender.Operation
import ye.alkamel.cardsender.OperationLog
import ye.alkamel.cardsender.PendingQueue
import ye.alkamel.cardsender.PendingSale
import ye.alkamel.cardsender.SimRouting
import ye.alkamel.cardsender.SmsArchiveActivity
import ye.alkamel.cardsender.SmsDispatchEngine
import ye.alkamel.cardsender.SmsReceiver
import ye.alkamel.cardsender.ui.components.AlKamelBadge
import ye.alkamel.cardsender.ui.components.AlKamelCard
import ye.alkamel.cardsender.ui.components.AlKamelConfirmDialog
import ye.alkamel.cardsender.ui.components.AlKamelEmptyState
import ye.alkamel.cardsender.ui.components.AlKamelFilterChip
import ye.alkamel.cardsender.ui.components.AlKamelListItem
import ye.alkamel.cardsender.ui.components.AlKamelOutlinedButton
import ye.alkamel.cardsender.ui.components.AlKamelSearchBar
import ye.alkamel.cardsender.ui.components.AlKamelSecondaryButton
import ye.alkamel.cardsender.ui.components.AlKamelTopBar
import ye.alkamel.cardsender.ui.components.BadgeTone
import ye.alkamel.cardsender.ui.components.FeatureActionCard
import ye.alkamel.cardsender.ui.components.SectionHeader
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelSpacing
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

@Composable
fun SmsReviewScreen(
    onBack: () -> Unit,
    onDataChanged: () -> Unit = {}
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    var refreshKey by remember { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var isScanningInbox by remember { mutableStateOf(false) }
    var pendingRetry by remember { mutableStateOf<PendingSale?>(null) }
    var pendingRemove by remember { mutableStateOf<PendingSale?>(null) }
    var pendingResendLog by remember { mutableStateOf<Operation?>(null) }
    var pendingReprocessLog by remember { mutableStateOf<Operation?>(null) }

    val q = query.trim()
    val reviewQueue = remember(refreshKey, q) {
        PendingQueue.pending(context)
            .filter { it.state == "REVIEW" || it.state == "PROCESSING" || it.state == "RETRYABLE" }
            .filter {
                q.isEmpty() || it.phone.contains(q) || it.error.contains(q, true) || it.amount.toString().contains(q) || it.allocatedCard.contains(q, true)
            }
    }
    val reviewQueueIds = remember(reviewQueue) { reviewQueue.map { it.id }.toSet() }
    val reviewLogs = remember(refreshKey, q) {
        OperationLog.recent(context, 150)
            .filter { it.status.equals("REVIEW", true) || it.status.equals("FAILED", true) }
            .filter {
                q.isEmpty() || it.phone.contains(q) || it.error.contains(q, true) || it.amount.toString().contains(q) || it.card.contains(q, true)
            }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AlKamelTopBar(
            title = "مراجعة الحوالات والرسائل",
            subtitle = "فحص الحالات الموقوفة واسترداد أي رسالة واردة متأخرة",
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
            item {
                FeatureActionCard(
                    title = if (isScanningInbox) "جاري فحص صندوق الوارد…" else "فحص واسترداد رسائل الوارد (Jaib / المحافظ)",
                    subtitle = "يتحقق فوراً من صندوق SMS لاسترداد أي رسالة حوالة لم يصل بثّها للتطبيق خلال آخر ساعتين دون تكرار",
                    icon = AlKamelIcons.Refresh,
                    accentColor = ext.brandOrange,
                    onClick = {
                        if (isScanningInbox) return@FeatureActionCard
                        isScanningInbox = true
                        SmsDispatchEngine.executeAsync(context, "alkamel:manual_inbox_recover") {
                            val report = IncomingSmsReconciler.reconcileRecentInbox(
                                context = context,
                                forceLookbackRecent = true,
                                drainSynchronously = false
                            )
                            Handler(Looper.getMainLooper()).post {
                                isScanningInbox = false
                                refreshKey++
                                onDataChanged()
                                val msg = when {
                                    report.permissionMissing -> "صلاحية قراءة الرسائل READ_SMS غير ممنوحة"
                                    report.recovered > 0 -> "تم استرداد ومعالجة ${ArabicTextFormat.number(report.recovered)} رسالة واردة بنجاح"
                                    else -> "جميع رسائل الوارد الأخيرة مسجّلة ومعالَجة بالكامل"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    tag = "review_recover_inbox_btn"
                )
            }

            item {
                FeatureActionCard(
                    title = "فتح أرشيف SMS للتحقق قبل إعادة الإرسال",
                    subtitle = "تحقق من عدم وصول الكرت للعميل سابقاً قبل إعادة المحاولة",
                    icon = AlKamelIcons.SmsArchive,
                    accentColor = ext.info,
                    onClick = { context.startActivity(Intent(context, SmsArchiveActivity::class.java)) },
                    tag = "review_open_archive"
                )
            }

            item {
                AlKamelSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = "ابحث بالرقم أو المبلغ أو نص السبب…",
                    tag = "review_search_bar"
                )
            }

            if (reviewQueue.isNotEmpty()) {
                item { SectionHeader(title = "حوالات موقوفة في الطابور (${ArabicTextFormat.number(reviewQueue.size)})") }
                items(reviewQueue, key = { it.id }) { item ->
                    AlKamelCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${ArabicTextFormat.riyal(item.amount)} • ${ArabicTextFormat.ltr(item.phone)}",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = "${ArabicTextFormat.ltr(item.time)} • ${ArabicTextFormat.simLabel(item.sim)}" +
                                        if (item.smsAttempt > 0) " • محاولة ${ArabicTextFormat.number(item.smsAttempt)}" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (item.allocatedCard.isNotBlank()) {
                                    Text(
                                        text = "كرت محجوز: ${ArabicTextFormat.ltr(item.allocatedCard)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ext.success
                                    )
                                }
                            }
                            AlKamelBadge(
                                label = when (item.state) {
                                    "REVIEW" -> "مراجعة"
                                    "RETRYABLE" -> "إعادة تلقائية"
                                    else -> "قيد التنفيذ"
                                },
                                tone = when (item.state) {
                                    "REVIEW" -> BadgeTone.DANGER
                                    "RETRYABLE" -> BadgeTone.WARNING
                                    else -> BadgeTone.INFO
                                }
                            )
                        }
                        if (item.error.isNotBlank()) {
                            Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                            Text(item.error, style = MaterialTheme.typography.bodySmall, color = ext.danger)
                        }
                        Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                        ) {
                            AlKamelSecondaryButton(
                                text = if (item.allocatedCard.isNotBlank()) "إعادة إرسال الكرت الآن" else "إعادة المحاولة",
                                icon = AlKamelIcons.Refresh,
                                modifier = Modifier.weight(1f),
                                tag = "review_queue_resend_${item.id}",
                                onClick = { pendingRetry = item }
                            )
                            AlKamelOutlinedButton(
                                text = "إزالة",
                                icon = AlKamelIcons.Delete,
                                onClick = { pendingRemove = item }
                            )
                        }
                    }
                }
            }

            item { SectionHeader(title = "سجل رسائل المراجعة والأخطاء (${ArabicTextFormat.number(reviewLogs.size)})") }

            if (reviewLogs.isEmpty() && reviewQueue.isEmpty()) {
                item {
                    AlKamelEmptyState(
                        icon = AlKamelIcons.Success,
                        title = "لا توجد رسائل تحتاج مراجعة",
                        description = "تظهر هنا أي رسالة محفظة غير واضحة أو عملية متوقفة للحماية مع خيار إعادة المعالجة أو الإرسال المباشر."
                    )
                }
            } else {
                items(reviewLogs, key = { it.id }) { op ->
                    val notInActiveQueue = op.queueId.isBlank() || op.queueId !in reviewQueueIds
                    val hasDispensedCard = op.card.isNotBlank() && op.phone.isNotBlank() && op.amount > 0
                    val hasDirectReprocessTarget = SmsReceiver.normalizeDigitsStatic(op.phone).filter(Char::isDigit).length >= 7 && op.amount > 0
                    if (notInActiveQueue) {
                        AlKamelCard(accentColor = ext.danger) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${if (op.amount > 0) ArabicTextFormat.riyal(op.amount) else "مبلغ غير محدد"} • ${ArabicTextFormat.ltr(op.phone)}",
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    if (op.card.isNotBlank()) {
                                        Text(
                                            text = "كرت مصروف: ${ArabicTextFormat.ltr(op.card)}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = ext.success
                                        )
                                    }
                                    Text(
                                        text = "${ArabicTextFormat.ltr(op.time)} • ${ArabicTextFormat.simLabel(op.sim)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                AlKamelBadge(
                                    label = if (op.status.equals("FAILED", true)) "فشل" else "مراجعة",
                                    tone = BadgeTone.DANGER
                                )
                            }
                            if (op.error.isNotBlank()) {
                                Spacer(modifier = Modifier.height(AlKamelSpacing.xs))
                                Text(op.error, style = MaterialTheme.typography.bodySmall, color = ext.danger)
                            }
                            Spacer(modifier = Modifier.height(AlKamelSpacing.sm))
                            AlKamelSecondaryButton(
                                text = when {
                                    hasDispensedCard -> "إعادة إرسال الكرت الآن"
                                    hasDirectReprocessTarget -> "إعادة المعالجة والإرسال الآن"
                                    else -> "تحديد البيانات وإرسال كرت"
                                },
                                icon = AlKamelIcons.Refresh,
                                modifier = Modifier.fillMaxWidth(),
                                tag = if (hasDispensedCard) "review_log_resend_${op.id}" else "review_log_reprocess_${op.id}",
                                onClick = {
                                    if (hasDispensedCard) {
                                        pendingResendLog = op
                                    } else {
                                        pendingReprocessLog = op
                                    }
                                }
                            )
                        }
                    } else {
                        AlKamelListItem(
                            title = "${if (op.amount > 0) ArabicTextFormat.riyal(op.amount) else "مبلغ غير محدد"} • ${ArabicTextFormat.ltr(op.phone)}",
                            subtitle = op.error.ifBlank { "عملية محالة للمراجعة" },
                            meta = "${ArabicTextFormat.ltr(op.time)} • ${ArabicTextFormat.simLabel(op.sim)}",
                            leadingIcon = AlKamelIcons.Warning,
                            accentColor = ext.danger,
                            trailingBadgeLabel = op.status,
                            trailingBadgeTone = BadgeTone.DANGER
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(AlKamelSpacing.lg)) }
        }
    }

    pendingRetry?.let { item ->
        val message = if (item.allocatedCard.isNotBlank()) {
            "سيتم إعادة إرسال نفس الكرت المحجوز (${ArabicTextFormat.ltr(item.allocatedCard)}) للعميل ${ArabicTextFormat.ltr(item.phone)} عبر ${ArabicTextFormat.simLabel(item.sim)} دون سحب كرت جديد."
        } else {
            "هل تحققت من أرشيف SMS أن العميل ${ArabicTextFormat.ltr(item.phone)} لم يستلم الكرت سابقاً؟"
        }
        AlKamelConfirmDialog(
            title = if (item.allocatedCard.isNotBlank()) "إعادة إرسال الكرت الآن" else "تأكيد إعادة المحاولة",
            message = message,
            confirmLabel = "إعادة الإرسال",
            onConfirm = {
                val ok = CardQueueProcessor.resendQueueItemNow(context, item.id)
                pendingRetry = null
                refreshKey++
                onDataChanged()
                Toast.makeText(
                    context,
                    if (ok) "جاري إعادة إرسال الكرت عبر SMS..." else "تعذر إعادة المحاولة",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDismiss = { pendingRetry = null }
        )
    }

    pendingResendLog?.let { op ->
        AlKamelConfirmDialog(
            title = "إعادة إرسال الكرت فوراً",
            message = "سيتم إعادة إرسال نفس الكرت (${ArabicTextFormat.ltr(op.card)}) إلى ${ArabicTextFormat.ltr(op.phone)} عبر ${ArabicTextFormat.simLabel(op.sim)} دون سحب كرت جديد من المخزون.",
            confirmLabel = "إرسال الآن",
            onConfirm = {
                pendingResendLog = null
                CardQueueProcessor.resendLoggedOperationNow(context, op) { res ->
                    Handler(Looper.getMainLooper()).post {
                        refreshKey++
                        onDataChanged()
                        Toast.makeText(
                            context,
                            if (res.success) "تم إرسال أمر إعادة إرسال الكرت عبر SMS" else res.error.ifBlank { "تعذر إعادة الإرسال" },
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            },
            onDismiss = { pendingResendLog = null }
        )
    }

    pendingReprocessLog?.let { op ->
        ReprocessReviewOperationDialog(
            op = op,
            onDismiss = { pendingReprocessLog = null },
            onConfirm = { targetPhone, targetAmount, targetSim ->
                pendingReprocessLog = null
                SmsDispatchEngine.executeAsync(context, "alkamel:reprocess_review") {
                    val res = CardQueueProcessor.reprocessReviewOperationNow(
                        context = context,
                        op = op,
                        targetPhone = targetPhone,
                        targetAmount = targetAmount,
                        targetSim = targetSim,
                        drainSynchronously = false
                    )
                    Handler(Looper.getMainLooper()).post {
                        refreshKey++
                        onDataChanged()
                        Toast.makeText(
                            context,
                            if (res.success) "تمت إعادة المعالجة وإرسال الكرت عبر ${SimRouting.label(targetSim)}"
                            else res.error.ifBlank { "تعذر إعادة المعالجة" },
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        )
    }

    pendingRemove?.let { item ->
        AlKamelConfirmDialog(
            title = "إزالة الحوالة الموقوفة",
            message = "هل تريد حذف هذه الحوالة نهائياً من طابور المراجعة؟",
            confirmLabel = "إزالة",
            isDestructive = true,
            onConfirm = {
                PendingQueue.remove(context, item.id)
                pendingRemove = null
                refreshKey++
                onDataChanged()
                Toast.makeText(context, "تمت إزالة الحوالة", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { pendingRemove = null }
        )
    }
}

@Composable
internal fun ReprocessReviewOperationDialog(
    op: Operation,
    onDismiss: () -> Unit,
    onConfirm: (phone: String, amount: Int, sim: Int) -> Unit
) {
    val initialDigits = remember(op.id) {
        SmsReceiver.normalizeDigitsStatic(op.phone).filter(Char::isDigit)
    }
    var phoneInput by remember(op.id) { mutableStateOf(initialDigits) }
    var amountInput by remember(op.id) { mutableStateOf(if (op.amount > 0) op.amount.toString() else "") }
    var selectedSim by remember(op.id) { mutableIntStateOf(SimRouting.normalizeSim(op.sim)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "إعادة المعالجة والإرسال المباشر",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AlKamelSpacing.sm)) {
                if (op.error.isNotBlank()) {
                    Text(
                        text = op.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedTextField(
                    value = phoneInput,
                    onValueChange = { phoneInput = it },
                    label = { Text("رقم جوال المشترك") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reprocess_phone_input")
                )
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { amountInput = it },
                    label = { Text("فئة الكرت / المبلغ (ريال)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reprocess_amount_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AlKamelSpacing.xs)
                ) {
                    AlKamelFilterChip(
                        label = "SIM 1",
                        selected = selectedSim == SimRouting.SIM1,
                        onClick = { selectedSim = SimRouting.SIM1 },
                        modifier = Modifier.weight(1f),
                        tag = "reprocess_sim1_chip"
                    )
                    AlKamelFilterChip(
                        label = "SIM 2",
                        selected = selectedSim == SimRouting.SIM2,
                        onClick = { selectedSim = SimRouting.SIM2 },
                        modifier = Modifier.weight(1f),
                        tag = "reprocess_sim2_chip"
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val amount = SmsReceiver.normalizeDigitsStatic(amountInput).filter(Char::isDigit).toIntOrNull() ?: 0
                    onConfirm(phoneInput.trim(), amount, selectedSim)
                },
                modifier = Modifier.testTag("reprocess_confirm_btn")
            ) {
                Text("إعادة المعالجة والإرسال")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("إلغاء")
            }
        }
    )
}
