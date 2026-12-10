package ye.alkamel.cardsender

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Result of resolving an Android subscriptionId for an explicitly requested SIM slot (SIM 1 or SIM 2).
 * [isValid] is true only when [errorMessage] is null.
 */
data class SimResolutionResult(
    val sim: Int,
    val subscriptionId: Int,
    val matchedActiveSim: Boolean,
    val errorMessage: String? = null
) {
    val isValid: Boolean get() = errorMessage == null
}

/**
 * Display-safe metadata for an active physical SIM slot (SIM 1 = slot 0, SIM 2 = slot 1).
 */
data class ActiveSimSlotInfo(
    val sim: Int,
    val slotIndex: Int,
    val subscriptionId: Int,
    val carrierLabel: String
)

/**
 * Single source of truth for SIM 1 (slot 0) and SIM 2 (slot 1) routing across all incoming
 * and outgoing SMS flows (Quick Send, Transfers, Auto Wallets, Loans, Reward Gifts, Notices).
 *
 * Guarantees:
 * - SIM 1 strictly maps to simSlotIndex == 0; SIM 2 strictly maps to simSlotIndex == 1.
 * - Never silently falls back to the opposite SIM or system default SMS SIM on multi-SIM devices
 *   when the requested slot cannot be positively resolved.
 * - Uses API 31+ SmsManager.createForSubscriptionId(subId) with subscriptionId verification and
 *   safe fallback to SmsManager.getSmsManagerForSubscriptionId(subId).
 */
object SimRouting {
    private const val TAG = "AlKamelSimRouting"
    private const val KEY_CACHED_SIM1_SUB = "verified_sim1_sub_id"
    private const val KEY_CACHED_SIM2_SUB = "verified_sim2_sub_id"
    const val SIM1 = 1
    const val SIM2 = 2

    private val SUBSCRIPTION_ID_EXTRAS = listOf(
        SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
        "subscription",
        "subId",
        "sub_id",
        "android.telephony.extra.SUBSCRIPTION_ID"
    )

    private val SLOT_INDEX_EXTRAS = listOf(
        "android.telephony.extra.SLOT_INDEX",
        "slotIndex",
        "slot",
        "slot_id",
        "simSlot",
        "phone",
        "com.android.phone.extra.slot"
    )

    fun normalizeSim(sim: Int): Int = if (sim == SIM2) SIM2 else SIM1

    fun slotIndexForSim(sim: Int): Int = if (normalizeSim(sim) == SIM2) 1 else 0

    fun simFromSlotIndex(slot: Int): Int? = when (slot) {
        0 -> SIM1
        1 -> SIM2
        else -> null
    }

    fun hasPhoneStatePermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Returns active SIM 1 / SIM 2 metadata mapped by 1-based SIM number (1 or 2) when
     * READ_PHONE_STATE is granted and Telephony exposes active subscriptions.
     */
    fun activeSimSlots(context: Context): Map<Int, ActiveSimSlotInfo> {
        val activeList = activeSubscriptionsOrNull(context).orEmpty()
        if (activeList.isEmpty()) return emptyMap()
        val result = LinkedHashMap<Int, ActiveSimSlotInfo>(2)
        for (sim in listOf(SIM1, SIM2)) {
            val slot = slotIndexForSim(sim)
            val info = findSubscriptionForSlot(context, activeList, slot) ?: continue
            val display = info.displayName?.toString()?.trim().orEmpty()
            val carrier = info.carrierName?.toString()?.trim().orEmpty()
            val label = display.ifBlank { carrier }
            result[sim] = ActiveSimSlotInfo(
                sim = sim,
                slotIndex = slot,
                subscriptionId = info.subscriptionId,
                carrierLabel = label
            )
        }
        return result
    }

