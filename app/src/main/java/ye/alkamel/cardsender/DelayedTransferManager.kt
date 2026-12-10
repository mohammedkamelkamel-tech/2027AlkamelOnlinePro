package ye.alkamel.cardsender

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.SubscriptionManager
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

enum class DelayedSendStatus(val storageKey: String, val arabicLabel: String) {
    SENDING("SENDING", "جاري الإرسال"),
    SENT("SENT", "تم الإرسال"),
    FAILED("FAILED", "فشل الإرسال (الكرت مجمّد)");

    companion object {
        fun fromKey(raw: String?): DelayedSendStatus =
            entries.firstOrNull { it.storageKey == raw } ?: SENT
    }
}

enum class DelayedGuardStatus(val storageKey: String, val arabicLabel: String) {
    ACTIVE("ACTIVE", "حماية نشطة ضد الإشعار المتأخر"),
    MATCHED_REJECTED("MATCHED_REJECTED", "تم الرفض وإغلاق الحماية"),
    MATCHED_ALLOWED("MATCHED_ALLOWED", "تم السماح وإغلاق الحماية"),
    CLOSED("CLOSED", "مغلقة");

    companion object {
        fun fromKey(raw: String?): DelayedGuardStatus =
            entries.firstOrNull { it.storageKey == raw } ?: ACTIVE
    }
}

enum class DelayedAlertDecision(val storageKey: String, val arabicLabel: String) {
    PENDING_DECISION("PENDING_DECISION", "بانتظار قرارك"),
    REJECTED("REJECTED", "مرفوض — لم يُصرف كرت ثاني"),
    ALLOWED_SENDING("ALLOWED_SENDING", "مسموح — جاري صرف الكرت"),
    ALLOWED_SENT("ALLOWED_SENT", "مسموح — تم صرف كرت لحوالة جديدة"),
    ALLOWED_FAILED("ALLOWED_FAILED", "مسموح — تعذر إرسال الكرت");

    companion object {
        fun fromKey(raw: String?): DelayedAlertDecision =
            entries.firstOrNull { it.storageKey == raw } ?: PENDING_DECISION
    }
}

/**
 * Record of an immediate manual card dispatch made in «الحوالات المتأخرة»
 * when a wallet notification was delayed. Guards the subscriber against
 * accidental automatic double-dispensing when the delayed notification arrives later.
 */
data class DelayedManualDispatch(
    val id: String,
    val phone: String,
    val amount: Int,
    val sim: Int,
    val card: String,
    val dispatchedAtMillis: Long,
    val note: String = "",
    val sendStatus: DelayedSendStatus = DelayedSendStatus.SENDING,
    val guardStatus: DelayedGuardStatus = DelayedGuardStatus.ACTIVE,
    val operationLogId: String = ""
) {
    fun isGuardActive(nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (guardStatus != DelayedGuardStatus.ACTIVE) return false
        val age = (nowMillis - dispatchedAtMillis).coerceAtLeast(0L)
        return age <= DelayedTransferManager.GUARD_WINDOW_MILLIS
    }
}

/**
 * Record of a delayed incoming wallet notification intercepted for a subscriber
 * who already received a manual card via «الحوالات المتأخرة».
 */
data class DelayedTransferAlert(
    val id: String,
    val manualDispatchId: String,
    val phone: String,
    val amount: Int,
    val sim: Int,
    val subscriptionId: Int,
    val senderLabel: String,
    val rawBody: String,
    val fingerprint: String,
    val receivedAtMillis: Long,
    val manualDispatchedAtMillis: Long,
    val manualCard: String,
    val manualAmount: Int,
    val decision: DelayedAlertDecision = DelayedAlertDecision.PENDING_DECISION,
    val decidedAtMillis: Long = 0L,
    val secondCard: String = "",
    val secondOperationLogId: String = "",
    val decisionNote: String = ""
) {
    val delayMillis: Long
        get() = (receivedAtMillis - manualDispatchedAtMillis).coerceAtLeast(0L)
}

data class DelayedActionOutcome(
    val success: Boolean,
    val message: String,
    val card: String = "",
    val recordId: String = ""
)

/**
 * Completely isolated engine for «الحوالات المتأخرة» (Delayed Transfers).
 *
 * Isolation Guarantees:
 * - Persists exclusively to its own JSON file ([StorageConstants.DELAYED_TRANSFERS_FILE]).
 * - Never touches LoanManager, SubscriberCreditManager, ContestManager, PendingQueue,
 *   AutoWalletDb, RewardManager, or BackupManager schemas.
 * - For any incoming SMS whose subscriber has NO active manual dispatch guard in this module,
 *   [interceptIfGuarded] immediately returns false with zero side effects.
 * - Reuses [CardStore.takeFirstCard], [CardStore.recordSale], [OperationLog], [SaleCounter],
 *   and [SimRouting] strictly following the app's atomic non-duplication guarantees.
 */
