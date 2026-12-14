package ye.alkamel.cardsender

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.telephony.SubscriptionManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

enum class ContestQuestionStatus(val storageKey: String, val labelAr: String) {
    SCHEDULED("SCHEDULED", "مجدول"),
    ACTIVE("ACTIVE", "نشط"),
    ENDED("ENDED", "منتهي"),
    SETTLED("SETTLED", "تم الفرز والصرف");

    companion object {
        fun fromKey(raw: String?): ContestQuestionStatus =
            entries.firstOrNull { it.storageKey.equals(raw, ignoreCase = true) } ?: ACTIVE
    }
}

enum class ContestOutOfWindowReason(val storageKey: String, val labelAr: String) {
    BEFORE_START("BEFORE_START", "قبل بدء وقت السؤال"),
    AFTER_END("AFTER_END", "بعد انتهاء وقت السؤال"),
    NO_ACTIVE_QUESTION("NO_ACTIVE_QUESTION", "لا يوجد سؤال نشط");

    companion object {
        fun fromKey(raw: String?): ContestOutOfWindowReason =
            entries.firstOrNull { it.storageKey.equals(raw, ignoreCase = true) } ?: NO_ACTIVE_QUESTION
    }
}

data class ContestOutOfWindowEntry(
    val id: String,
    val phone: String,
    val rawMessage: String,
    val parsedAnswer: String,
    val receivedAtMillis: Long,
    val reason: ContestOutOfWindowReason,
    val nearestQuestionId: String = "",
    val nearestQuestionText: String = "",
    val note: String = ""
) {
    fun formattedReceivedTime(): String = ContestManager.formatTimestamp(receivedAtMillis)
}

enum class ContestEntryStatus(val storageKey: String, val labelAr: String) {
    WAITING_EVALUATION("WAITING_EVALUATION", "الإجابة الأولى المعتمدة • بانتظار الفرز"),
    REJECTED_INELIGIBLE("REJECTED_INELIGIBLE", "غير مؤهل (أقل من 10 كروت)"),
    WRONG_ANSWER("WRONG_ANSWER", "الإجابة الأولى خاطئة"),
    DUPLICATE_IGNORED("DUPLICATE_IGNORED", "إجابة لاحقة/مكررة • غير معتمدة"),
    WINNER_ALREADY_AWARDED_TODAY("WINNER_ALREADY_AWARDED_TODAY", "فائز سابق اليوم - لا يُصرف كرت إضافي"),
    WINNER_SENDING("WINNER_SENDING", "فائز • جاري إرسال الجائزة"),
    WINNER_AWARDED("WINNER_AWARDED", "فائز • تم صرف الجائزة"),
    WINNER_NO_STOCK("WINNER_NO_STOCK", "فائز • لا يوجد مخزون متاح"),
    WINNER_SEND_FAILED("WINNER_SEND_FAILED", "فائز • تعذر إرسال SMS");

    companion object {
        fun fromKey(raw: String?): ContestEntryStatus =
            entries.firstOrNull { it.storageKey.equals(raw, ignoreCase = true) } ?: WAITING_EVALUATION
    }
}

data class ContestEntry(
    val id: String,
    val questionId: String,
    val phone: String,
    val rawMessage: String,
    val parsedAnswer: String,
    val purchaseCountAtEntry: Int,
    val eligible: Boolean,
    val sim: Int,
    val subscriptionId: Int,
    val receivedAtMillis: Long,
    val status: ContestEntryStatus,
    val prizeCard: String = "",
    val prizeSim: Int = SimRouting.SIM1,
    val awardedAtMillis: Long = 0L,
    val operationLogId: String = "",
    val note: String = ""
) {
    val isDuplicateIgnored: Boolean
        get() = status == ContestEntryStatus.DUPLICATE_IGNORED

    val isAlreadyAwardedToday: Boolean
        get() = status == ContestEntryStatus.WINNER_ALREADY_AWARDED_TODAY

    val isPrimaryAccepted: Boolean
        get() = eligible && !isDuplicateIgnored

    val isWinner: Boolean
        get() = status == ContestEntryStatus.WINNER_SENDING ||
            status == ContestEntryStatus.WINNER_AWARDED ||
            status == ContestEntryStatus.WINNER_NO_STOCK ||
            status == ContestEntryStatus.WINNER_SEND_FAILED

    fun formattedReceivedTime(): String = ContestManager.formatTimestamp(receivedAtMillis)
    fun formattedAwardedTime(): String = if (awardedAtMillis > 0L) ContestManager.formatTimestamp(awardedAtMillis) else ""
}

data class ContestQuestion(
    val id: String,
    val questionText: String,
    val correctAnswer: String,
    val prizeCategory: Int,
    val sim: Int = SimRouting.SIM1,
    val durationMinutes: Int,
    val createdAtMillis: Long,
    val endsAtMillis: Long,
    val status: ContestQuestionStatus = ContestQuestionStatus.ACTIVE,
    val settledAtMillis: Long = 0L,
    val entries: List<ContestEntry> = emptyList(),
    val startsAtMillis: Long = createdAtMillis,
    val isScheduledMode: Boolean = false,
    val groupId: String = "",
    val groupName: String = "",
    val groupItemId: String = "",
    val startNotificationSent: Boolean = false
) {
    val acceptedCount: Int get() = entries.count { it.eligible && !it.isDuplicateIgnored }
    val rejectedIneligibleCount: Int get() = entries.count { !it.eligible && !it.isDuplicateIgnored }
    val duplicateIgnoredCount: Int get() = entries.count { it.isDuplicateIgnored }
    val alreadyAwardedTodayCount: Int get() = entries.count { it.isAlreadyAwardedToday }
    val winnersCount: Int get() = entries.count { it.isWinner }
    val awardedCount: Int get() = entries.count { it.status == ContestEntryStatus.WINNER_AWARDED }
    val pendingPrizeCount: Int
        get() = entries.count {
            it.status == ContestEntryStatus.WINNER_SENDING ||
                it.status == ContestEntryStatus.WINNER_NO_STOCK ||
                it.status == ContestEntryStatus.WINNER_SEND_FAILED
        }

    fun isCurrentlyAcceptingAnswers(nowMillis: Long = System.currentTimeMillis()): Boolean =
        status == ContestQuestionStatus.ACTIVE && nowMillis >= startsAtMillis && nowMillis < endsAtMillis

    fun startsInMillis(nowMillis: Long = System.currentTimeMillis()): Long =
        if (status == ContestQuestionStatus.SCHEDULED) (startsAtMillis - nowMillis).coerceAtLeast(0L) else 0L

    fun remainingMillis(nowMillis: Long = System.currentTimeMillis()): Long =
        if (status == ContestQuestionStatus.ACTIVE) (endsAtMillis - nowMillis).coerceAtLeast(0L) else 0L

    fun formattedCreatedTime(): String = ContestManager.formatTimestamp(createdAtMillis)
    fun formattedStartsTime(): String = ContestManager.formatTimestamp(startsAtMillis)
    fun formattedEndsTime(): String = ContestManager.formatTimestamp(endsAtMillis)
    fun formattedSettledTime(): String = if (settledAtMillis > 0L) ContestManager.formatTimestamp(settledAtMillis) else ""
}

data class ContestEntryResult(
    val handled: Boolean,
    val accepted: Boolean = false,
    val reason: String = "",
    val entryId: String? = null,
    val questionId: String = "",
    val outOfWindow: Boolean = false,
    val duplicateIgnored: Boolean = false
)

data class ContestSettlementSummary(
    val questionsEvaluated: Int = 0,
    val winnersFound: Int = 0,
    val prizesSubmitted: Int = 0,
    val outOfStockWinners: Int = 0,
    val failedSubmissions: Int = 0,
    val questionsActivated: Int = 0,
    val skippedAlreadyAwardedToday: Int = 0
)

/** Abstraction for sending contest prize SMS (swappable in Robolectric unit tests). */
interface ContestPrizeTransport {
    fun send(
        context: Context,
        phone: String,
        message: String,
        subscriptionId: Int,
        questionId: String,
        entryId: String
    ): CardSendResult
}

object DefaultContestPrizeTransport : ContestPrizeTransport {
    override fun send(
        context: Context,
        phone: String,
        message: String,
        subscriptionId: Int,
        questionId: String,
        entryId: String
    ): CardSendResult {
        return SmsDispatchEngine.submitTrackedSms(
            context = context,
            phone = phone,
            message = message,
            requestedSim = SimRouting.SIM1,
            providedSubscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
            trackingId = "contest:$entryId",
            attempt = 0
        ) { partIndex, partCount, _ ->
            Intent(context, ContestPrizeSentReceiver::class.java).apply {
                action = "${StorageConstants.ACTION_PREFIX}.CONTEST_PRIZE_SENT.$entryId.$partIndex"
                putExtra(ContestPrizeSentReceiver.EXTRA_QUESTION_ID, questionId)
                putExtra(ContestPrizeSentReceiver.EXTRA_ENTRY_ID, entryId)
                putExtra(ContestPrizeSentReceiver.EXTRA_PART_INDEX, partIndex)
                putExtra(ContestPrizeSentReceiver.EXTRA_PART_COUNT, partCount)
            }
        }
    }
}

object ContestPrizeSender {
    const val DEFAULT_PRIZE_SMS_TEMPLATE: String = StorageConstants.DEFAULT_CONTEST_PRIZE_SMS_TEMPLATE
    const val CARD_PLACEHOLDER: String = "[رقم_الكرت]"

