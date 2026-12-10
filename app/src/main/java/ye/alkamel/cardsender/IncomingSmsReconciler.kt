package ye.alkamel.cardsender

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
import android.telephony.SubscriptionManager
import android.util.Log
import androidx.core.content.ContextCompat
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Read-only safety-net reconciler for Android's incoming SMS inbox (`content://sms/inbox`).
 *
 * Why this exists:
 * On real Android devices (especially MIUI/HyperOS, Samsung, Realme in Doze/screen-off mode
 * when 2+ SMS arrive in the same minute on SIM 1), the OS always writes every incoming SMS
 * to `content://sms/inbox`, even if an `SMS_RECEIVED` broadcast was delayed, throttled,
 * or dropped.
 *
 * Guarantees:
 * - Strictly read-only against `Telephony.Sms.Inbox.CONTENT_URI` (never modifies or deletes system SMS).
 * - Initializes its watermark to the current max inbox `_id` on first run so historical SMS
 *   received before installation/update are NEVER replayed.
 * - Cross-checks every candidate inbox row against a 1-to-1 Inbound Receipt Ledger recorded by
 *   [SmsReceiver] (matching canonical sender + body + timestamp window) plus [SmsDedup],
 *   [PendingQueue], and [AutoWalletDb] so already-processed broadcasts are NEVER duplicated,
 *   while genuinely missed sibling messages in the same minute ARE recovered immediately.
 */
object IncomingSmsReconciler {

    private const val TAG = "AlKamelInboxRecover"
    private const val KEY_INITIALIZED = "watermark_initialized"
    private const val KEY_LAST_INBOX_ID = "last_inbox_id"
    private const val KEY_RECEIPTS = "inbound_receipts"
    private const val KEY_RECONCILED_IDS = "reconciled_inbox_ids"

    private const val MAX_LOOKBACK_MS = 2L * 60L * 60L * 1000L // 2 hours
    private const val BURST_LOOKBACK_MS = 5L * 60L * 1000L // 5 minutes for same-minute burst safety net
    private const val RECEIPT_WINDOW_MS = 2L * 60L * 60L * 1000L
    private const val MAX_RECEIPTS = 120
    private const val MAX_SCAN_ROWS = 30
    private const val SAME_MESSAGE_DATE_SENT_TOLERANCE_MS = 8_000L
    private const val SAME_MESSAGE_RECEIPT_TOLERANCE_MS = 20_000L