object DelayedTransferManager {
    private const val TAG = "AlKamelDelayedTransfers"

    /** Manual-dispatch protection window: 72 hours (handles 1h, 6h, 24h+ delayed notifications safely). */
    const val GUARD_WINDOW_MILLIS = 72L * 60L * 60L * 1000L
    private const val MAX_STORED_DISPATCHES = 200
    private const val MAX_STORED_ALERTS = 200

    private val lock = ReentrantLock()
    private val _changes = MutableStateFlow(0L)
    val changes: StateFlow<Long> = _changes.asStateFlow()

    fun notifyExternalChange() {
        notifyChanged()
    }

    private fun notifyChanged() {
        _changes.value = _changes.value + 1L
    }

    private data class LedgerState(
        val dispatches: List<DelayedManualDispatch> = emptyList(),
        val alerts: List<DelayedTransferAlert> = emptyList()
    )

    fun normalizePhone(raw: String): String {
        val asciiDigits = buildString(raw.length) {
            for (ch in raw) {
                when (ch) {
                    in '0'..'9' -> append(ch)
                    in '\u0660'..'\u0669' -> append(('0'.code + (ch.code - '\u0660'.code)).toChar())
                    in '\u06F0'..'\u06F9' -> append(('0'.code + (ch.code - '\u06F0'.code)).toChar())
                }
            }
        }
        return when {
            asciiDigits.startsWith("00967") && asciiDigits.length >= 14 -> asciiDigits.removePrefix("00967").takeLast(9)
            asciiDigits.startsWith("967") && asciiDigits.length >= 12 -> asciiDigits.removePrefix("967").takeLast(9)
            asciiDigits.startsWith("0") && asciiDigits.length == 10 && asciiDigits[1] == '7' -> asciiDigits.drop(1)
            else -> asciiDigits
        }
    }