    @Volatile
    var transport: ContestPrizeTransport = DefaultContestPrizeTransport

    /**
     * Builds the official contest prize SMS strictly matching:
     * «🎉 مبروك فوزك بمسابقة شبكة الكامل، رقم كرت الجائزة: [رقم_الكرت]»
     * without adding price or support number and preserving the 🎉 emoji intact
     * in a single UCS-2 SMS segment for standard card lengths (prefix is 52 UTF-16 code units).
     */
    fun buildPrizeMessage(context: Context, prizeCategory: Int, card: String, sim: Int): String {
        val cleanCard = card.trim()
        return DEFAULT_PRIZE_SMS_TEMPLATE.replace(CARD_PLACEHOLDER, cleanCard)
    }

    fun sendPrize(
        context: Context,
        phone: String,
        card: String,
        prizeCategory: Int,
        sim: Int,
        subscriptionId: Int,
        questionId: String,
        entryId: String
    ): CardSendResult {
        val route = SimRouting.resolveForSending(context, SimRouting.SIM1, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        if (!route.isValid) {
            return CardSendResult(false, route.errorMessage ?: "تعذر تحديد الشريحة 1 (SIM 1) لإرسال الجائزة")
        }
        val message = buildPrizeMessage(context, prizeCategory, card, route.sim)
        return transport.send(
            context = context,
            phone = phone,
            message = message,
            subscriptionId = route.subscriptionId,
            questionId = questionId,
            entryId = entryId
        )
    }
}

/**
 * Core engine for «المسابقة والجوائز» (Quiz & Prizes):
 * - Manual creation/editing of quiz questions with numeric correct answer, prize card category,
 *   SIM stock routing, and manual duration.
 * - Strict subscriber eligibility: >= 10 confirmed transfer/card purchases.
 * - Strict incoming SMS format: starts with Arabic letter «ج» followed by digits (e.g. «ج 1945»).
 * - One accepted entry per subscriber per question; held in waiting until manual duration expires.
 * - Automatic evaluation upon expiry (even with app UI closed) awarding a prize card from stock
 *   to EVERY qualified winner via SMS using the app's official card format.
 */
object ContestManager {
    private const val TAG = "AlKamelContest"
    const val REQUIRED_TRANSFER_PURCHASES = 10

    private val lock = ReentrantLock()
    private val _changes = MutableStateFlow(0L)
    val changes: StateFlow<Long> = _changes.asStateFlow()

    // Strictly starts with «ج» followed by optional separator and digits only (no trailing text).
    private val answerPattern = Regex("""^ج[\s:\-–—.]*(\d+)$""")

    private data class PlannedPrizeDispatch(
        val questionId: String,
        val questionText: String,
        val entryId: String,
        val phone: String,
        val prizeCategory: Int,
        val card: String,
        val sim: Int,
        val subscriptionId: Int,
        val operationLogId: String
    )

    fun notifyExternalChange() {
        _changes.update { it + 1L }
    }

    fun formatTimestamp(millis: Long): String {
        if (millis <= 0L) return ""
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(millis))
    }