    /** Extracts a positive/valid subscriptionId from an incoming SMS_RECEIVED intent across Android & OEMs. */
    fun subscriptionIdFromIntent(intent: Intent): Int? {
        val extras = intent.extras ?: return null
        for (key in SUBSCRIPTION_ID_EXTRAS) {
            if (!extras.containsKey(key)) continue
            val value = readIntExtraCompat(extras.get(key)) ?: continue
            if (value != SubscriptionManager.INVALID_SUBSCRIPTION_ID && value >= 0) {
                return value
            }
        }
        return null
    }

    /** Resolves SIM1/SIM2 from an incoming intent using context-backed SubscriptionManager first. */
    fun simFromIntent(context: Context, intent: Intent): Int? {
        val subId = subscriptionIdFromIntent(intent)
        if (subId != null) {
            simFromSubscriptionId(context, subId)?.let { return it }
        }
        return simFromIntent(intent)
    }

    /** Backward-compatible overload without Context; resolves subscription slot then standard 0-based slot extras. */
    fun simFromIntent(intent: Intent): Int? {
        val subId = subscriptionIdFromIntent(intent)
        if (subId != null) {
            val slot = staticSlotIndexForSubscription(subId)
            simFromSlotIndex(slot)?.let { return it }
        }
        val extras = intent.extras ?: return null
        for (key in SLOT_INDEX_EXTRAS) {
            if (!extras.containsKey(key)) continue
            val slot = readIntExtraCompat(extras.get(key)) ?: continue
            simFromSlotIndex(slot)?.let { return it }
        }
        // Only consult OEM "sim_id" when no subscription extra was present, because some OEMs
        // store a 1-based subscription ID in sim_id.
        if (subId == null && extras.containsKey("sim_id")) {
            val legacySlot = readIntExtraCompat(extras.get("sim_id"))
            if (legacySlot != null) {
                simFromSlotIndex(legacySlot)?.let { return it }
            }
        }
        return null
    }

    /** Extracts physical SIM slot ONLY from explicit 0-based slot extras (never sim_id or subId). */
    fun explicitSlotSimFromIntent(intent: Intent): Int? {
        val extras = intent.extras ?: return null
        for (key in SLOT_INDEX_EXTRAS) {
            if (!extras.containsKey(key)) continue
            val slot = readIntExtraCompat(extras.get(key)) ?: continue
            simFromSlotIndex(slot)?.let { return it }
        }
        return null
    }

    /**
     * Records a verified physical (SIM -> subscriptionId) binding from an incoming broadcast
     * that explicitly carried both a valid subscriptionId and a matching physical slot extra.
     */
    internal fun rememberIncomingIntentBinding(context: Context, sim: Int, subscriptionId: Int) {
        if (subscriptionId == SubscriptionManager.INVALID_SUBSCRIPTION_ID || subscriptionId < 0) return
        val normalizedSim = normalizeSim(sim)
        val otherSlot = if (normalizedSim == SIM2) 0 else 1
        if (staticSlotIndexForSubscription(subscriptionId) == otherSlot) return
        rememberVerifiedSimSubscription(context, normalizedSim, subscriptionId)
    }