    /**
     * Resolves either a full subscriber mobile number OR a registered Jaib alternate number
     * from [ContactMap] for the selected [sim].
     * Returns Pair(normalizedPhone, matchedAlternateIdOrNull).
     */
    fun resolvePhoneOrAlternate(context: Context, rawInput: String, sim: Int): Pair<String, String?> {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank()) return "" to null
        val normalizedSim = SimRouting.normalizeSim(sim)
        val asciiDigits = buildString(trimmed.length) {
            for (ch in trimmed) {
                when (ch) {
                    in '0'..'9' -> append(ch)
                    in '\u0660'..'\u0669' -> append(('0'.code + (ch.code - '\u0660'.code)).toChar())
                    in '\u06F0'..'\u06F9' -> append(('0'.code + (ch.code - '\u06F0'.code)).toChar())
                }
            }
        }
        val directMapped = ContactMap.getPhone(context, trimmed, normalizedSim)
            ?: asciiDigits.takeIf { it.isNotBlank() }?.let { ContactMap.getPhone(context, it, normalizedSim) }
        if (!directMapped.isNullOrBlank()) {
            val resolved = normalizePhone(directMapped)
            if (resolved.length >= 7) {
                return resolved to (asciiDigits.ifBlank { trimmed })
            }
        }
        return normalizePhone(trimmed) to null
    }

    fun formatElapsedArabic(delayMillis: Long): String {
        val totalMinutes = (delayMillis.coerceAtLeast(0L) / 60_000L)
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        return when {
            totalMinutes < 1L -> "أقل من دقيقة"
            hours == 0L -> "$minutes دقيقة"
            hours == 1L && minutes == 0L -> "ساعة واحدة"
            hours == 1L -> "ساعة و $minutes دقيقة"
            hours == 2L && minutes == 0L -> "ساعتان"
            hours == 2L -> "ساعتان و $minutes دقيقة"
            minutes == 0L -> "$hours ساعات"
            else -> "$hours ساعات و $minutes دقيقة"
        }
    }

    fun formatTimestamp(millis: Long): String {
        if (millis <= 0L) return "—"
        return SimpleDateFormat("yyyy-MM-dd hh:mm a", Locale.US).format(Date(millis))
    }

    fun manualDispatches(context: Context): List<DelayedManualDispatch> = lock.withLock {
        readState(context.applicationContext).dispatches.sortedByDescending { it.dispatchedAtMillis }
    }

    fun alerts(context: Context): List<DelayedTransferAlert> = lock.withLock {
        readState(context.applicationContext).alerts.sortedByDescending { it.receivedAtMillis }
    }

    fun pendingAlerts(context: Context): List<DelayedTransferAlert> = lock.withLock {
        readState(context.applicationContext).alerts
            .filter { it.decision == DelayedAlertDecision.PENDING_DECISION }
            .sortedByDescending { it.receivedAtMillis }
    }

    fun activeGuardsCount(context: Context, nowMillis: Long = System.currentTimeMillis()): Int = lock.withLock {
        readState(context.applicationContext).dispatches.count { it.isGuardActive(nowMillis) }
    }

    fun pendingAlertsCount(context: Context): Int = lock.withLock {
        readState(context.applicationContext).alerts.count { it.decision == DelayedAlertDecision.PENDING_DECISION }
    }

    /**
     * Step 1: Immediate Manual Card Dispatch when a wallet notification is delayed.
     *
     * Validates permission, SIM route, and stock BEFORE drawing from [CardStore.takeFirstCard].
     * Atomically removes the card from stock, records it in global allocation ledger, saves the
     * active delayed-notification guard, and dispatches the SMS immediately.
     */
    fun dispatchManualCard(
        context: Context,
        rawPhone: String,
        amount: Int,
        sim: Int,
        note: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ): DelayedActionOutcome {
        val app = context.applicationContext
        val normalizedSim = SimRouting.normalizeSim(sim)
        val (phone, matchedAlternate) = resolvePhoneOrAlternate(app, rawPhone, normalizedSim)
        if (phone.length < 7) {
            return DelayedActionOutcome(false, "أدخل رقم جوال مشترك صحيح أو رقم بديل مسجّل")
        }
        if (amount <= 0) {
            return DelayedActionOutcome(false, "اختر فئة كرت صحيحة")
        }
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            return DelayedActionOutcome(false, "صلاحية إرسال الرسائل SMS غير ممنوحة")
        }

        val route = SimRouting.resolveForSending(app, normalizedSim, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        if (!route.isValid) {
            return DelayedActionOutcome(
                false,
                route.errorMessage ?: "تعذر تحديد ${SimRouting.label(normalizedSim)} للإرسال"
            )
        }

        CardStore.initializeFiles(app)
        val card = CardStore.takeFirstCard(app, amount, route.sim)
            ?: return DelayedActionOutcome(
                false,
                "لا يوجد كرت متوفر في مخزون فئة $amount ريال (${SimRouting.label(route.sim)})"
            )

        val dispatchId = "DM-$nowMillis-${System.nanoTime().toString().takeLast(5)}"
        val altPrefix = if (!matchedAlternate.isNullOrBlank()) "الرقم البديل: $matchedAlternate" else ""
        val cleanNote = listOf(altPrefix, note.trim()).filter { it.isNotBlank() }.joinToString(" • ").take(120)
        val opId = OperationLog.start(
            context = app,
            amount = amount,
            phone = phone,
            card = card,
            queueId = "delayed_manual:$dispatchId",
            sim = route.sim
        )

        val record = DelayedManualDispatch(
            id = dispatchId,
            phone = phone,
            amount = amount,
            sim = route.sim,
            card = card,
            dispatchedAtMillis = nowMillis,
            note = cleanNote,
            sendStatus = DelayedSendStatus.SENDING,
            guardStatus = DelayedGuardStatus.ACTIVE,
            operationLogId = opId
        )

        lock.withLock {
            val state = readState(app)
            val nextDispatches = (listOf(record) + state.dispatches).take(MAX_STORED_DISPATCHES)
            writeState(app, state.copy(dispatches = nextDispatches))
        }

        val sendResult = DelayedTransferSmsSender.sendCard(
            context = app,
            phone = phone,
            card = card,
            amount = amount,
            sim = route.sim,
            subscriptionId = route.subscriptionId,
            recordType = DelayedTransferSentReceiver.TYPE_MANUAL,
            recordId = dispatchId
        )

        return if (sendResult.success) {
            Log.i(TAG, "Delayed-transfer manual card submitted: id=$dispatchId phone=$phone amount=$amount card=$card")
            DelayedActionOutcome(
                success = true,
                message = "تم سحب الكرت ($card) وإرساله إلى $phone وتفعيل حماية الإشعار المتأخر",
                card = card,
                recordId = dispatchId
            )
        } else {
            val err = sendResult.error.ifBlank { "تعذر إرسال الرسالة" }
            finishManualDispatchDelivery(
                context = app,
                dispatchId = dispatchId,
                success = false,
                errorReason = "$err • الكرت ($card) مجمّد في دفتر التخصيص لمنع التكرار"
            )
            DelayedActionOutcome(
                success = false,
                message = "تعذر إرسال SMS ($err)؛ تم تجميد الكرت ($card) في دفتر التخصيص لمنع صرفه مرتين",
                card = card,
                recordId = dispatchId
            )
        }
    }

    /**
     * Step 2: Intercepts a delayed incoming wallet notification ONLY if this subscriber already
     * has an ACTIVE manual dispatch guard in «الحوالات المتأخرة».
     *
     * CRITICAL ISOLATION CONTRACT:
     * - Returns false immediately with ZERO writes/side-effects when no active guard matches [phone].
     * - Returns true ONLY when intercepted; NEVER sends any card automatically, saves the alert
     *   in «الحوالات المتأخرة», triggers reactive UI popup, and posts an immediate high-priority
     *   background system notification (works even with screen off / app closed).
     */
    fun interceptIfGuarded(
        context: Context,
        phone: String,
        amount: Int,
        sim: Int,
        subscriptionId: Int,
        senderLabel: String,
        rawBody: String,
        fingerprint: String,
        receivedAtMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val app = context.applicationContext
        val normalizedPhone = normalizePhone(phone)
        if (normalizedPhone.length < 7) return false
        val normalizedSim = SimRouting.normalizeSim(sim)
        val effectiveReceivedAt = if (receivedAtMillis > 0L) receivedAtMillis else System.currentTimeMillis()
        val nowMillis = System.currentTimeMillis()

        var createdAlert: DelayedTransferAlert? = null
        val intercepted = lock.withLock {
            val state = readState(app)
            // Fast path: if this exact delayed SMS was already recorded in this module, consume idempotently!
            if (fingerprint.isNotBlank() && state.alerts.any { it.fingerprint == fingerprint }) {
                Log.i(TAG, "Duplicate delayed transfer SMS ignored idempotently: $fingerprint")
                return@withLock true
            }

            // Look for an ACTIVE manual guard for this subscriber (ignoring any dispatch already resolved).
            val resolvedDispatchIds = state.alerts
                .filter { it.decision != DelayedAlertDecision.PENDING_DECISION && it.manualDispatchId.isNotBlank() }
                .map { it.manualDispatchId }
                .toSet()
            val activeForPhone = state.dispatches
                .filter {
                    normalizePhone(it.phone) == normalizedPhone &&
                        it.isGuardActive(nowMillis) &&
                        it.id !in resolvedDispatchIds
                }
                .sortedByDescending { it.dispatchedAtMillis }
            if (activeForPhone.isEmpty()) {
                return@withLock false
            }

            val matchedManual = activeForPhone.firstOrNull { it.amount == amount } ?: activeForPhone.first()
            val alertId = "DA-$nowMillis-${System.nanoTime().toString().takeLast(5)}"
            val alert = DelayedTransferAlert(
                id = alertId,
                manualDispatchId = matchedManual.id,
                phone = normalizedPhone,
                amount = amount.coerceAtLeast(0),
                sim = normalizedSim,
                subscriptionId = subscriptionId,
                senderLabel = senderLabel.trim().ifBlank { "إشعار محفظة" },
                rawBody = rawBody.trim().take(500),
                fingerprint = fingerprint,
                receivedAtMillis = maxOf(effectiveReceivedAt, matchedManual.dispatchedAtMillis),
                manualDispatchedAtMillis = matchedManual.dispatchedAtMillis,
                manualCard = matchedManual.card,
                manualAmount = matchedManual.amount,
                decision = DelayedAlertDecision.PENDING_DECISION
            )

            val nextAlerts = (listOf(alert) + state.alerts).take(MAX_STORED_ALERTS)
            writeState(app, state.copy(alerts = nextAlerts))
            createdAlert = alert
            true
        }

        createdAlert?.let { alert ->
            Log.w(
                TAG,
                "INTERCEPTED delayed wallet notification for $normalizedPhone (amount=$amount, manualCard=${alert.manualCard}); auto-dispense blocked!"
            )
            // Post high-priority system notification immediately (works in background & screen off).
            DelayedTransferNotification.notifyAlert(app, alert)
        }
        return intercepted
    }

    /**
     * Step 3A: Operator chooses «رفض إرسال كرت ثاني».
     * Marks the alert REJECTED, closes the matched manual guard as MATCHED_REJECTED (so future
     * normal transfers from this subscriber resume automatically), and dismisses the notification.
     */
    fun rejectAlert(
        context: Context,
        alertId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): DelayedActionOutcome {
        val app = context.applicationContext
        val updated = lock.withLock {
            val state = readState(app)
            val target = state.alerts.firstOrNull { it.id == alertId }
                ?: return@withLock null
            val normalizedTargetPhone = normalizePhone(target.phone)
            val nextAlerts = if (target.decision == DelayedAlertDecision.PENDING_DECISION) {
                state.alerts.map { a ->
                    if (a.id == alertId) {
                        a.copy(
                            decision = DelayedAlertDecision.REJECTED,
                            decidedAtMillis = nowMillis,
                            decisionNote = "تم رفض إرسال كرت ثاني وحسم الحوالة المتأخرة (تعود التحويلات الجديدة للصرف التلقائي)"
                        )
                    } else a
                }
            } else {
                state.alerts
            }
            // Close the matched manual guard AND any other active manual guards for this subscriber
            // so all subsequent NEW transfers immediately resume automatic card dispensing.
            val nextDispatches = state.dispatches.map { d ->
                val isSameSubscriber = normalizedTargetPhone.isNotBlank() &&
                    normalizePhone(d.phone) == normalizedTargetPhone
                if (d.guardStatus == DelayedGuardStatus.ACTIVE &&
                    (d.id == target.manualDispatchId || isSameSubscriber)
                ) {
                    d.copy(
                        guardStatus = if (d.id == target.manualDispatchId) {
                            DelayedGuardStatus.MATCHED_REJECTED
                        } else {
                            DelayedGuardStatus.CLOSED
                        }
                    )
                } else d
            }
            if (nextAlerts != state.alerts || nextDispatches != state.dispatches) {
                writeState(app, LedgerState(dispatches = nextDispatches, alerts = nextAlerts))
            }
            target
        } ?: return DelayedActionOutcome(false, "لم يتم العثور على التنبيه")

        DelayedTransferNotification.cancel(app, updated.id)
        Log.i(TAG, "Delayed alert rejected by operator: id=${updated.id} phone=${updated.phone}")
        return DelayedActionOutcome(
            success = true,
            message = "تم رفض إرسال كرت ثاني للرقم ${updated.phone} وإغلاق الإشعار المتأخر",
            recordId = updated.id
        )
    }

    /**
     * Step 3B: Operator explicitly chooses «سماح» after verifying this is a separate NEW transfer.
     * Draws a fresh card atomically from [CardStore.takeFirstCard] and dispatches it via SMS.
     * Never double-sends if already decided or currently sending.
     */
    fun allowSecondCard(
        context: Context,
        alertId: String,
        overrideSim: Int? = null,
        overrideCategory: Int? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): DelayedActionOutcome {
        val app = context.applicationContext
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            return DelayedActionOutcome(false, "صلاحية إرسال الرسائل SMS غير ممنوحة")
        }

        val alertSnapshot = lock.withLock {
            readState(app).alerts.firstOrNull { it.id == alertId }
        } ?: return DelayedActionOutcome(false, "لم يتم العثور على التنبيه")

        if (alertSnapshot.decision != DelayedAlertDecision.PENDING_DECISION) {
            return DelayedActionOutcome(false, "تم اتخاذ قرار مسبقاً لهذا التنبيه (${alertSnapshot.decision.arabicLabel})")
        }

        val targetSim = SimRouting.normalizeSim(overrideSim ?: alertSnapshot.sim)
        val targetAmount = (overrideCategory ?: alertSnapshot.amount).takeIf { it > 0 }
            ?: return DelayedActionOutcome(false, "مبلغ الحوالة لا يطابق فئة كرت صالحة")
        val route = SimRouting.resolveForSending(app, targetSim, alertSnapshot.subscriptionId)
        if (!route.isValid) {
            return DelayedActionOutcome(
                false,
                route.errorMessage ?: "تعذر تحديد ${SimRouting.label(targetSim)} للإرسال"
            )
        }

        CardStore.initializeFiles(app)
        var drawnCard = ""
        var opId = ""
        val reserved = lock.withLock {
            val state = readState(app)
            val current = state.alerts.firstOrNull { it.id == alertId } ?: return@withLock false
            if (current.decision != DelayedAlertDecision.PENDING_DECISION) return@withLock false
            val card = CardStore.takeFirstCard(app, targetAmount, route.sim) ?: return@withLock false
            drawnCard = card
            opId = OperationLog.start(
                context = app,
                amount = targetAmount,
                phone = current.phone,
                card = card,
                queueId = "delayed_allow:$alertId",
                sim = route.sim
            )
            val normalizedCurrentPhone = normalizePhone(current.phone)
            val nextAlerts = state.alerts.map { a ->
                if (a.id == alertId) {
                    a.copy(
                        sim = route.sim,
                        amount = targetAmount,
                        decision = DelayedAlertDecision.ALLOWED_SENDING,
                        decidedAtMillis = nowMillis,
                        secondCard = card,
                        secondOperationLogId = opId,
                        decisionNote = "سمح المشغّل بصرف كرت لحوالة جديدة منفصلة وتم إغلاق الحماية • جاري الإرسال"
                    )
                } else a
            }
            // Immediately close the matched manual guard AND any other active manual guards for
            // this subscriber so future NEW transfers automatically dispense without blocking.
            val nextDispatches = state.dispatches.map { d ->
                val isSameSubscriber = normalizedCurrentPhone.isNotBlank() &&
                    normalizePhone(d.phone) == normalizedCurrentPhone
                if (d.guardStatus == DelayedGuardStatus.ACTIVE &&
                    (d.id == current.manualDispatchId || isSameSubscriber)
                ) {
                    d.copy(
                        guardStatus = if (d.id == current.manualDispatchId) {
                            DelayedGuardStatus.MATCHED_ALLOWED
                        } else {
                            DelayedGuardStatus.CLOSED
                        }
                    )
                } else d
            }
            writeState(app, LedgerState(dispatches = nextDispatches, alerts = nextAlerts))
            true
        }

        if (!reserved) {
            return if (drawnCard.isBlank()) {
                DelayedActionOutcome(
                    false,
                    "لا يوجد كرت متوفر في مخزون فئة $targetAmount ريال (${SimRouting.label(route.sim)})"
                )
            } else {
                DelayedActionOutcome(false, "تم معالجة هذا التنبيه بالفعل")
            }
        }

        DelayedTransferNotification.cancel(app, alertId)

        val sendResult = DelayedTransferSmsSender.sendCard(
            context = app,
            phone = alertSnapshot.phone,
            card = drawnCard,
            amount = targetAmount,
            sim = route.sim,
            subscriptionId = route.subscriptionId,
            recordType = DelayedTransferSentReceiver.TYPE_ALLOWED_ALERT,
            recordId = alertId
        )

        return if (sendResult.success) {
            Log.i(TAG, "Delayed alert ALLOWED by operator: id=$alertId phone=${alertSnapshot.phone} card=$drawnCard")
            DelayedActionOutcome(
                success = true,
                message = "تم السماح وإرسال كرت ($drawnCard) فئة $targetAmount ريال إلى ${alertSnapshot.phone}",
                card = drawnCard,
                recordId = alertId
            )
        } else {
            val err = sendResult.error.ifBlank { "تعذر إرسال الرسالة" }
            finishAllowedAlertDelivery(
                context = app,
                alertId = alertId,
                success = false,
                errorReason = "$err • الكرت ($drawnCard) مجمّد في دفتر التخصيص لمنع التكرار"
            )
            DelayedActionOutcome(
                success = false,
                message = "تعذر إرسال SMS ($err)؛ تم تجميد الكرت ($drawnCard) في دفتر التخصيص لمنع صرفه مرتين",
                card = drawnCard,
                recordId = alertId
            )
        }
    }

    /** Manually closes an active guard in «الحوالات المتأخرة» if the operator no longer expects a delayed SMS. */
    fun closeManualGuard(context: Context, dispatchId: String): Boolean {
        val app = context.applicationContext
        return lock.withLock {
            val state = readState(app)
            if (state.dispatches.none { it.id == dispatchId && it.guardStatus == DelayedGuardStatus.ACTIVE }) {
                return@withLock false
            }
            val next = state.dispatches.map { d ->
                if (d.id == dispatchId) d.copy(guardStatus = DelayedGuardStatus.CLOSED) else d
            }
            writeState(app, state.copy(dispatches = next))
            true
        }
    }

    /** Called by [DelayedTransferSentReceiver] once Telephony reports SMS delivery status for a manual dispatch. */
    fun finishManualDispatchDelivery(
        context: Context,
        dispatchId: String,
        success: Boolean,
        errorReason: String = ""
    ) {
        val app = context.applicationContext
        var notifyLowInfo: Pair<Int, Int>? = null
        lock.withLock {
            val state = readState(app)
            val record = state.dispatches.firstOrNull { it.id == dispatchId } ?: return
            if (record.sendStatus != DelayedSendStatus.SENDING) return

            if (success) {
                if (record.card.isNotBlank()) {
                    CardStore.recordSale(app, record.amount, record.phone, record.card, record.sim)
                    SaleCounter.recordConfirmed(app, record.phone)
                    notifyLowInfo = record.amount to record.sim
                }
                if (record.operationLogId.isNotBlank()) {
                    OperationLog.finish(
                        app,
                        record.operationLogId,
                        true,
                        "صرف يدوي فوري (الحوالات المتأخرة) • حماية الإشعار المتأخر مفعّلة"
                    )
                }
            } else {
                val reason = errorReason.ifBlank { "فشل تأكيد إرسال SMS • الكرت (${record.card}) مجمّد في دفتر التخصيص لمنع التكرار" }
                if (record.operationLogId.isNotBlank()) {
                    OperationLog.finish(app, record.operationLogId, false, "صرف يدوي (الحوالات المتأخرة): $reason")
                }
            }

            val nextDispatches = state.dispatches.map { d ->
                if (d.id == dispatchId) {
                    d.copy(
                        sendStatus = if (success) DelayedSendStatus.SENT else DelayedSendStatus.FAILED
                    )
                } else d
            }
            writeState(app, state.copy(dispatches = nextDispatches))
        }
        notifyLowInfo?.let { (cat, sim) ->
            StockNotification.notifyIfLow(app, cat, CardStore.count(app, cat, sim), sim)
        }
    }

    /** Called by [DelayedTransferSentReceiver] once Telephony reports SMS delivery status for an allowed second card. */
    fun finishAllowedAlertDelivery(
        context: Context,
        alertId: String,
        success: Boolean,
        errorReason: String = ""
    ) {
        val app = context.applicationContext
        var notifyLowInfo: Pair<Int, Int>? = null
        lock.withLock {
            val state = readState(app)
            val alert = state.alerts.firstOrNull { it.id == alertId } ?: return
            if (alert.decision != DelayedAlertDecision.ALLOWED_SENDING) return

            if (success) {
                if (alert.secondCard.isNotBlank()) {
                    CardStore.recordSale(app, alert.amount, alert.phone, alert.secondCard, alert.sim)
                    SaleCounter.recordConfirmed(app, alert.phone)
                    notifyLowInfo = alert.amount to alert.sim
                }
                if (alert.secondOperationLogId.isNotBlank()) {
                    OperationLog.finish(
                        app,
                        alert.secondOperationLogId,
                        true,
                        "سماح يدوي لحوالة جديدة منفصلة (الحوالات المتأخرة)"
                    )
                }
            } else {
                val reason = errorReason.ifBlank { "فشل تأكيد إرسال SMS • الكرت (${alert.secondCard}) مجمّد في دفتر التخصيص" }
                if (alert.secondOperationLogId.isNotBlank()) {
                    OperationLog.finish(app, alert.secondOperationLogId, false, "حوالة متأخرة (سماح): $reason")
                }
            }

            val nextAlerts = state.alerts.map { a ->
                if (a.id == alertId) {
                    a.copy(
                        decision = if (success) DelayedAlertDecision.ALLOWED_SENT else DelayedAlertDecision.ALLOWED_FAILED,
                        decisionNote = if (success) {
                            "تم السماح وصرف كرت (${a.secondCard}) لحوالة جديدة منفصلة"
                        } else {
                            errorReason.ifBlank { "فشل تأكيد الإرسال؛ الكرت (${a.secondCard}) مجمّد في دفتر التخصيص" }
                        }
                    )
                } else a
            }
            writeState(app, state.copy(alerts = nextAlerts))
        }
        notifyLowInfo?.let { (cat, sim) ->
            StockNotification.notifyIfLow(app, cat, CardStore.count(app, cat, sim), sim)
        }
    }

    private fun dataFile(context: Context): File =
        File(context.applicationContext.filesDir, StorageConstants.DELAYED_TRANSFERS_FILE)

    private fun readState(context: Context): LedgerState {
        val f = dataFile(context)
        if (!f.exists()) return LedgerState()
        return try {
            val raw = f.readText(Charsets.UTF_8)
            if (raw.isBlank()) return LedgerState()
            val root = JSONObject(raw)
            val dArr = root.optJSONArray("dispatches") ?: JSONArray()
            val aArr = root.optJSONArray("alerts") ?: JSONArray()
            val dispatches = (0 until dArr.length()).mapNotNull { i ->
                dArr.optJSONObject(i)?.let(::parseDispatch)
            }
            val alerts = (0 until aArr.length()).mapNotNull { i ->
                aArr.optJSONObject(i)?.let(::parseAlert)
            }
            // Auto-reconcile any guard whose alert was already resolved (including older guards
            // for the same subscriber created before that decision was made in an earlier build).
            val resolvedAlerts = alerts.filter { it.decision != DelayedAlertDecision.PENDING_DECISION }
            val resolvedByDispatchId = resolvedAlerts
                .filter { it.manualDispatchId.isNotBlank() }
                .associateBy { it.manualDispatchId }
            val latestResolvedCutoffByPhone = HashMap<String, Long>()
            resolvedAlerts.forEach { a ->
                val p = normalizePhone(a.phone)
                if (p.isNotBlank()) {
                    val cutoff = maxOf(a.decidedAtMillis, a.receivedAtMillis)
                    val prev = latestResolvedCutoffByPhone[p] ?: 0L
                    if (cutoff > prev) latestResolvedCutoffByPhone[p] = cutoff
                }
            }
            val reconciledDispatches = dispatches.map { d ->
                if (d.guardStatus == DelayedGuardStatus.ACTIVE) {
                    val resolvedAlert = resolvedByDispatchId[d.id]
                    val phoneCutoff = latestResolvedCutoffByPhone[normalizePhone(d.phone)] ?: 0L
                    when {
                        resolvedAlert != null -> d.copy(
                            guardStatus = if (resolvedAlert.decision == DelayedAlertDecision.REJECTED) {
                                DelayedGuardStatus.MATCHED_REJECTED
                            } else {
                                DelayedGuardStatus.MATCHED_ALLOWED
                            }
                        )
                        phoneCutoff > 0L && d.dispatchedAtMillis <= phoneCutoff -> d.copy(
                            guardStatus = DelayedGuardStatus.CLOSED
                        )
                        else -> d
                    }
                } else d
            }
            LedgerState(dispatches = reconciledDispatches, alerts = alerts)
        } catch (e: Exception) {
            Log.e(TAG, "Failed reading delayed transfers ledger", e)
            LedgerState()
        }
    }

    private fun writeState(context: Context, state: LedgerState) {
        val f = dataFile(context)
        f.parentFile?.mkdirs()
        val dArr = JSONArray()
        state.dispatches.forEach { dArr.put(serializeDispatch(it)) }
        val aArr = JSONArray()
        state.alerts.forEach { aArr.put(serializeAlert(it)) }
        val root = JSONObject()
            .put("version", 1)
            .put("dispatches", dArr)
            .put("alerts", aArr)
        val tmp = File(f.parentFile, "${f.name}.tmp")
        tmp.writeText(root.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(f)) {
            f.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
            tmp.delete()
        }
        notifyChanged()
    }

    private fun parseDispatch(obj: JSONObject): DelayedManualDispatch? {
        val id = obj.optString("id").trim()
        val phone = obj.optString("phone").trim()
        val amount = obj.optInt("amount", 0)
        if (id.isBlank() || phone.isBlank() || amount <= 0) return null
        return DelayedManualDispatch(
            id = id,
            phone = phone,
            amount = amount,
            sim = SimRouting.normalizeSim(obj.optInt("sim", SimRouting.SIM1)),
            card = obj.optString("card"),
            dispatchedAtMillis = obj.optLong("dispatchedAtMillis", 0L),
            note = obj.optString("note"),
            sendStatus = DelayedSendStatus.fromKey(obj.optString("sendStatus")),
            guardStatus = DelayedGuardStatus.fromKey(obj.optString("guardStatus")),
            operationLogId = obj.optString("operationLogId")
        )
    }

    private fun serializeDispatch(d: DelayedManualDispatch): JSONObject = JSONObject()
        .put("id", d.id)
        .put("phone", d.phone)
        .put("amount", d.amount)
        .put("sim", d.sim)
        .put("card", d.card)
        .put("dispatchedAtMillis", d.dispatchedAtMillis)
        .put("note", d.note)
        .put("sendStatus", d.sendStatus.storageKey)
        .put("guardStatus", d.guardStatus.storageKey)
        .put("operationLogId", d.operationLogId)

    private fun parseAlert(obj: JSONObject): DelayedTransferAlert? {
        val id = obj.optString("id").trim()
        val phone = obj.optString("phone").trim()
        if (id.isBlank() || phone.isBlank()) return null
        return DelayedTransferAlert(
            id = id,
            manualDispatchId = obj.optString("manualDispatchId"),
            phone = phone,
            amount = obj.optInt("amount", 0),
            sim = SimRouting.normalizeSim(obj.optInt("sim", SimRouting.SIM1)),
            subscriptionId = obj.optInt("subscriptionId", SubscriptionManager.INVALID_SUBSCRIPTION_ID),
            senderLabel = obj.optString("senderLabel"),
            rawBody = obj.optString("rawBody"),
            fingerprint = obj.optString("fingerprint"),
            receivedAtMillis = obj.optLong("receivedAtMillis", 0L),
            manualDispatchedAtMillis = obj.optLong("manualDispatchedAtMillis", 0L),
            manualCard = obj.optString("manualCard"),
            manualAmount = obj.optInt("manualAmount", 0),
            decision = DelayedAlertDecision.fromKey(obj.optString("decision")),
            decidedAtMillis = obj.optLong("decidedAtMillis", 0L),
            secondCard = obj.optString("secondCard"),
            secondOperationLogId = obj.optString("secondOperationLogId"),
            decisionNote = obj.optString("decisionNote")
        )
    }

    private fun serializeAlert(a: DelayedTransferAlert): JSONObject = JSONObject()
        .put("id", a.id)
        .put("manualDispatchId", a.manualDispatchId)
        .put("phone", a.phone)
        .put("amount", a.amount)
        .put("sim", a.sim)
        .put("subscriptionId", a.subscriptionId)
        .put("senderLabel", a.senderLabel)
        .put("rawBody", a.rawBody)
        .put("fingerprint", a.fingerprint)
        .put("receivedAtMillis", a.receivedAtMillis)
        .put("manualDispatchedAtMillis", a.manualDispatchedAtMillis)
        .put("manualCard", a.manualCard)
        .put("manualAmount", a.manualAmount)
        .put("decision", a.decision.storageKey)
        .put("decidedAtMillis", a.decidedAtMillis)
        .put("secondCard", a.secondCard)
        .put("secondOperationLogId", a.secondOperationLogId)
        .put("decisionNote", a.decisionNote)
}