    /** Local calendar day key (yyyy-MM-dd) used to enforce one prize per contestant per day. */
    fun localDayKey(millis: Long): String {
        if (millis <= 0L) return ""
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))
    }

    private fun hasConsumedDailyPrizeSlot(entry: ContestEntry): Boolean =
        entry.status == ContestEntryStatus.WINNER_AWARDED ||
            entry.status == ContestEntryStatus.WINNER_SENDING ||
            (entry.status == ContestEntryStatus.WINNER_SEND_FAILED && entry.prizeCard.isNotBlank())

    private fun prizeDayKeyForEntry(question: ContestQuestion, entry: ContestEntry): String {
        val ts = when {
            question.endsAtMillis > 0L -> question.endsAtMillis
            question.startsAtMillis > 0L -> question.startsAtMillis
            entry.receivedAtMillis > 0L -> entry.receivedAtMillis
            else -> entry.awardedAtMillis
        }
        return localDayKey(ts)
    }

    private fun buildDailyAwardedMap(allQuestions: List<ContestQuestion>): MutableMap<String, MutableMap<String, String>> {
        // dayKey -> (normalizedPhone -> winningQuestionId)
        val byDay = mutableMapOf<String, MutableMap<String, String>>()
        for (q in allQuestions) {
            for (e in q.entries) {
                if (!hasConsumedDailyPrizeSlot(e)) continue
                val dayKey = prizeDayKeyForEntry(q, e)
                if (dayKey.isBlank()) continue
                val normPhone = LoanManager.normalizePhone(e.phone)
                if (normPhone.isBlank()) continue
                val mapForDay = byDay.getOrPut(dayKey) { mutableMapOf() }
                mapForDay.putIfAbsent(normPhone, q.id)
            }
        }
        return byDay
    }

    /** Returns true if [rawPhone] (normalized) already received/locked a contest prize card on the day of [referenceMillis]. */
    fun hasWonPrizeOnDay(
        context: Context,
        rawPhone: String,
        referenceMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val normPhone = LoanManager.normalizePhone(rawPhone)
        val dayKey = localDayKey(referenceMillis)
        if (normPhone.isBlank() || dayKey.isBlank()) return false
        return lock.withLock {
            buildDailyAwardedMap(readAll(context))[dayKey]?.containsKey(normPhone) == true
        }
    }

    fun normalizeDigits(value: String): String = buildString(value.length) {
        value.forEach { ch ->
            append(
                when (ch) {
                    in '\u0660'..'\u0669' -> ('0'.code + (ch.code - '\u0660'.code)).toChar()
                    in '\u06F0'..'\u06F9' -> ('0'.code + (ch.code - '\u06F0'.code)).toChar()
                    else -> ch
                }
            )
        }
    }

    /**
     * Parses an incoming subscriber SMS for a contest answer.
     * Returns normalized ASCII digits ONLY if the trimmed message starts with «ج» followed by
     * digits (e.g. «ج 1945», «ج1945», «ج ١٩٤٥»). Returns null for numbers without «ج» or any non-numeric text.
     */
    fun parseContestAnswer(rawBody: String): String? {
        val normalized = normalizeDigits(rawBody)
            .replace("\u200F", "")
            .replace("\u200E", "")
            .trim()
        if (normalized.isEmpty()) return null
        val match = answerPattern.matchEntire(normalized) ?: return null
        val digits = match.groupValues.getOrNull(1)?.trim().orEmpty()
        return digits.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
    }

    /** Validates and normalizes an admin-entered numeric correct answer (digits only). */
    fun normalizeCorrectAnswer(rawAnswer: String): String? {
        val digits = normalizeDigits(rawAnswer).trim()
        if (digits.isEmpty() || !digits.all(Char::isDigit)) return null
        return digits
    }

    /**
     * Counts confirmed card purchases via transfers for [rawPhone] across all official app ledgers
     * (SaleCounter, CardStore confirmed sales archive, and confirmed Auto-Wallet transfer operations).
     */
    fun transferPurchaseCount(context: Context, rawPhone: String): Int {
        val app = context.applicationContext
        val phone = LoanManager.normalizePhone(rawPhone)
        if (phone.length != 9 || !phone.startsWith("7")) return 0

        val counterCount = runCatching { SaleCounter.count(app, phone) }.getOrDefault(0)
        val salesCount = runCatching {
            CardStore.sales(app).count { LoanManager.normalizePhone(it.phone) == phone }
        }.getOrDefault(0)
        val walletCount = runCatching {
            AutoWalletDb(app).use { db ->
                db.getOperations(limit = 5000).count { op ->
                    op.status == WalletOperationStatus.SUCCESS &&
                        op.cardCategory > 0 &&
                        op.cardNumber.isNotBlank() &&
                        LoanManager.normalizePhone(op.subscriberPhone) == phone
                }
            }
        }.getOrDefault(0)
        return maxOf(counterCount, salesCount, walletCount)
    }

    fun isEligibleSubscriber(context: Context, rawPhone: String): Boolean =
        transferPurchaseCount(context, rawPhone) >= REQUIRED_TRANSFER_PURCHASES

    fun questions(context: Context): List<ContestQuestion> = lock.withLock {
        readAll(context).sortedByDescending { it.createdAtMillis }
    }

    fun outOfWindowEntries(context: Context): List<ContestOutOfWindowEntry> = lock.withLock {
        readOutOfWindow(context).sortedByDescending { it.receivedAtMillis }
    }

    fun clearOutOfWindowEntries(context: Context) {
        lock.withLock {
            writeOutOfWindow(context, emptyList())
        }
    }

    fun activeQuestion(context: Context, nowMillis: Long = System.currentTimeMillis()): ContestQuestion? = lock.withLock {
        readAll(context)
            .filter { it.isCurrentlyAcceptingAnswers(nowMillis) }
            .maxWithOrNull(compareBy<ContestQuestion> { it.startsAtMillis }.thenBy { it.createdAtMillis })
    }

    fun nextActiveExpiryMillis(context: Context, nowMillis: Long = System.currentTimeMillis()): Long? = lock.withLock {
        readAll(context)
            .filter { it.status == ContestQuestionStatus.ACTIVE }
            .minOfOrNull { it.endsAtMillis }
            ?.takeIf { it > 0L }
    }

    /**
     * Earliest upcoming lifecycle transition across both SCHEDULED (startsAtMillis)
     * and ACTIVE (endsAtMillis) questions so WorkManager & BackgroundService wake up
     * automatically both to activate scheduled questions and to close/settle expired ones.
     */
    fun nextTransitionMillis(context: Context, nowMillis: Long = System.currentTimeMillis()): Long? = lock.withLock {
        readAll(context)
            .mapNotNull { q ->
                when (q.status) {
                    ContestQuestionStatus.SCHEDULED -> q.startsAtMillis.takeIf { it > 0L }
                    ContestQuestionStatus.ACTIVE -> q.endsAtMillis.takeIf { it > 0L }
                    else -> null
                }
            }
            .minOrNull()
    }

    fun hasExpiredUnsettledQuestions(context: Context, nowMillis: Long = System.currentTimeMillis()): Boolean = lock.withLock {
        readAll(context).any {
            (it.status == ContestQuestionStatus.ACTIVE && nowMillis >= it.endsAtMillis) ||
                (it.status == ContestQuestionStatus.SCHEDULED && nowMillis >= it.startsAtMillis)
        }
    }

    fun hasScheduledDueOrExpiredQuestions(context: Context, nowMillis: Long = System.currentTimeMillis()): Boolean =
        hasExpiredUnsettledQuestions(context, nowMillis)

    /**
     * Creates a new active contest question with manual duration starting immediately.
     * Automatically schedules background settlement via WorkManager and foreground service timer.
     */
    fun createQuestion(
        context: Context,
        questionText: String,
        correctAnswerRaw: String,
        prizeCategory: Int,
        durationMinutes: Int,
        sim: Int = SimRouting.SIM1,
        nowMillis: Long = System.currentTimeMillis()
    ): ContestQuestion? {
        val cleanQuestion = questionText.trim()
        val normalizedAnswer = normalizeCorrectAnswer(correctAnswerRaw) ?: return null
        if (cleanQuestion.isBlank() || prizeCategory <= 0 || durationMinutes <= 0) return null
        val normalizedSim = SimRouting.normalizeSim(sim)
        val endsAt = nowMillis + durationMinutes.toLong() * 60_000L
        val id = "CQ-$nowMillis-${System.nanoTime().toString().takeLast(5)}"
        val created = ContestQuestion(
            id = id,
            questionText = cleanQuestion,
            correctAnswer = normalizedAnswer,
            prizeCategory = prizeCategory,
            sim = normalizedSim,
            durationMinutes = durationMinutes,
            createdAtMillis = nowMillis,
            endsAtMillis = endsAt,
            status = ContestQuestionStatus.ACTIVE,
            startsAtMillis = nowMillis,
            isScheduledMode = false
        )
        lock.withLock {
            val all = readAll(context).toMutableList()
            all.add(0, created)
            writeAll(context, all)
        }
        scheduleBackgroundSettlement(context, nowMillis)
        return created
    }

    /**
     * Creates a contest question scheduled by explicit start and end timestamps.
     * - If [startsAtMillis] > [nowMillis]: saved as SCHEDULED and automatically activates at [startsAtMillis].
     * - If [startsAtMillis] <= [nowMillis] and [endsAtMillis] > [nowMillis]: activates immediately as ACTIVE
     *   and closes + settles automatically at [endsAtMillis].
     */
    fun createScheduledQuestion(
        context: Context,
        questionText: String,
        correctAnswerRaw: String,
        prizeCategory: Int,
        startsAtMillis: Long,
        endsAtMillis: Long,
        sim: Int = SimRouting.DEFAULT_SIM,
        nowMillis: Long = System.currentTimeMillis()
    ): ContestQuestion? {
        val cleanQuestion = questionText.trim()
        val normalizedAnswer = normalizeCorrectAnswer(correctAnswerRaw) ?: return null
        if (cleanQuestion.isBlank() || prizeCategory <= 0) return null
        if (endsAtMillis <= startsAtMillis || endsAtMillis <= nowMillis) return null

        val normalizedSim = SimRouting.normalizeSim(sim)
        val durationMin = kotlin.math.ceil((endsAtMillis - startsAtMillis) / 60_000.0).toInt().coerceAtLeast(1)
        val initialStatus = if (startsAtMillis > nowMillis) {
            ContestQuestionStatus.SCHEDULED
        } else {
            ContestQuestionStatus.ACTIVE
        }
        val startsImmediately = initialStatus == ContestQuestionStatus.ACTIVE && nowMillis < endsAtMillis
        val id = "CQ-$nowMillis-${System.nanoTime().toString().takeLast(5)}"
        val created = ContestQuestion(
            id = id,
            questionText = cleanQuestion,
            correctAnswer = normalizedAnswer,
            prizeCategory = prizeCategory,
            sim = normalizedSim,
            durationMinutes = durationMin,
            createdAtMillis = nowMillis,
            endsAtMillis = endsAtMillis,
            status = initialStatus,
            startsAtMillis = startsAtMillis,
            isScheduledMode = true,
            startNotificationSent = startsImmediately
        )
        lock.withLock {
            val all = readAll(context).toMutableList()
            all.add(0, created)
            writeAll(context, all)
        }
        if (startsImmediately) {
            ContestStartNotification.notifyQuestionStarted(context, created)
        }
        scheduleBackgroundSettlement(context, nowMillis)
        return created
    }

    /**
     * Synchronizes all daily scheduled questions for [group] into the contest ledger:
     * - Preserves ALL other groups, ALL standalone questions, and ALL ENDED/SETTLED history.
     * - Updates existing SCHEDULED/ACTIVE questions of this group when the user edits its schedule or items.
     * - Removes unstarted SCHEDULED questions for items deleted from the group or when the group is disabled.
     * - Dispatches a one-time local start notification if a newly materialized item is immediately active.
     */
    internal fun syncGroupQuestions(
        context: Context,
        group: ContestQuestionGroup,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val app = context.applicationContext
        val newlyActivatedToNotify = mutableListOf<ContestQuestion>()

        lock.withLock {
            val all = readAll(app).toMutableList()
            var dirty = false

            if (!group.enabled) {
                val removedAny = all.removeAll { q ->
                    q.groupId == group.id && q.status == ContestQuestionStatus.SCHEDULED
                }
                if (removedAny) dirty = true
            } else {
                val validItemIds = group.items.map { it.id }.toSet()
                // Remove unstarted SCHEDULED questions for items removed from this group
                if (all.removeAll { q ->
                        q.groupId == group.id &&
                            q.status == ContestQuestionStatus.SCHEDULED &&
                            q.groupItemId !in validItemIds
                    }
                ) {
                    dirty = true
                }

                // Upsert each item in order
                val newQuestions = mutableListOf<ContestQuestion>()
                group.items.forEachIndexed { idx, item ->
                    val window = ContestGroupManager.computeItemWindowMillis(
                        startDateKey = group.startDateKey,
                        dayOffset = idx,
                        dailyStartMinuteOfDay = group.dailyStartMinuteOfDay,
                        dailyEndMinuteOfDay = group.dailyEndMinuteOfDay
                    ) ?: return@forEachIndexed
                    val (startsAt, endsAt) = window
                    val durationMin = kotlin.math.ceil((endsAt - startsAt) / 60_000.0).toInt().coerceAtLeast(1)

                    val existingIdx = all.indexOfFirst { it.groupId == group.id && it.groupItemId == item.id }
                    if (existingIdx >= 0) {
                        val existing = all[existingIdx]
                        when (existing.status) {
                            ContestQuestionStatus.SCHEDULED -> {
                                if (endsAt <= nowMillis) {
                                    // Schedule shifted completely into the past before ever starting: keep clean
                                    all.removeAt(existingIdx)
                                    dirty = true
                                } else {
                                    val nextStatus = if (startsAt > nowMillis) {
                                        ContestQuestionStatus.SCHEDULED
                                    } else {
                                        ContestQuestionStatus.ACTIVE
                                    }
                                    val shouldNotify = nextStatus == ContestQuestionStatus.ACTIVE &&
                                        !existing.startNotificationSent &&
                                        nowMillis < endsAt
                                    val updated = existing.copy(
                                        questionText = item.questionText,
                                        correctAnswer = item.correctAnswer,
                                        prizeCategory = item.prizeCategory,
                                        sim = SimRouting.SIM1,
                                        durationMinutes = durationMin,
                                        startsAtMillis = startsAt,
                                        endsAtMillis = endsAt,
                                        status = nextStatus,
                                        isScheduledMode = true,
                                        groupName = group.name,
                                        startNotificationSent = existing.startNotificationSent || shouldNotify
                                    )
                                    all[existingIdx] = updated
                                    if (shouldNotify) newlyActivatedToNotify.add(updated)
                                    dirty = true
                                }
                            }
                            ContestQuestionStatus.ACTIVE -> {
                                val nextEndsAt = if (endsAt > nowMillis) endsAt else existing.endsAtMillis
                                val updated = existing.copy(
                                    questionText = item.questionText,
                                    correctAnswer = item.correctAnswer,
                                    prizeCategory = item.prizeCategory,
                                    durationMinutes = kotlin.math.ceil((nextEndsAt - existing.startsAtMillis) / 60_000.0)
                                        .toInt().coerceAtLeast(1),
                                    endsAtMillis = nextEndsAt,
                                    groupName = group.name
                                )
                                all[existingIdx] = updated
                                dirty = true
                            }
                            ContestQuestionStatus.ENDED,
                            ContestQuestionStatus.SETTLED -> {
                                // Preserve historical winners, entries, and timestamps intact
                                if (existing.groupName != group.name) {
                                    all[existingIdx] = existing.copy(groupName = group.name)
                                    dirty = true
                                }
                            }
                        }
                    } else if (endsAt > nowMillis) {
                        val initialStatus = if (startsAt > nowMillis) {
                            ContestQuestionStatus.SCHEDULED
                        } else {
                            ContestQuestionStatus.ACTIVE
                        }
                        val startsNow = initialStatus == ContestQuestionStatus.ACTIVE && nowMillis < endsAt
                        val created = ContestQuestion(
                            id = "CQ-$nowMillis-$idx-${System.nanoTime().toString().takeLast(5)}",
                            questionText = item.questionText,
                            correctAnswer = item.correctAnswer,
                            prizeCategory = item.prizeCategory,
                            sim = SimRouting.SIM1,
                            durationMinutes = durationMin,
                            createdAtMillis = nowMillis,
                            endsAtMillis = endsAt,
                            status = initialStatus,
                            startsAtMillis = startsAt,
                            isScheduledMode = true,
                            groupId = group.id,
                            groupName = group.name,
                            groupItemId = item.id,
                            startNotificationSent = startsNow
                        )
                        newQuestions.add(created)
                        if (startsNow) newlyActivatedToNotify.add(created)
                    }
                }

                if (newQuestions.isNotEmpty()) {
                    // Add earliest-starting first at top while preserving existing order
                    all.addAll(0, newQuestions)
                    dirty = true
                }
            }

            if (dirty) {
                writeAll(app, all)
            }
        }

        newlyActivatedToNotify.forEach { activated ->
            ContestStartNotification.notifyQuestionStarted(app, activated)
        }
        scheduleBackgroundSettlement(app, nowMillis)
    }

    /** Removes only unstarted SCHEDULED questions belonging to [groupId], preserving settled history. */
    internal fun removeUnstartedGroupQuestions(
        context: Context,
        groupId: String,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val app = context.applicationContext
        val removed = lock.withLock {
            val all = readAll(app).toMutableList()
            val didRemove = all.removeAll { it.groupId == groupId && it.status == ContestQuestionStatus.SCHEDULED }
            if (didRemove) writeAll(app, all)
            didRemove
        }
        if (removed) {
            scheduleBackgroundSettlement(app, nowMillis)
        }
    }

    /**
     * Edits an existing active or scheduled question (text, numeric answer, prize category, SIM, or manual duration).
     * If [durationMinutes] changed or the question was scheduled, switches cleanly to manual duration.
     */
    fun updateQuestion(
        context: Context,
        questionId: String,
        questionText: String,
        correctAnswerRaw: String,
        prizeCategory: Int,
        durationMinutes: Int,
        sim: Int = SimRouting.SIM1,
        resetTimerFromNow: Boolean = false,
        nowMillis: Long = System.currentTimeMillis()
    ): ContestQuestion? {
        val cleanQuestion = questionText.trim()
        val normalizedAnswer = normalizeCorrectAnswer(correctAnswerRaw) ?: return null
        if (cleanQuestion.isBlank() || prizeCategory <= 0 || durationMinutes <= 0) return null
        val normalizedSim = SimRouting.normalizeSim(sim)
        var updatedQuestion: ContestQuestion? = null
        lock.withLock {
            val all = readAll(context)
            val next = all.map { q ->
                val editable = q.status == ContestQuestionStatus.ACTIVE || q.status == ContestQuestionStatus.SCHEDULED
                if (q.id != questionId || !editable) {
                    q
                } else {
                    val wasScheduled = q.status == ContestQuestionStatus.SCHEDULED
                    val newStartsAt = if (wasScheduled || resetTimerFromNow) nowMillis else q.startsAtMillis
                    val newEndsAt = if (wasScheduled || resetTimerFromNow || durationMinutes != q.durationMinutes) {
                        nowMillis + durationMinutes.toLong() * 60_000L
                    } else {
                        q.endsAtMillis
                    }
                    q.copy(
                        questionText = cleanQuestion,
                        correctAnswer = normalizedAnswer,
                        prizeCategory = prizeCategory,
                        sim = normalizedSim,
                        durationMinutes = durationMinutes,
                        startsAtMillis = newStartsAt,
                        endsAtMillis = newEndsAt,
                        status = ContestQuestionStatus.ACTIVE,
                        isScheduledMode = false
                    ).also { updatedQuestion = it }
                }
            }
            if (updatedQuestion != null) {
                writeAll(context, next)
            }
        }
        if (updatedQuestion != null) {
            scheduleBackgroundSettlement(context, nowMillis)
        }
        return updatedQuestion
    }

    /**
     * Edits an existing SCHEDULED or ACTIVE question using explicit start/end schedule timestamps.
     */
    fun updateScheduledQuestion(
        context: Context,
        questionId: String,
        questionText: String,
        correctAnswerRaw: String,
        prizeCategory: Int,
        startsAtMillis: Long,
        endsAtMillis: Long,
        sim: Int = SimRouting.DEFAULT_SIM,
        nowMillis: Long = System.currentTimeMillis()
    ): ContestQuestion? {
        val cleanQuestion = questionText.trim()
        val normalizedAnswer = normalizeCorrectAnswer(correctAnswerRaw) ?: return null
        if (cleanQuestion.isBlank() || prizeCategory <= 0) return null
        if (endsAtMillis <= startsAtMillis || endsAtMillis <= nowMillis) return null

        val normalizedSim = SimRouting.normalizeSim(sim)
        val durationMin = kotlin.math.ceil((endsAtMillis - startsAtMillis) / 60_000.0).toInt().coerceAtLeast(1)
        var updatedQuestion: ContestQuestion? = null
        lock.withLock {
            val all = readAll(context)
            val next = all.map { q ->
                val editable = q.status == ContestQuestionStatus.ACTIVE || q.status == ContestQuestionStatus.SCHEDULED
                if (q.id != questionId || !editable) {
                    q
                } else {
                    val nextStatus = if (startsAtMillis > nowMillis) {
                        ContestQuestionStatus.SCHEDULED
                    } else {
                        ContestQuestionStatus.ACTIVE
                    }
                    q.copy(
                        questionText = cleanQuestion,
                        correctAnswer = normalizedAnswer,
                        prizeCategory = prizeCategory,
                        sim = normalizedSim,
                        durationMinutes = durationMin,
                        startsAtMillis = startsAtMillis,
                        endsAtMillis = endsAtMillis,
                        status = nextStatus,
                        isScheduledMode = true
                    ).also { updatedQuestion = it }
                }
            }
            if (updatedQuestion != null) {
                writeAll(context, next)
            }
        }
        if (updatedQuestion != null) {
            scheduleBackgroundSettlement(context, nowMillis)
        }
        return updatedQuestion
    }

    fun deleteQuestion(context: Context, questionId: String): Boolean {
        val removed = lock.withLock {
            val all = readAll(context)
            val filtered = all.filterNot { it.id == questionId }
            if (filtered.size == all.size) return false
            writeAll(context, filtered)
            true
        }
        if (removed) {
            scheduleBackgroundSettlement(context)
        }
        return removed
    }

    /**
     * Handles an incoming subscriber SMS for «المسابقة والجوائز».
     * - Automatically activates due SCHEDULED questions and settles expired ACTIVE questions first.
     * - Matches strictly to the question whose active time window [startsAtMillis, endsAtMillis)
     *   contains [nowMillis], saving [questionId] inside the entry record.
     * - Records answers arriving outside any active question window into a dedicated out-of-window log
     *   without mixing them with any question's valid entries or winners.
     * - Never dispenses any prize card before the question's end timestamp expires.
     */
    fun handleIncomingSms(
        context: Context,
        senderRaw: String,
        rawBody: String,
        sim: Int,
        subscriptionId: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): ContestEntryResult {
        val app = context.applicationContext
        // Sync due scheduled activations and settle any expired questions BEFORE matching answers.
        if (hasScheduledDueOrExpiredQuestions(app, nowMillis)) {
            evaluateAndSettleExpired(app, nowMillis)
        }

        val parsedAnswer = parseContestAnswer(rawBody) ?: return ContestEntryResult(handled = false)
        val phone = LoanManager.normalizePhone(senderRaw)
        if (phone.length != 9 || !phone.startsWith("7")) {
            return ContestEntryResult(handled = false)
        }

        val purchaseCount = transferPurchaseCount(app, phone)
        val eligible = purchaseCount >= REQUIRED_TRANSFER_PURCHASES
        val normalizedSim = SimRouting.normalizeSim(sim)

        return lock.withLock {
            val all = readAll(app).toMutableList()
            val activeCandidate = all.withIndex()
                .filter { (_, q) -> q.isCurrentlyAcceptingAnswers(nowMillis) }
                .maxWithOrNull(
                    compareBy<IndexedValue<ContestQuestion>> { it.value.startsAtMillis }
                        .thenBy { it.value.createdAtMillis }
                )

            if (activeCandidate == null) {
                val outEntry = recordOutOfWindowLocked(
                    context = app,
                    allQuestions = all,
                    phone = phone,
                    rawMessage = rawBody.trim(),
                    parsedAnswer = parsedAnswer,
                    nowMillis = nowMillis
                )
                Log.i(
                    TAG,
                    "Out-of-window contest answer recorded: phone=$phone answer=$parsedAnswer reason=${outEntry.reason.storageKey} nearestQ=${outEntry.nearestQuestionId}"
                )
                return@withLock ContestEntryResult(
                    handled = true,
                    accepted = false,
                    reason = outEntry.note,
                    entryId = outEntry.id,
                    questionId = outEntry.nearestQuestionId,
                    outOfWindow = true
                )
            }

            val activeIdx = activeCandidate.index
            val question = activeCandidate.value

            // Strict first-answer-only rule per normalized phone per question:
            // Once a subscriber sends their first answer on this question (whether right, wrong, or ineligible),
            // every subsequent answer from the same normalized phone is logged as DUPLICATE_IGNORED and never evaluated.
            val existingPrimary = question.entries
                .filter { LoanManager.normalizePhone(it.phone) == phone && !it.isDuplicateIgnored }
                .minByOrNull { it.receivedAtMillis }

            val entryId = "CE-$nowMillis-${System.nanoTime().toString().takeLast(5)}"
            if (existingPrimary != null) {
                val duplicateNote = if (existingPrimary.eligible) {
                    "إجابة لاحقة/مكررة غير معتمدة • تم اعتماد الإجابة الأولى فقط (ج ${existingPrimary.parsedAnswer})"
                } else {
                    "محاولة لاحقة/مكررة غير معتمدة • تم تسجيل المحاولة الأولى مسبقاً (ج ${existingPrimary.parsedAnswer})"
                }
                val duplicateEntry = ContestEntry(
                    id = entryId,
                    questionId = question.id,
                    phone = phone,
                    rawMessage = rawBody.trim(),
                    parsedAnswer = parsedAnswer,
                    purchaseCountAtEntry = purchaseCount,
                    eligible = eligible,
                    sim = normalizedSim,
                    subscriptionId = subscriptionId,
                    receivedAtMillis = nowMillis,
                    status = ContestEntryStatus.DUPLICATE_IGNORED,
                    note = duplicateNote
                )
                all[activeIdx] = question.copy(entries = question.entries.plus(duplicateEntry))
                writeAll(app, all)
                Log.i(TAG, "Subsequent/duplicate contest answer logged as ignored for $phone on question ${question.id}")
                return@withLock ContestEntryResult(
                    handled = true,
                    accepted = false,
                    reason = duplicateNote,
                    entryId = duplicateEntry.id,
                    questionId = question.id,
                    outOfWindow = false,
                    duplicateIgnored = true
                )
            }

            val questionDayKey = localDayKey(question.endsAtMillis.takeIf { it > 0L } ?: nowMillis)
            val alreadyWonTodayQuestionId = buildDailyAwardedMap(all)[questionDayKey]?.get(phone)

            val entry = if (eligible) {
                val dailyHint = if (!alreadyWonTodayQuestionId.isNullOrBlank()) {
                    " • ملاحظة: فائز سابق اليوم ($questionDayKey)"
                } else {
                    ""
                }
                ContestEntry(
                    id = entryId,
                    questionId = question.id,
                    phone = phone,
                    rawMessage = rawBody.trim(),
                    parsedAnswer = parsedAnswer,
                    purchaseCountAtEntry = purchaseCount,
                    eligible = true,
                    sim = normalizedSim,
                    subscriptionId = subscriptionId,
                    receivedAtMillis = nowMillis,
                    status = ContestEntryStatus.WAITING_EVALUATION,
                    note = "الإجابة الأولى المعتمدة ($purchaseCount كرت عبر التحويل) • مرتبطة بالسؤال ${question.id} • بانتظار انتهاء المدة$dailyHint"
                )
            } else {
                ContestEntry(
                    id = entryId,
                    questionId = question.id,
                    phone = phone,
                    rawMessage = rawBody.trim(),
                    parsedAnswer = parsedAnswer,
                    purchaseCountAtEntry = purchaseCount,
                    eligible = false,
                    sim = normalizedSim,
                    subscriptionId = subscriptionId,
                    receivedAtMillis = nowMillis,
                    status = ContestEntryStatus.REJECTED_INELIGIBLE,
                    note = "المحاولة الأولى غير مؤهلة: مشتريات التحويل ($purchaseCount) أقل من $REQUIRED_TRANSFER_PURCHASES كروت"
                )
            }

            all[activeIdx] = question.copy(entries = question.entries.plus(entry))
            writeAll(app, all)

            Log.i(
                TAG,
                "First contest entry recorded: q=${question.id} phone=$phone answer=$parsedAnswer purchases=$purchaseCount eligible=$eligible"
            )
            ContestEntryResult(
                handled = true,
                accepted = eligible,
                reason = entry.note,
                entryId = entry.id,
                questionId = question.id,
                outOfWindow = false,
                duplicateIgnored = false
            )
        }
    }

    /** Manually ends an active question early and immediately runs evaluation + prize disbursement. */
    fun endQuestionEarlyAndSettle(
        context: Context,
        questionId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): ContestSettlementSummary {
        lock.withLock {
            val all = readAll(context)
            val updated = all.map { q ->
                if (q.id == questionId && q.status == ContestQuestionStatus.ACTIVE) {
                    q.copy(endsAtMillis = minOf(q.endsAtMillis, nowMillis))
                } else {
                    q
                }
            }
            writeAll(context, updated)
        }
        return evaluateAndSettleExpired(context, nowMillis)
    }

    /**
     * Retries prize disbursement ONLY for winners whose prize was blocked by empty stock
     * or an unsubmitted send failure (never double-sends to WINNER_AWARDED or WINNER_SENDING).
     */
    fun retryPendingWinnerPrizes(
        context: Context,
        questionId: String,
        nowMillis: Long = System.currentTimeMillis()
    ): ContestSettlementSummary {
        return evaluateAndSettleInternal(
            context = context.applicationContext,
            nowMillis = nowMillis,
            retryQuestionId = questionId
        )
    }

    /**
     * Evaluates ALL expired ACTIVE questions automatically and dispatches prize cards
     * from stock to EVERY qualified winner (no winner count limit).
     * Safe to invoke from background service, WorkManager, BroadcastReceiver, or UI.
     */
    fun evaluateAndSettleExpired(
        context: Context,
        nowMillis: Long = System.currentTimeMillis()
    ): ContestSettlementSummary {
        return evaluateAndSettleInternal(
            context = context.applicationContext,
            nowMillis = nowMillis,
            retryQuestionId = null
        )
    }

    private fun evaluateAndSettleInternal(
        context: Context,
        nowMillis: Long,
        retryQuestionId: String?
    ): ContestSettlementSummary {
        CardStore.initializeFiles(context)
        val hasSendSms = ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED

        var questionsActivated = 0
        var questionsEvaluated = 0
        var winnersFound = 0
        var outOfStockWinners = 0
        var skippedAlreadyAwardedToday = 0
        val plannedDispatches = mutableListOf<PlannedPrizeDispatch>()
        val newlyActivatedToNotify = mutableListOf<ContestQuestion>()

        lock.withLock {
            val all = readAll(context).toMutableList()
            var dirty = false

            // Build live daily award tracker (dayKey -> (normalizedPhone -> winningQuestionId))
            // across ALL questions so a contestant who already won a prize card today cannot win another today.
            val dailyAwardedByDay = buildDailyAwardedMap(all)

            // Process questions chronologically (earliest startsAt/endsAt first) so when multiple
            // questions on the same day settle together, the earlier question awards the daily prize first.
            val orderedIndices = all.indices.sortedWith(
                compareBy<Int> { all[it].startsAtMillis }
                    .thenBy { all[it].endsAtMillis }
                    .thenBy { all[it].createdAtMillis }
            )

            for (i in orderedIndices) {
                var q = all[i]
                // 1) Auto-activate scheduled questions once their start time arrives and fire a one-time local start alert.
                if (q.status == ContestQuestionStatus.SCHEDULED && nowMillis >= q.startsAtMillis) {
                    val shouldNotifyStart = !q.startNotificationSent && nowMillis < q.endsAtMillis
                    q = q.copy(
                        status = ContestQuestionStatus.ACTIVE,
                        startNotificationSent = q.startNotificationSent || shouldNotifyStart
                    )
                    all[i] = q
                    if (shouldNotifyStart) {
                        newlyActivatedToNotify.add(q)
                    }
                    questionsActivated++
                    dirty = true
                    Log.i(TAG, "Scheduled contest question activated automatically: id=${q.id} startsAt=${q.formattedStartsTime()} notify=$shouldNotifyStart")
                }

                val isExpiredActive = q.status == ContestQuestionStatus.ACTIVE && nowMillis >= q.endsAtMillis
                val isRetryTarget = retryQuestionId != null && q.id == retryQuestionId && q.status == ContestQuestionStatus.ENDED
                if (!isExpiredActive && !isRetryTarget) continue

                if (isExpiredActive) questionsEvaluated++

                val questionDayKey = localDayKey(q.endsAtMillis.takeIf { it > 0L } ?: nowMillis)
                val awardedTodayMap = dailyAwardedByDay.getOrPut(questionDayKey) { mutableMapOf() }

                // Strict per-question, per-normalized-phone first-answer-only & deduplication guards:
                // 1) Identify the single earliest non-duplicate entry per normalized phone (first answer only!).
                // 2) Ensure no phone can EVER be evaluated twice or awarded twice on the same question.
                // 3) Enforce one prize card per normalized phone per calendar day across all questions.
                val primaryEntryIdByPhone = q.entries
                    .filter { !it.isDuplicateIgnored }
                    .groupBy { LoanManager.normalizePhone(it.phone) }
                    .mapValues { (_, list) -> list.minBy { it.receivedAtMillis }.id }

                val awardedOrSendingPhones = q.entries
                    .filter { hasConsumedDailyPrizeSlot(it) }
                    .map { LoanManager.normalizePhone(it.phone) }
                    .toMutableSet()

                val updatedEntries = q.entries.map { entry ->
                    val normPhone = LoanManager.normalizePhone(entry.phone)
                    when {
                        isExpiredActive && entry.status == ContestEntryStatus.WAITING_EVALUATION -> {
                            val primaryId = primaryEntryIdByPhone[normPhone]
                            val withinWindow = entry.receivedAtMillis >= q.startsAtMillis && entry.receivedAtMillis <= q.endsAtMillis
                            val stillEligible = entry.eligible && entry.purchaseCountAtEntry >= REQUIRED_TRANSFER_PURCHASES
                            if (primaryId != null && entry.id != primaryId) {
                                entry.copy(
                                    status = ContestEntryStatus.DUPLICATE_IGNORED,
                                    note = "إجابة لاحقة/مكررة غير معتمدة • تم اعتماد الإجابة الأولى فقط لهذا الرقم في هذا السؤال"
                                )
                            } else if (!withinWindow) {
                                entry.copy(
                                    status = ContestEntryStatus.WRONG_ANSWER,
                                    note = "إجابة خارج النطاق الزمني المحدد للسؤال"
                                )
                            } else if (!stillEligible) {
                                entry.copy(
                                    eligible = false,
                                    status = ContestEntryStatus.REJECTED_INELIGIBLE,
                                    note = "غير مؤهل: عدد المشتريات (${entry.purchaseCountAtEntry}) أقل من $REQUIRED_TRANSFER_PURCHASES كروت"
                                )
                            } else if (entry.parsedAnswer != q.correctAnswer) {
                                entry.copy(
                                    status = ContestEntryStatus.WRONG_ANSWER,
                                    note = "الإجابة الأولى المعتمدة خاطئة (${entry.parsedAnswer}) • الصحيحة: ${q.correctAnswer}"
                                )
                            } else if (!awardedOrSendingPhones.add(normPhone)) {
                                entry.copy(
                                    status = ContestEntryStatus.DUPLICATE_IGNORED,
                                    note = "إجابة لاحقة/مكررة غير معتمدة • سبق تخصيص جائزة لهذا الرقم في نفس السؤال"
                                )
                            } else {
                                val priorWinQuestionId = awardedTodayMap[normPhone]
                                if (priorWinQuestionId != null && priorWinQuestionId != q.id) {
                                    skippedAlreadyAwardedToday++
                                    awardedOrSendingPhones.remove(normPhone)
                                    Log.i(
                                        TAG,
                                        "Daily prize cap enforced: phone=$normPhone already won on $questionDayKey (q=$priorWinQuestionId); skipping prize for q=${q.id}"
                                    )
                                    entry.copy(
                                        status = ContestEntryStatus.WINNER_ALREADY_AWARDED_TODAY,
                                        note = "فائز سابق اليوم - لا يُصرف كرت إضافي • إجابة صحيحة لكن سبق صرف جائزة لهذا الرقم في $questionDayKey (السؤال $priorWinQuestionId)"
                                    )
                                } else {
                                    winnersFound++
                                    val prepared = prepareWinnerDispatch(
                                        context = context,
                                        question = q,
                                        entry = entry,
                                        hasSendSms = hasSendSms,
                                        planned = plannedDispatches,
                                        onOutOfStock = { outOfStockWinners++ }
                                    )
                                    if (hasConsumedDailyPrizeSlot(prepared)) {
                                        awardedTodayMap[normPhone] = q.id
                                    } else {
                                        awardedOrSendingPhones.remove(normPhone)
                                    }
                                    prepared
                                }
                            }
                        }
                        isRetryTarget &&
                            (entry.status == ContestEntryStatus.WINNER_NO_STOCK ||
                                (entry.status == ContestEntryStatus.WINNER_SEND_FAILED && entry.prizeCard.isBlank())) -> {
                            val priorWinQuestionId = awardedTodayMap[normPhone]
                            if (priorWinQuestionId != null && priorWinQuestionId != q.id) {
                                skippedAlreadyAwardedToday++
                                entry.copy(
                                    status = ContestEntryStatus.WINNER_ALREADY_AWARDED_TODAY,
                                    note = "فائز سابق اليوم - لا يُصرف كرت إضافي • سبق صرف جائزة لهذا الرقم في $questionDayKey (السؤال $priorWinQuestionId)"
                                )
                            } else if (!awardedOrSendingPhones.add(normPhone)) {
                                entry
                            } else {
                                winnersFound++
                                val prepared = prepareWinnerDispatch(
                                    context = context,
                                    question = q,
                                    entry = entry,
                                    hasSendSms = hasSendSms,
                                    planned = plannedDispatches,
                                    onOutOfStock = { outOfStockWinners++ }
                                )
                                if (hasConsumedDailyPrizeSlot(prepared)) {
                                    awardedTodayMap[normPhone] = q.id
                                } else {
                                    awardedOrSendingPhones.remove(normPhone)
                                }
                                prepared
                            }
                        }
                        else -> entry
                    }
                }

                val hasUnfinishedWinners = updatedEntries.any {
                    it.status == ContestEntryStatus.WINNER_SENDING ||
                        it.status == ContestEntryStatus.WINNER_NO_STOCK ||
                        it.status == ContestEntryStatus.WINNER_SEND_FAILED
                }
                val newStatus = if (hasUnfinishedWinners) {
                    ContestQuestionStatus.ENDED
                } else {
                    ContestQuestionStatus.SETTLED
                }
                all[i] = q.copy(
                    status = newStatus,
                    settledAtMillis = if (newStatus == ContestQuestionStatus.SETTLED) nowMillis else q.settledAtMillis,
                    entries = updatedEntries
                )
                dirty = true
            }

            if (dirty) {
                writeAll(context, all)
            }
        }

        // Phase 2: Fire one-time local start notifications and dispatch prize SMS OUTSIDE lock.
        newlyActivatedToNotify.forEach { activated ->
            ContestStartNotification.notifyQuestionStarted(context, activated)
        }
        var prizesSubmitted = 0
        var failedSubmissions = 0
        for (dispatch in plannedDispatches) {
            val result = ContestPrizeSender.sendPrize(
                context = context,
                phone = dispatch.phone,
                card = dispatch.card,
                prizeCategory = dispatch.prizeCategory,
                sim = dispatch.sim,
                subscriptionId = dispatch.subscriptionId,
                questionId = dispatch.questionId,
                entryId = dispatch.entryId
            )
            if (result.success) {
                prizesSubmitted++
                Log.i(
                    TAG,
                    "Contest prize SMS submitted: q=${dispatch.questionId} phone=${dispatch.phone} category=${dispatch.prizeCategory} card=${dispatch.card}"
                )
            } else {
                failedSubmissions++
                // Card was already drawn from stock & recorded in the global allocation ledger.
                // Never return it to stock or clear prizeCard so the winner can never receive a second card automatically.
                markSubmissionFailed(
                    context = context,
                    questionId = dispatch.questionId,
                    entryId = dispatch.entryId,
                    error = result.error.ifBlank { "تعذر إرسال رسالة جائزة المسابقة" }
                )
            }
        }

        scheduleBackgroundSettlement(context, nowMillis)
        return ContestSettlementSummary(
            questionsEvaluated = questionsEvaluated,
            winnersFound = winnersFound,
            prizesSubmitted = prizesSubmitted,
            outOfStockWinners = outOfStockWinners,
            failedSubmissions = failedSubmissions,
            questionsActivated = questionsActivated,
            skippedAlreadyAwardedToday = skippedAlreadyAwardedToday
        )
    }

    private fun prepareWinnerDispatch(
        context: Context,
        question: ContestQuestion,
        entry: ContestEntry,
        hasSendSms: Boolean,
        planned: MutableList<PlannedPrizeDispatch>,
        onOutOfStock: () -> Unit
    ): ContestEntry {
        val targetSim = SimRouting.SIM1

        if (!hasSendSms) {
            val reason = "صلاحية إرسال SMS غير ممنوحة؛ تعذر صرف جائزة المسابقة"
            OperationLog.review(context, question.prizeCategory, entry.phone, "جائزة المسابقة: $reason", question.questionText, targetSim)
            return entry.copy(
                status = ContestEntryStatus.WINNER_SEND_FAILED,
                prizeCard = "",
                prizeSim = targetSim,
                note = reason
            )
        }

        val route = SimRouting.resolveForSending(context, targetSim, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        if (!route.isValid) {
            val reason = route.errorMessage ?: "تعذر تحديد ${SimRouting.label(targetSim)} لإرسال جائزة المسابقة"
            OperationLog.review(context, question.prizeCategory, entry.phone, "جائزة المسابقة: $reason", question.questionText, targetSim)
            return entry.copy(
                status = ContestEntryStatus.WINNER_SEND_FAILED,
                prizeCard = "",
                prizeSim = targetSim,
                note = reason
            )
        }

        val card = CardStore.takeFirstCard(context, question.prizeCategory, route.sim)
        if (card.isNullOrBlank()) {
            onOutOfStock()
            val reason = "لا يوجد كرت متوفر في مخزون فئة ${question.prizeCategory} ريال (${SimRouting.label(route.sim)}) لصرف جائزة المسابقة"
            OperationLog.review(context, question.prizeCategory, entry.phone, reason, question.questionText, route.sim)
            return entry.copy(
                status = ContestEntryStatus.WINNER_NO_STOCK,
                prizeCard = "",
                prizeSim = route.sim,
                note = reason
            )
        }

        val opId = OperationLog.start(
            context = context,
            amount = question.prizeCategory,
            phone = entry.phone,
            card = card,
            queueId = "contest:${entry.id}",
            sim = route.sim
        )
        planned.add(
            PlannedPrizeDispatch(
                questionId = question.id,
                questionText = question.questionText,
                entryId = entry.id,
                phone = entry.phone,
                prizeCategory = question.prizeCategory,
                card = card,
                sim = route.sim,
                subscriptionId = route.subscriptionId,
                operationLogId = opId
            )
        )
        return entry.copy(
            status = ContestEntryStatus.WINNER_SENDING,
            prizeCard = card,
            prizeSim = route.sim,
            operationLogId = opId,
            note = "فائز • جاري إرسال كرت جائزة ${question.prizeCategory} ريال (${SimRouting.label(route.sim)})"
        )
    }

    private fun markSubmissionFailed(
        context: Context,
        questionId: String,
        entryId: String,
        error: String
    ) {
        lock.withLock {
            val all = readAll(context).toMutableList()
            val qIdx = all.indexOfFirst { it.id == questionId }
            if (qIdx < 0) return
            val q = all[qIdx]
            val updatedEntries = q.entries.map { entry ->
                if (entry.id != entryId) {
                    entry
                } else {
                    val detailedNote = if (entry.prizeCard.isNotBlank()) {
                        "$error • تم تجميد الكرت (${entry.prizeCard}) في دفتر التخصيص لمنع صرفه مرتين؛ راجع الأرشيف قبل أي إجراء يدوي"
                    } else {
                        error
                    }
                    if (entry.operationLogId.isNotBlank()) {
                        OperationLog.finish(context, entry.operationLogId, false, "جائزة المسابقة: $detailedNote")
                    }
                    entry.copy(
                        status = ContestEntryStatus.WINNER_SEND_FAILED,
                        prizeCard = entry.prizeCard,
                        note = detailedNote
                    )
                }
            }
            all[qIdx] = q.copy(status = ContestQuestionStatus.ENDED, entries = updatedEntries)
            writeAll(context, all)
        }
    }

    /**
     * Called by [ContestPrizeSentReceiver] when Android reports SMS send result for a contest prize.
     */
    fun finishPrizeDelivery(
        context: Context,
        questionId: String,
        entryId: String,
        success: Boolean,
        errorReason: String = "",
        hadEarlierConfirmedParts: Boolean = false,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val app = context.applicationContext
        var notifyLowStockInfo: Pair<Int, Int>? = null

        lock.withLock {
            val all = readAll(app).toMutableList()
            val qIdx = all.indexOfFirst { it.id == questionId }
            if (qIdx < 0) return
            val q = all[qIdx]
            val entry = q.entries.firstOrNull { it.id == entryId } ?: return
            if (entry.status != ContestEntryStatus.WINNER_SENDING) return

            val updatedEntry = if (success) {
                val shortQ = q.questionText.take(40)
                val note = "فائز بالمسابقة ($shortQ) • تم صرف كرت جائزة ${q.prizeCategory} ريال"
                if (entry.operationLogId.isNotBlank()) {
                    OperationLog.finish(app, entry.operationLogId, true, note)
                }
                if (entry.prizeCard.isNotBlank()) {
                    CardStore.markCardPermanentlyConsumed(app, entry.prizeCard)
                    notifyLowStockInfo = q.prizeCategory to entry.prizeSim
                }
                entry.copy(
                    status = ContestEntryStatus.WINNER_AWARDED,
                    awardedAtMillis = nowMillis,
                    note = note
                )
            } else {
                val baseReason = errorReason.ifBlank { "فشل تأكيد إرسال رسالة جائزة المسابقة" }
                // Card was already removed from stock & locked in the global allocation ledger upon draw.
                // Always retain entry.prizeCard so retryPendingWinnerPrizes can NEVER issue a second card
                // to the same winner after an ambiguous carrier/telephony failure.
                val detailedReason = if (entry.prizeCard.isNotBlank()) {
                    val partNote = if (hadEarlierConfirmedParts) " (أُرسلت أجزاء سابقة من الرسالة)" else ""
                    "$baseReason$partNote • الكرت (${entry.prizeCard}) مجمّد في دفتر التخصيص لمنع التكرار"
                } else {
                    baseReason
                }
                if (entry.operationLogId.isNotBlank()) {
                    OperationLog.finish(app, entry.operationLogId, false, "جائزة المسابقة: $detailedReason")
                }
                entry.copy(
                    status = ContestEntryStatus.WINNER_SEND_FAILED,
                    prizeCard = entry.prizeCard,
                    note = detailedReason
                )
            }

            val updatedEntries = q.entries.map { if (it.id == entryId) updatedEntry else it }
            val hasUnfinished = updatedEntries.any {
                it.status == ContestEntryStatus.WINNER_SENDING ||
                    it.status == ContestEntryStatus.WINNER_NO_STOCK ||
                    it.status == ContestEntryStatus.WINNER_SEND_FAILED
            }
            val nextStatus = if (hasUnfinished) ContestQuestionStatus.ENDED else ContestQuestionStatus.SETTLED
            all[qIdx] = q.copy(
                status = nextStatus,
                settledAtMillis = if (nextStatus == ContestQuestionStatus.SETTLED) nowMillis else q.settledAtMillis,
                entries = updatedEntries
            )
            writeAll(app, all)
        }

        notifyLowStockInfo?.let { (cat, sim) ->
            StockNotification.notifyIfLow(app, cat, CardStore.count(app, cat, sim), sim)
        }
    }

    /** Schedules WorkManager & foreground service check for the nearest scheduled start OR active expiry. */
    fun scheduleBackgroundSettlement(context: Context, nowMillis: Long = System.currentTimeMillis()) {
        val app = context.applicationContext
        val nextTransition = nextTransitionMillis(app, nowMillis)
        if (nextTransition == null) {
            ContestSettlementWorker.cancel(app)
            AlKamelBackgroundService.cancelContestExpiryWake()
            return
        }
        val delayMs = (nextTransition - nowMillis).coerceAtLeast(0L)
        ContestSettlementWorker.schedule(app, delayMs)
        AlKamelBackgroundService.scheduleContestExpiryWake(app, delayMs)
    }

    private fun dataFile(context: Context): File =
        File(context.applicationContext.filesDir, StorageConstants.CONTEST_DATA_FILE)

    private fun outOfWindowFile(context: Context): File =
        File(context.applicationContext.filesDir, StorageConstants.CONTEST_OUT_OF_WINDOW_FILE)

    private fun recordOutOfWindowLocked(
        context: Context,
        allQuestions: List<ContestQuestion>,
        phone: String,
        rawMessage: String,
        parsedAnswer: String,
        nowMillis: Long
    ): ContestOutOfWindowEntry {
        val upcomingScheduled = allQuestions
            .filter { it.status == ContestQuestionStatus.SCHEDULED && it.startsAtMillis > nowMillis }
            .minByOrNull { it.startsAtMillis }
        val latestEnded = allQuestions
            .filter {
                (it.status == ContestQuestionStatus.ENDED || it.status == ContestQuestionStatus.SETTLED) &&
                    it.endsAtMillis <= nowMillis
            }
            .maxByOrNull { it.endsAtMillis }

        val (reason, nearestQ, note) = when {
            upcomingScheduled != null && latestEnded != null -> {
                val distToStart = (upcomingScheduled.startsAtMillis - nowMillis).coerceAtLeast(0L)
                val distFromEnd = (nowMillis - latestEnded.endsAtMillis).coerceAtLeast(0L)
                if (distFromEnd <= distToStart) {
                    Triple(
                        ContestOutOfWindowReason.AFTER_END,
                        latestEnded,
                        "إجابة بعد انتهاء وقت السؤال «${latestEnded.questionText.take(36)}» (انتهى ${latestEnded.formattedEndsTime()})"
                    )
                } else {
                    Triple(
                        ContestOutOfWindowReason.BEFORE_START,
                        upcomingScheduled,
                        "إجابة قبل بدء السؤال المجدول «${upcomingScheduled.questionText.take(36)}» (يبدأ ${upcomingScheduled.formattedStartsTime()})"
                    )
                }
            }
            upcomingScheduled != null -> Triple(
                ContestOutOfWindowReason.BEFORE_START,
                upcomingScheduled,
                "إجابة قبل بدء السؤال المجدول «${upcomingScheduled.questionText.take(36)}» (يبدأ ${upcomingScheduled.formattedStartsTime()})"
            )
            latestEnded != null -> Triple(
                ContestOutOfWindowReason.AFTER_END,
                latestEnded,
                "إجابة بعد انتهاء وقت السؤال «${latestEnded.questionText.take(36)}» (انتهى ${latestEnded.formattedEndsTime()})"
            )
            else -> Triple(
                ContestOutOfWindowReason.NO_ACTIVE_QUESTION,
                null,
                "إجابة خارج وقت المسابقة • لا يوجد سؤال نشط حالياً"
            )
        }

        val entry = ContestOutOfWindowEntry(
            id = "COW-$nowMillis-${System.nanoTime().toString().takeLast(5)}",
            phone = phone,
            rawMessage = rawMessage,
            parsedAnswer = parsedAnswer,
            receivedAtMillis = nowMillis,
            reason = reason,
            nearestQuestionId = nearestQ?.id.orEmpty(),
            nearestQuestionText = nearestQ?.questionText.orEmpty(),
            note = note
        )
        val existing = readOutOfWindow(context).toMutableList()
        existing.add(0, entry)
        val capped = if (existing.size > 200) existing.take(200) else existing
        writeOutOfWindow(context, capped)
        return entry
    }

    private fun readOutOfWindow(context: Context): List<ContestOutOfWindowEntry> {
        val f = outOfWindowFile(context)
        if (!f.exists()) return emptyList()
        return try {
            val raw = f.readText(Charsets.UTF_8)
            if (raw.isBlank()) return emptyList()
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx ->
                arr.optJSONObject(idx)?.let(::parseOutOfWindowEntry)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed reading out-of-window contest entries", e)
            emptyList()
        }
    }

    private fun writeOutOfWindow(context: Context, items: List<ContestOutOfWindowEntry>) {
        val f = outOfWindowFile(context)
        f.parentFile?.mkdirs()
        val arr = JSONArray()
        items.forEach { e -> arr.put(serializeOutOfWindowEntry(e)) }
        val tmp = File(f.parentFile, "${f.name}.tmp")
        tmp.writeText(arr.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(f)) {
            f.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
            tmp.delete()
        }
        notifyExternalChange()
    }

    private fun parseOutOfWindowEntry(obj: JSONObject): ContestOutOfWindowEntry? {
        val id = obj.optString("id").trim()
        val phone = obj.optString("phone").trim()
        if (id.isBlank() || phone.isBlank()) return null
        return ContestOutOfWindowEntry(
            id = id,
            phone = phone,
            rawMessage = obj.optString("rawMessage"),
            parsedAnswer = obj.optString("parsedAnswer"),
            receivedAtMillis = obj.optLong("receivedAtMillis", 0L),
            reason = ContestOutOfWindowReason.fromKey(obj.optString("reason")),
            nearestQuestionId = obj.optString("nearestQuestionId"),
            nearestQuestionText = obj.optString("nearestQuestionText"),
            note = obj.optString("note")
        )
    }

    private fun serializeOutOfWindowEntry(e: ContestOutOfWindowEntry): JSONObject =
        JSONObject()
            .put("id", e.id)
            .put("phone", e.phone)
            .put("rawMessage", e.rawMessage)
            .put("parsedAnswer", e.parsedAnswer)
            .put("receivedAtMillis", e.receivedAtMillis)
            .put("reason", e.reason.storageKey)
            .put("nearestQuestionId", e.nearestQuestionId)
            .put("nearestQuestionText", e.nearestQuestionText)
            .put("note", e.note)

    private fun readAll(context: Context): List<ContestQuestion> {
        val f = dataFile(context)
        if (!f.exists()) return emptyList()
        return try {
            val raw = f.readText(Charsets.UTF_8)
            if (raw.isBlank()) return emptyList()
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx ->
                val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                parseQuestion(obj)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed reading contests ledger", e)
            emptyList()
        }
    }

    private fun writeAll(context: Context, items: List<ContestQuestion>) {
        val f = dataFile(context)
        f.parentFile?.mkdirs()
        val arr = JSONArray()
        items.forEach { q -> arr.put(serializeQuestion(q)) }
        val tmp = File(f.parentFile, "${f.name}.tmp")
        tmp.writeText(arr.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(f)) {
            f.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
            tmp.delete()
        }
        notifyExternalChange()
    }

    private fun parseQuestion(obj: JSONObject): ContestQuestion? {
        val id = obj.optString("id").trim()
        val text = obj.optString("questionText").trim()
        val answer = obj.optString("correctAnswer").trim()
        val prizeCategory = obj.optInt("prizeCategory", 0)
        if (id.isBlank() || text.isBlank() || answer.isBlank() || prizeCategory <= 0) return null
        val entriesArr = obj.optJSONArray("entries") ?: JSONArray()
        val entries = (0 until entriesArr.length()).mapNotNull { i ->
            entriesArr.optJSONObject(i)?.let(::parseEntry)
        }
        val createdAt = obj.optLong("createdAtMillis", 0L)
        val startsAt = obj.optLong("startsAtMillis", createdAt).takeIf { it > 0L } ?: createdAt
        return ContestQuestion(
            id = id,
            questionText = text,
            correctAnswer = answer,
            prizeCategory = prizeCategory,
            sim = SimRouting.normalizeSim(obj.optInt("sim", SimRouting.SIM1)),
            durationMinutes = obj.optInt("durationMinutes", 60).coerceAtLeast(1),
            createdAtMillis = createdAt,
            endsAtMillis = obj.optLong("endsAtMillis", 0L),
            status = ContestQuestionStatus.fromKey(obj.optString("status")),
            settledAtMillis = obj.optLong("settledAtMillis", 0L),
            entries = entries,
            startsAtMillis = startsAt,
            isScheduledMode = obj.optBoolean("isScheduledMode", false),
            groupId = obj.optString("groupId"),
            groupName = obj.optString("groupName"),
            groupItemId = obj.optString("groupItemId"),
            startNotificationSent = obj.optBoolean("startNotificationSent", false)
        )
    }

    private fun parseEntry(obj: JSONObject): ContestEntry? {
        val id = obj.optString("id").trim()
        val questionId = obj.optString("questionId").trim()
        val phone = obj.optString("phone").trim()
        if (id.isBlank() || questionId.isBlank() || phone.isBlank()) return null
        return ContestEntry(
            id = id,
            questionId = questionId,
            phone = phone,
            rawMessage = obj.optString("rawMessage"),
            parsedAnswer = obj.optString("parsedAnswer"),
            purchaseCountAtEntry = obj.optInt("purchaseCountAtEntry", 0),
            eligible = obj.optBoolean("eligible", false),
            sim = SimRouting.normalizeSim(obj.optInt("sim", SimRouting.SIM1)),
            subscriptionId = obj.optInt("subscriptionId", SubscriptionManager.INVALID_SUBSCRIPTION_ID),
            receivedAtMillis = obj.optLong("receivedAtMillis", 0L),
            status = ContestEntryStatus.fromKey(obj.optString("status")),
            prizeCard = obj.optString("prizeCard"),
            prizeSim = SimRouting.normalizeSim(obj.optInt("prizeSim", SimRouting.SIM1)),
            awardedAtMillis = obj.optLong("awardedAtMillis", 0L),
            operationLogId = obj.optString("operationLogId"),
            note = obj.optString("note")
        )
    }

    private fun serializeQuestion(q: ContestQuestion): JSONObject {
        val entriesArr = JSONArray()
        q.entries.forEach { e ->
            entriesArr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("questionId", e.questionId)
                    .put("phone", e.phone)
                    .put("rawMessage", e.rawMessage)
                    .put("parsedAnswer", e.parsedAnswer)
                    .put("purchaseCountAtEntry", e.purchaseCountAtEntry)
                    .put("eligible", e.eligible)
                    .put("sim", e.sim)
                    .put("subscriptionId", e.subscriptionId)
                    .put("receivedAtMillis", e.receivedAtMillis)
                    .put("status", e.status.storageKey)
                    .put("prizeCard", e.prizeCard)
                    .put("prizeSim", e.prizeSim)
                    .put("awardedAtMillis", e.awardedAtMillis)
                    .put("operationLogId", e.operationLogId)
                    .put("note", e.note)
            )
        }
        return JSONObject()
            .put("id", q.id)
            .put("questionText", q.questionText)
            .put("correctAnswer", q.correctAnswer)
            .put("prizeCategory", q.prizeCategory)
            .put("sim", q.sim)
            .put("durationMinutes", q.durationMinutes)
            .put("createdAtMillis", q.createdAtMillis)
            .put("startsAtMillis", q.startsAtMillis)
            .put("isScheduledMode", q.isScheduledMode)
            .put("groupId", q.groupId)
            .put("groupName", q.groupName)
            .put("groupItemId", q.groupItemId)
            .put("startNotificationSent", q.startNotificationSent)
            .put("endsAtMillis", q.endsAtMillis)
            .put("status", q.status.storageKey)
            .put("settledAtMillis", q.settledAtMillis)
            .put("entries", entriesArr)
    }
}