    /** Maps a known Android subscriptionId back to SIM1 (slot 0) or SIM2 (slot 1), or null if unknown. */
    @SuppressLint("MissingPermission")
    fun simFromSubscriptionId(context: Context, subscriptionId: Int): Int? {
        if (subscriptionId == SubscriptionManager.INVALID_SUBSCRIPTION_ID || subscriptionId < 0) return null
        if (hasPhoneStatePermission(context)) {
            val subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            if (subMgr != null) {
                runCatching {
                    subMgr.getActiveSubscriptionInfo(subscriptionId)?.let { info ->
                        simFromSlotIndex(info.simSlotIndex)?.let { matchedSim ->
                            rememberVerifiedSimSubscription(context, matchedSim, subscriptionId)
                            return matchedSim
                        }
                    }
                    val activeList = subMgr.activeSubscriptionInfoList
                    if (!activeList.isNullOrEmpty()) {
                        updateCacheFromActiveList(context, activeList)
                        activeList.firstOrNull { it.subscriptionId == subscriptionId }?.let { info ->
                            simFromSlotIndex(info.simSlotIndex)?.let { return it }
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        for (slot in 0..1) {
                            val ids = subMgr.getSubscriptionIds(slot)
                            if (ids != null && subscriptionId in ids) {
                                simFromSlotIndex(slot)?.let { matchedSim ->
                                    rememberVerifiedSimSubscription(context, matchedSim, subscriptionId)
                                    return matchedSim
                                }
                            }
                        }
                    }
                }
            }
        }
        val staticSlot = staticSlotIndexForSubscription(subscriptionId)
        simFromSlotIndex(staticSlot)?.let { return it }
        if (hasPhoneStatePermission(context)) {
            return cachedSimForSubscriptionId(context, subscriptionId)
        }
        return null
    }

    /**
     * Resolves the exact Android subscriptionId for an explicitly chosen SIM (SIM1 -> slot 0, SIM2 -> slot 1).
     * Never silently falls back to the opposite SIM or system default SMS SIM on a multi-SIM device.
     */
    @SuppressLint("MissingPermission")
    fun resolveSubscriptionForSim(context: Context, requestedSim: Int): SimResolutionResult {
        val sim = normalizeSim(requestedSim)
        val targetSlot = slotIndexForSim(sim)

        // 1) Primary: Query active subscriptions directly by simSlotIndex (requires READ_PHONE_STATE).
        val activeList = activeSubscriptionsOrNull(context)
        if (activeList != null) {
            val directMatch = findSubscriptionForSlot(context, activeList, targetSlot)
            if (directMatch != null) {
                return SimResolutionResult(
                    sim = sim,
                    subscriptionId = directMatch.subscriptionId,
                    matchedActiveSim = true
                )
            }
            if (activeList.isNotEmpty()) {
                // Real device has active SIM(s), but the requested slot has NO active SIM.
                // Never silently send from the other SIM!
                return SimResolutionResult(
                    sim = sim,
                    subscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                    matchedActiveSim = false,
                    errorMessage = "الشريحة ${label(sim)} غير نشطة أو غير مدرجة حالياً؛ تم إيقاف الإرسال لمنع الإرسال من الشريحة الأخرى"
                )
            }
        }

        // 1b) Secondary Telephony slot API (API 29+): directly query SubscriptionManager.getSubscriptionIds(slotIndex)
        //     when activeSubscriptionInfoList was empty/null despite READ_PHONE_STATE being granted.
        val slotApiSubId = findSubscriptionIdViaSlotApi(context, targetSlot)
        if (slotApiSubId != null) {
            return SimResolutionResult(
                sim = sim,
                subscriptionId = slotApiSubId,
                matchedActiveSim = true
            )
        }

        // 1c) Background OEM fallback (e.g. MIUI/HyperOS hiding activeSubscriptionInfoList while UI is closed):
        //     ONLY consult previously verified slot bindings when READ_PHONE_STATE is still granted and
        //     live Telephony returned empty/null. Never guesses an unverified or opposite-slot subscription.
        if (activeList.isNullOrEmpty() && hasPhoneStatePermission(context)) {
            val otherSlot = if (targetSlot == 0) 1 else 0
            val cachedSubId = cachedVerifiedSubscriptionId(context, sim)
            if (cachedSubId != null && staticSlotIndexForSubscription(cachedSubId) != otherSlot) {
                Log.i(TAG, "Using verified cached subscriptionId=$cachedSubId for ${label(sim)} while active list unavailable in background")
                return SimResolutionResult(
                    sim = sim,
                    subscriptionId = cachedSubId,
                    matchedActiveSim = true
                )
            }
        }

        // 2) Inspect system default SMS subscriptionId, strictly verifying its physical slot index.
        val defaultSubId = runCatching { SubscriptionManager.getDefaultSmsSubscriptionId() }
            .getOrDefault(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        val defaultSlot = if (defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && defaultSubId >= 0) {
            staticSlotIndexForSubscription(defaultSubId)
        } else {
            -1
        }

        if (defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && defaultSubId >= 0) {
            if (defaultSlot == targetSlot) {
                return SimResolutionResult(
                    sim = sim,
                    subscriptionId = defaultSubId,
                    matchedActiveSim = true
                )
            }
            if (defaultSlot == 0 || defaultSlot == 1) {
                // Default SMS SIM is explicitly known to be the OPPOSITE slot!
                val otherLabel = label(simFromSlotIndex(defaultSlot) ?: SIM2)
                return SimResolutionResult(
                    sim = sim,
                    subscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                    matchedActiveSim = false,
                    errorMessage = "يلزم منح صلاحية «الهاتف» لتحديد ${label(sim)} بدقة ومنع الإرسال من الشريحة الافتراضية ($otherLabel)"
                )
            }
        }

        // 3) Strict Dual-SIM safety guard:
        //    On ANY multi-SIM device, if targetSlot could NOT be positively matched above
        //    (whether READ_PHONE_STATE is denied OR an OEM privacy mode like MIUI/HyperOS returned
        //    an empty subscription list), NEVER fall back to defaultSmsSubscriptionId!
        if (isMultiSimDevice(context)) {
            val reason = if (!hasPhoneStatePermission(context)) {
                "يلزم منح صلاحية «الهاتف» (قراءة حالة الشرائح) لاختيار ${label(sim)} بدقة ومنع الإرسال من الشريحة الأخرى"
            } else {
                "تعذر تحديد الشريحة ${label(sim)} من النظام؛ تحقق من صلاحية «الهاتف / معلومات الجهاز» وأن ${label(sim)} مفعّلة لمنع الإرسال من الشريحة الأخرى"
            }
            return SimResolutionResult(
                sim = sim,
                subscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                matchedActiveSim = false,
                errorMessage = reason
            )
        }

        // 4) Single-SIM / single-modem test environment fallback (no dual-SIM conflict possible).
        val fallbackSubId = if (defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && defaultSubId >= 0) {
            defaultSubId
        } else {
            SubscriptionManager.INVALID_SUBSCRIPTION_ID
        }
        return SimResolutionResult(
            sim = sim,
            subscriptionId = fallbackSubId,
            matchedActiveSim = false
        )
    }

    /**
     * Verifies and resolves the exact subscriptionId to use right before dispatching an SMS for [requestedSim].
     * If [providedSubscriptionId] is invalid, stale, or points to the WRONG slot, re-resolves strictly
     * from the requested physical slot instead of sending on the wrong SIM.
     */
    fun resolveForSending(
        context: Context,
        requestedSim: Int,
        providedSubscriptionId: Int
    ): SimResolutionResult {
        val sim = normalizeSim(requestedSim)
        val targetSlot = slotIndexForSim(sim)
        val activeList = activeSubscriptionsOrNull(context)

        // When active SIM info is available, ALWAYS verify against the real active slot mapping.
        if (!activeList.isNullOrEmpty()) {
            val matchingProvided = activeList.firstOrNull {
                it.subscriptionId == providedSubscriptionId && it.simSlotIndex == targetSlot
            }
            if (matchingProvided != null) {
                return SimResolutionResult(sim, matchingProvided.subscriptionId, matchedActiveSim = true)
            }
            // Provided subId was invalid, stale, or belonged to the opposite slot -> bind strictly to targetSlot!
            val slotMatch = findSubscriptionForSlot(context, activeList, targetSlot)
            return if (slotMatch != null) {
                SimResolutionResult(sim, slotMatch.subscriptionId, matchedActiveSim = true)
            } else {
                SimResolutionResult(
                    sim = sim,
                    subscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                    matchedActiveSim = false,
                    errorMessage = "الشريحة ${label(sim)} غير نشطة حالياً؛ تم إيقاف الإرسال لمنع الإرسال من الشريحة الأخرى"
                )
            }
        }

        // Try API 29+ direct physical-slot subscription lookup before trusting any cached subId.
        val slotApiSubId = findSubscriptionIdViaSlotApi(context, targetSlot)
        if (slotApiSubId != null) {
            return SimResolutionResult(sim, slotApiSubId, matchedActiveSim = true)
        }

        // Background OEM fallback: when activeSubscriptionInfoList is hidden in background (e.g. MIUI/HyperOS
        // with app UI closed) and READ_PHONE_STATE is still granted, honor the verified slot cache strictly.
        if (activeList.isNullOrEmpty() && hasPhoneStatePermission(context)) {
            val otherSim = if (sim == SIM2) SIM1 else SIM2
            val otherSlot = if (targetSlot == 0) 1 else 0
            val cachedSubForSim = cachedVerifiedSubscriptionId(context, sim)
            val cachedSubForOther = cachedVerifiedSubscriptionId(context, otherSim)
            if (providedSubscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && providedSubscriptionId >= 0) {
                if (cachedSubForSim != null &&
                    providedSubscriptionId == cachedSubForSim &&
                    staticSlotIndexForSubscription(providedSubscriptionId) != otherSlot
                ) {
                    return SimResolutionResult(sim, providedSubscriptionId, matchedActiveSim = true)
                }
                if (cachedSubForOther != null && providedSubscriptionId == cachedSubForOther) {
                    return if (cachedSubForSim != null && staticSlotIndexForSubscription(cachedSubForSim) != otherSlot) {
                        SimResolutionResult(sim, cachedSubForSim, matchedActiveSim = true)
                    } else {
                        SimResolutionResult(
                            sim = sim,
                            subscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                            matchedActiveSim = false,
                            errorMessage = "معرّف الإرسال لا يطابق ${label(sim)} (يطابق ${label(otherSim)})؛ تم إيقاف الإرسال لمنع الخطأ"
                        )
                    }
                }
            }
            if (cachedSubForSim != null && staticSlotIndexForSubscription(cachedSubForSim) != otherSlot) {
                Log.i(TAG, "Using verified cached subscriptionId=$cachedSubForSim for ${label(sim)} during background send")
                return SimResolutionResult(sim, cachedSubForSim, matchedActiveSim = true)
            }
        }

        // Active SIM list unavailable (permission denied, OEM privacy blank list, or single-SIM test env).
        if (providedSubscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && providedSubscriptionId >= 0) {
            val providedSlot = staticSlotIndexForSubscription(providedSubscriptionId)
            if (providedSlot == targetSlot) {
                return SimResolutionResult(
                    sim = sim,
                    subscriptionId = providedSubscriptionId,
                    matchedActiveSim = true
                )
            }
            if (providedSlot == 0 || providedSlot == 1) {
                // Provided subscriptionId is proven to belong to the opposite SIM slot!
                val otherLabel = label(simFromSlotIndex(providedSlot) ?: SIM2)
                return SimResolutionResult(
                    sim = sim,
                    subscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
                    matchedActiveSim = false,
                    errorMessage = "معرّف الإرسال لا يطابق ${label(sim)} (يطابق $otherLabel)؛ يرجى منح صلاحية «الهاتف» وإعادة المحاولة"
                )
            }
            // Slot could not be verified statically: only allow on single-SIM devices/tests;
            // on dual-SIM devices, fall through to strict resolveSubscriptionForSim which blocks guessing.
            if (!isMultiSimDevice(context)) {
                return SimResolutionResult(
                    sim = sim,
                    subscriptionId = providedSubscriptionId,
                    matchedActiveSim = false
                )
            }
        }

        return resolveSubscriptionForSim(context, sim)
    }

    /**
     * Returns an [SmsManager] strictly bound to [subscriptionId] using API 31+ createForSubscriptionId,
     * verifying the returned manager's subscriptionId matches [subscriptionId] and falling back to
     * SmsManager.getSmsManagerForSubscriptionId(subscriptionId) on OEM quirks or pre-API 31 devices.
     */
    @Suppress("DEPRECATION")
    fun smsManagerForSubscription(context: Context, subscriptionId: Int): SmsManager {
        if (subscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && subscriptionId >= 0) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val created = runCatching {
                    context.getSystemService(SmsManager::class.java)?.createForSubscriptionId(subscriptionId)
                }.getOrNull()
                if (created != null && runCatching { created.subscriptionId }.getOrDefault(subscriptionId) == subscriptionId) {
                    logRoute("createForSubscriptionId", subscriptionId, created)
                    return created
                }
            }
            val legacy = SmsManager.getSmsManagerForSubscriptionId(subscriptionId)
            logRoute("getSmsManagerForSubscriptionId", subscriptionId, legacy)
            return legacy
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { context.getSystemService(SmsManager::class.java) }.getOrNull() ?: SmsManager.getDefault()
        } else {
            SmsManager.getDefault()
        }
    }