    private val lock = Any()
    private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "alkamel-inbox-reconciler").apply { isDaemon = true }
    }
    private var pendingCheck: ScheduledFuture<*>? = null

    private val isRobolectric: Boolean
        get() = Build.FINGERPRINT.equals("robolectric", ignoreCase = true)

    data class ReconcileReport(
        val scanned: Int = 0,
        val recovered: Int = 0,
        val skippedAlreadyHandled: Int = 0,
        val permissionMissing: Boolean = false
    )

    private data class ReceiptEntry(
        val contentHash: String,
        val smsTimestamp: Long,
        val receivedAtMs: Long,
        var matched: Boolean = false
    )

    /**
     * Records a live broadcast receipt from [SmsReceiver] so the inbox reconciler knows
     * this exact message instance was already received via `SMS_RECEIVED`.
     */
    fun recordBroadcastReceipt(
        context: Context,
        originating: String,
        displayOriginating: String,
        rawBody: String,
        smsTimestamp: Long,
        receivedAtMs: Long = System.currentTimeMillis()
    ) {
        val senderKey = canonicalSender(originating, displayOriginating)
        if (senderKey.isBlank() || rawBody.isBlank()) return
        val hash = contentHash(senderKey, rawBody)
        synchronized(lock) {
            val prefs = prefs(context)
            val now = System.currentTimeMillis()
            val list = loadReceiptsLocked(prefs, now)
            list.add(ReceiptEntry(hash, smsTimestamp, receivedAtMs))
            saveReceiptsLocked(prefs, list, now)
        }
    }

    /**
     * Schedules a lightweight background inbox check shortly after an incoming SMS broadcast
     * (3 seconds delay on real devices) to catch any sibling SMS dropped by the OS during a
     * same-minute burst on SIM 1.
     */
    fun schedulePostBroadcastCheck(context: Context, delayMs: Long = 3_000L) {
        if (isRobolectric) return
        val app = context.applicationContext
        synchronized(lock) {
            pendingCheck?.cancel(false)
            pendingCheck = scheduler.schedule({
                val wakeLock = BackgroundWakeLock.acquire(app, "alkamel:inbox_recover", 20_000L)
                try {
                    CardStore.initializeFiles(app)
                    reconcileRecentInbox(
                        context = app,
                        forceLookbackRecent = false,
                        drainSynchronously = false,
                        burstLookbackMs = BURST_LOOKBACK_MS
                    )
                } catch (e: Exception) {
                    Log.e(TAG, "Scheduled inbox recovery check failed", e)
                } finally {
                    BackgroundWakeLock.release(wakeLock)
                }
            }, delayMs.coerceAtLeast(500L), TimeUnit.MILLISECONDS)
        }
    }

    /**
     * Seeds the inbox watermark on first run (without replaying old messages) so future
     * missed broadcasts are detected cleanly.
     */
    fun ensureWatermarkInitialized(context: Context) {
        val app = context.applicationContext
        if (!hasReadSmsPermission(app)) return
        synchronized(lock) {
            val prefs = prefs(app)
            if (prefs.getBoolean(KEY_INITIALIZED, false)) return
            val maxId = queryMaxInboxId(app)
            prefs.edit()
                .putBoolean(KEY_INITIALIZED, true)
                .putLong(KEY_LAST_INBOX_ID, maxId)
                .commit()
            Log.i(TAG, "Initialized incoming SMS inbox watermark at _id=$maxId")
        }
    }

    /**
     * Scans `content://sms/inbox` read-only for any newly arrived trusted transfer SMS
     * (Jaib, Jawali, or registered Auto Wallets) whose `SMS_RECEIVED` broadcast was missed.
     *
     * @param forceLookbackRecent When true (e.g., user tapped manual recovery scan), also inspects
     *                            recent messages from the last 2 hours regardless of watermark,
     *                            still protected 100% by Receipt Ledger + SmsDedup + PendingQueue + AutoWalletDb.
     * @param burstLookbackMs     Optional tight lookback window (e.g. 5 minutes on post-broadcast check)
     *                            so a sibling SMS arriving in the exact same minute is caught even if
     *                            the watermark was uninitialized or advanced concurrently.
     */
    fun reconcileRecentInbox(
        context: Context,
        forceLookbackRecent: Boolean = false,
        drainSynchronously: Boolean = false,
        burstLookbackMs: Long = 0L
    ): ReconcileReport {
        val app = context.applicationContext
        if (!hasReadSmsPermission(app)) {
            return ReconcileReport(permissionMissing = true)
        }

        val candidates = mutableListOf<InboxSmsRow>()
        val walletSenders = runCatching {
            AutoWalletDb(app).use { db ->
                db.getAllWallets().filter { it.enabled }.map { it.normalizedSender }.toSet()
            }
        }.getOrDefault(emptySet())

        val now = System.currentTimeMillis()
        val effectiveBurstLookback = burstLookbackMs.coerceIn(0L, MAX_LOOKBACK_MS)
        val cutoffTime = when {
            forceLookbackRecent -> now - MAX_LOOKBACK_MS
            effectiveBurstLookback > 0L -> now - effectiveBurstLookback
            else -> now - MAX_LOOKBACK_MS
        }

        synchronized(lock) {
            val prefs = prefs(app)
            if (!prefs.getBoolean(KEY_INITIALIZED, false)) {
                val maxId = queryMaxInboxId(app)
                prefs.edit()
                    .putBoolean(KEY_INITIALIZED, true)
                    .putLong(KEY_LAST_INBOX_ID, maxId)
                    .commit()
                if (!forceLookbackRecent && effectiveBurstLookback <= 0L) {
                    return ReconcileReport(scanned = 0, recovered = 0)
                }
            }

            val lastId = prefs.getLong(KEY_LAST_INBOX_ID, 0L)
            val reconciledIds = loadReconciledIdsLocked(prefs)
            val receipts = loadReceiptsLocked(prefs, now)

            val selection: String
            val selectionArgs: Array<String>
            if (forceLookbackRecent || effectiveBurstLookback > 0L) {
                selection = "date >= ?"
                selectionArgs = arrayOf(cutoffTime.toString())
            } else {
                selection = "_id > ? AND date >= ?"
                selectionArgs = arrayOf(lastId.toString(), cutoffTime.toString())
            }

            val rows = queryInboxRows(app, selection, selectionArgs, limit = MAX_SCAN_ROWS)
            var highestId = lastId
            var skipped = 0

            for (row in rows) {
                if (row.id > highestId) highestId = row.id
                if (!isCandidateTrustedSender(row.address, walletSenders)) continue
                if (row.id.toString() in reconciledIds) {
                    skipped++
                    continue
                }

                val senderKey = canonicalSender(row.address, row.address)
                val hash = contentHash(senderKey, row.body)
                val matchedReceipt = findAndConsumeReceiptMatch(receipts, hash, row.dateSent, row.date)
                if (matchedReceipt != null) {
                    reconciledIds.add(row.id.toString())
                    skipped++
                    continue
                }

                // Mark as reconciled before releasing lock so concurrent scans never double-recover it.
                reconciledIds.add(row.id.toString())
                candidates.add(row)
            }

            saveReconciledIdsLocked(prefs, reconciledIds)
            if (highestId > lastId) {
                prefs.edit().putLong(KEY_LAST_INBOX_ID, highestId).commit()
            }

            if (candidates.isEmpty()) {
                return ReconcileReport(scanned = rows.size, recovered = 0, skippedAlreadyHandled = skipped)
            }
        }

        // Feed genuinely missed inbox messages through the exact same unified ingestion pipeline.
        var recoveredCount = 0
        for (row in candidates) {
            val resolvedSubId = row.subId?.takeIf { it >= 0 && it != SubscriptionManager.INVALID_SUBSCRIPTION_ID }
            val resolvedSim = resolvedSubId?.let { SimRouting.simFromSubscriptionId(app, it) }
                ?: run {
                    val active = SimRouting.activeSimSlots(app)
                    when {
                        active.size == 1 -> active.keys.first()
                        active.containsKey(SimRouting.SIM1) -> SimRouting.SIM1
                        else -> null
                    }
                }
            val effectiveSubId = resolvedSubId ?: resolvedSim?.let { sim ->
                SimRouting.resolveSubscriptionForSim(app, sim)
                    .takeIf { it.isValid && it.subscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID }
                    ?.subscriptionId
            }

            Log.w(
                TAG,
                "Recovering missed incoming SMS from inbox (_id=${row.id}, sender=${row.address}, sim=${resolvedSim ?: -1})"
            )
            val ingested = SmsReceiver.ingestIncomingSms(
                context = app,
                originating = row.address,
                displayOriginating = row.address,
                rawBody = row.body,
                smsTimestamp = if (row.dateSent > 0L) row.dateSent else row.date,
                resolvedSim = resolvedSim,
                resolvedSubId = effectiveSubId,
                drainSynchronously = drainSynchronously,
                sourceLabel = "استرداد تلقائي من صندوق الوارد"
            )
            if (ingested) {
                recoveredCount++
            }
        }

        return ReconcileReport(
            scanned = candidates.size,
            recovered = recoveredCount
        )
    }

    private data class InboxSmsRow(
        val id: Long,
        val address: String,
        val body: String,
        val date: Long,
        val dateSent: Long,
        val subId: Int?
    )

    private fun queryMaxInboxId(context: Context): Long {
        return runCatching {
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf("_id"),
                null,
                null,
                "_id DESC"
            )?.use { c ->
                if (c.moveToFirst()) c.getLong(0) else 0L
            } ?: 0L
        }.getOrDefault(0L)
    }

    private fun queryInboxRows(
        context: Context,
        selection: String,
        selectionArgs: Array<String>,
        limit: Int
    ): List<InboxSmsRow> {
        val out = mutableListOf<InboxSmsRow>()
        val cursor = runCatching {
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                null,
                selection,
                selectionArgs,
                "_id ASC"
            )
        }.getOrNull() ?: return out

        cursor.use { c ->
            val idIdx = c.getColumnIndex("_id")
            val addrIdx = c.getColumnIndex("address")
            val bodyIdx = c.getColumnIndex("body")
            val dateIdx = c.getColumnIndex("date")
            val dateSentIdx = c.getColumnIndex("date_sent")
            val subIdIdx = c.getColumnIndex("sub_id")
            if (idIdx < 0 || addrIdx < 0 || bodyIdx < 0 || dateIdx < 0) return out

            while (c.moveToNext() && out.size < limit) {
                val id = c.getLong(idIdx)
                val address = c.getString(addrIdx)?.trim().orEmpty()
                val body = c.getString(bodyIdx)?.trim().orEmpty()
                if (address.isBlank() || body.isBlank()) continue
                val date = c.getLong(dateIdx)
                val dateSent = if (dateSentIdx >= 0) c.getLong(dateSentIdx) else 0L
                val subId = if (subIdIdx >= 0 && !c.isNull(subIdIdx)) c.getInt(subIdIdx) else null
                out.add(InboxSmsRow(id, address, body, date, dateSent, subId))
            }
        }
        return out
    }

    private fun isCandidateTrustedSender(address: String, walletSenders: Set<String>): Boolean {
        val normLegacy = address.trim().lowercase(Locale.ROOT).replace(" ", "").replace("-", "")
        if (normLegacy == "jaib" || normLegacy == "jawali") return true
        val normWallet = WalletMessageParser.normalizeSenderAddress(address)
        return normWallet.isNotBlank() && normWallet in walletSenders
    }

    private fun canonicalSender(originating: String, displayOriginating: String): String {
        val primary = originating.ifBlank { displayOriginating }
        return primary.trim().lowercase(Locale.ROOT).replace(" ", "").replace("-", "")
    }

    private fun contentHash(senderKey: String, rawBody: String): String {
        val normBody = SmsReceiver.normalizeTextForMatching(rawBody)
        val raw = "$senderKey|$normBody"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    private fun findAndConsumeReceiptMatch(
        receipts: List<ReceiptEntry>,
        hash: String,
        dateSent: Long,
        date: Long
    ): ReceiptEntry? {
        for (entry in receipts) {
            if (entry.matched || entry.contentHash != hash) continue
            val sentClose = dateSent > 0L && entry.smsTimestamp > 0L &&
                kotlin.math.abs(entry.smsTimestamp - dateSent) <= SAME_MESSAGE_DATE_SENT_TOLERANCE_MS
            val dateClose = date > 0L &&
                (kotlin.math.abs(entry.receivedAtMs - date) <= SAME_MESSAGE_RECEIPT_TOLERANCE_MS ||
                    (entry.smsTimestamp > 0L && kotlin.math.abs(entry.smsTimestamp - date) <= SAME_MESSAGE_RECEIPT_TOLERANCE_MS))
            if (sentClose || dateClose) {
                entry.matched = true
                return entry
            }
        }
        return null
    }

    private fun hasReadSmsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(StorageConstants.PREF_INBOX_RECONCILER, Context.MODE_PRIVATE)

    private fun loadReceiptsLocked(prefs: android.content.SharedPreferences, now: Long): MutableList<ReceiptEntry> {
        val raw = prefs.getString(KEY_RECEIPTS, "").orEmpty()
        if (raw.isBlank()) return mutableListOf()
        val out = mutableListOf<ReceiptEntry>()
        raw.split(";").forEach { token ->
            val p = token.split(",")
            if (p.size == 3) {
                val hash = p[0]
                val ts = p[1].toLongOrNull() ?: 0L
                val recv = p[2].toLongOrNull() ?: 0L
                if (hash.isNotBlank() && now - recv <= RECEIPT_WINDOW_MS) {
                    out.add(ReceiptEntry(hash, ts, recv))
                }
            }
        }
        return out
    }

    private fun saveReceiptsLocked(prefs: android.content.SharedPreferences, entries: List<ReceiptEntry>, now: Long) {
        val trimmed = entries.filter { now - it.receivedAtMs <= RECEIPT_WINDOW_MS }.takeLast(MAX_RECEIPTS)
        val serialized = trimmed.joinToString(";") { "${it.contentHash},${it.smsTimestamp},${it.receivedAtMs}" }
        prefs.edit().putString(KEY_RECEIPTS, serialized).commit()
    }

    private fun loadReconciledIdsLocked(prefs: android.content.SharedPreferences): MutableSet<String> {
        return prefs.getStringSet(KEY_RECONCILED_IDS, emptySet())?.toMutableSet() ?: mutableSetOf()
    }

    private fun saveReconciledIdsLocked(prefs: android.content.SharedPreferences, ids: Set<String>) {
        val capped = if (ids.size > 200) {
            ids.mapNotNull { it.toLongOrNull() }.sortedDescending().take(200).map { it.toString() }.toSet()
        } else {
            ids
        }
        prefs.edit().putStringSet(KEY_RECONCILED_IDS, capped).commit()
    }
}