/**
 * WorkManager worker scheduled to wake up when an active contest question reaches its
 * manual expiry timestamp and automatically evaluate + disburse prizes to all winners
 * even when the app UI is completely closed.
 */
class ContestSettlementWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {

    companion object {
        private const val TAG = "AlKamelContestWorker"

        fun schedule(context: Context, delayMillis: Long) {
            val app = context.applicationContext
            runCatching {
                val request = OneTimeWorkRequestBuilder<ContestSettlementWorker>()
                    .setInitialDelay(delayMillis.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
                    .build()
                WorkManager.getInstance(app).enqueueUniqueWork(
                    StorageConstants.WORK_CONTEST_SETTLEMENT,
                    ExistingWorkPolicy.REPLACE,
                    request
                )
            }.onFailure { err ->
                Log.w(TAG, "ContestSettlementWorker schedule skipped: ${err.message}")
            }
        }

        fun cancel(context: Context) {
            val app = context.applicationContext
            runCatching {
                WorkManager.getInstance(app).cancelUniqueWork(StorageConstants.WORK_CONTEST_SETTLEMENT)
            }.onFailure { err ->
                Log.w(TAG, "ContestSettlementWorker cancel skipped: ${err.message}")
            }
        }
    }

    override fun doWork(): Result {
        val app = applicationContext
        val wakeLock = BackgroundWakeLock.acquire(app, "alkamel:contest_worker", 30_000L)
        return try {
            CardStore.initializeFiles(app)
            ContestManager.evaluateAndSettleExpired(app)
            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "ContestSettlementWorker failed", e)
            Result.retry()
        } finally {
            BackgroundWakeLock.release(wakeLock)
        }
    }
}