    private fun logRoute(api: String, requestedSubId: Int, manager: SmsManager) {
        runCatching {
            val actualSubId = manager.subscriptionId
            val defaultSubId = SubscriptionManager.getDefaultSmsSubscriptionId()
            Log.i(TAG, "SmsManager via $api: requestedSubId=$requestedSubId actualSubId=$actualSubId defaultSmsSubId=$defaultSubId")
        }
    }

    @SuppressLint("MissingPermission")
    private fun activeSubscriptionsOrNull(context: Context): List<SubscriptionInfo>? {
        if (!hasPhoneStatePermission(context)) return null
        val subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            ?: return null
        val list = runCatching { subMgr.activeSubscriptionInfoList }.getOrNull()
        if (!list.isNullOrEmpty()) {
            updateCacheFromActiveList(context, list)
        }
        return list
    }

    @SuppressLint("MissingPermission")
    private fun findSubscriptionForSlot(
        context: Context,
        activeList: List<SubscriptionInfo>,
        targetSlot: Int
    ): SubscriptionInfo? {
        // Iterate activeSubscriptionInfoList directly first (most consistent across Android 12-15 & OEMs),
        // preferring non-opportunistic subscriptions for the physical slot.
        val matchingInList = activeList.filter {
            it.simSlotIndex == targetSlot &&
                it.subscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID &&
                it.subscriptionId >= 0
        }
        if (matchingInList.isNotEmpty()) {
            val primary = matchingInList.firstOrNull { info ->
                Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !info.isOpportunistic
            }
            return primary ?: matchingInList.first()
        }
        val subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
        val direct = runCatching { subMgr?.getActiveSubscriptionInfoForSimSlotIndex(targetSlot) }.getOrNull()
        if (direct != null &&
            direct.simSlotIndex == targetSlot &&
            direct.subscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID &&
            direct.subscriptionId >= 0
        ) {
            return direct
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private fun findSubscriptionIdViaSlotApi(context: Context, targetSlot: Int): Int? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        if (!hasPhoneStatePermission(context)) return null
        val subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            ?: return null
        val ids = runCatching { subMgr.getSubscriptionIds(targetSlot) }.getOrNull() ?: return null
        val otherSlot = if (targetSlot == 0) 1 else 0
        val matched = ids.firstOrNull { candidate ->
            candidate != SubscriptionManager.INVALID_SUBSCRIPTION_ID &&
                candidate >= 0 &&
                staticSlotIndexForSubscription(candidate) != otherSlot
        }
        if (matched != null) {
            simFromSlotIndex(targetSlot)?.let { rememberVerifiedSimSubscription(context, it, matched) }
        }
        return matched
    }

    private val cacheLock = Any()

    private fun cachePrefs(context: Context) =
        context.applicationContext.getSharedPreferences(StorageConstants.PREF_SIM_ROUTING_CACHE, Context.MODE_PRIVATE)

    private fun updateCacheFromActiveList(context: Context, activeList: List<SubscriptionInfo>) {
        if (activeList.isEmpty()) return
        val sim1Sub = findSubscriptionForSlot(context, activeList, 0)?.subscriptionId
        val sim2Sub = findSubscriptionForSlot(context, activeList, 1)?.subscriptionId
        synchronized(cacheLock) {
            val editor = cachePrefs(context).edit()
            if (sim1Sub != null && sim1Sub >= 0) editor.putInt(KEY_CACHED_SIM1_SUB, sim1Sub)
            else editor.remove(KEY_CACHED_SIM1_SUB)
            if (sim2Sub != null && sim2Sub >= 0) editor.putInt(KEY_CACHED_SIM2_SUB, sim2Sub)
            else editor.remove(KEY_CACHED_SIM2_SUB)
            editor.commit()
        }
    }

    private fun rememberVerifiedSimSubscription(context: Context, sim: Int, subscriptionId: Int) {
        if (subscriptionId == SubscriptionManager.INVALID_SUBSCRIPTION_ID || subscriptionId < 0) return
        synchronized(cacheLock) {
            val prefs = cachePrefs(context)
            val key = if (normalizeSim(sim) == SIM2) KEY_CACHED_SIM2_SUB else KEY_CACHED_SIM1_SUB
            val otherKey = if (normalizeSim(sim) == SIM2) KEY_CACHED_SIM1_SUB else KEY_CACHED_SIM2_SUB
            val editor = prefs.edit().putInt(key, subscriptionId)
            if (prefs.getInt(otherKey, SubscriptionManager.INVALID_SUBSCRIPTION_ID) == subscriptionId) {
                editor.remove(otherKey)
            }
            editor.commit()
        }
    }

    private fun cachedVerifiedSubscriptionId(context: Context, sim: Int): Int? = synchronized(cacheLock) {
        val prefs = cachePrefs(context)
        val key = if (normalizeSim(sim) == SIM2) KEY_CACHED_SIM2_SUB else KEY_CACHED_SIM1_SUB
        val otherKey = if (normalizeSim(sim) == SIM2) KEY_CACHED_SIM1_SUB else KEY_CACHED_SIM2_SUB
        val subId = prefs.getInt(key, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        if (subId == SubscriptionManager.INVALID_SUBSCRIPTION_ID || subId < 0) return@synchronized null
        val otherSubId = prefs.getInt(otherKey, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        if (otherSubId == subId) return@synchronized null
        subId
    }

    private fun cachedSimForSubscriptionId(context: Context, subscriptionId: Int): Int? {
        if (subscriptionId == SubscriptionManager.INVALID_SUBSCRIPTION_ID || subscriptionId < 0) return null
        val sim1Sub = cachedVerifiedSubscriptionId(context, SIM1)
        val sim2Sub = cachedVerifiedSubscriptionId(context, SIM2)
        return when {
            sim1Sub == subscriptionId && sim2Sub != subscriptionId -> SIM1
            sim2Sub == subscriptionId && sim1Sub != subscriptionId -> SIM2
            else -> null
        }
    }

    @Suppress("DEPRECATION")
    private fun isMultiSimDevice(context: Context): Boolean {
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                tm.activeModemCount >= 2
            } else {
                tm.phoneCount >= 2
            }
        }.getOrDefault(false)
    }

    private fun staticSlotIndexForSubscription(subscriptionId: Int): Int {
        if (subscriptionId == SubscriptionManager.INVALID_SUBSCRIPTION_ID || subscriptionId < 0) return -1
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { SubscriptionManager.getSlotIndex(subscriptionId) }.getOrDefault(-1)
        } else {
            -1
        }
    }

    private fun readIntExtraCompat(raw: Any?): Int? = when (raw) {
        is Int -> raw
        is Long -> raw.toInt()
        is Short -> raw.toInt()
        is String -> raw.trim().toIntOrNull()
        else -> null
    }

    fun label(sim: Int): String = if (sim == SIM2) "SIM2" else "SIM1"
}
