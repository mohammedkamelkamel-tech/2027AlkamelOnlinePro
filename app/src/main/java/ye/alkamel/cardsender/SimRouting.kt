package ye.alkamel.cardsender

import android.content.Context
import android.content.Intent
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.util.Log

/**
 * Result of resolving the system's active default SMS route.
 * Always valid on single/default-SIM operation; falls back safely to [SmsManager.getDefault].
 */
data class SimResolutionResult(
    val sim: Int = SimRouting.DEFAULT_SIM,
    val subscriptionId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID,
    val matchedActiveSim: Boolean = true,
    val errorMessage: String? = null
) {
    val isValid: Boolean get() = errorMessage == null
}

/**
 * Single-SIM / Default-SIM SMS routing helper for «الكامل اونلاين برو».
 *
 * Uses the system's default SMS subscriptionId (when available) or [SmsManager.getDefault]
 * with full null-safety across Android API 24–35 and zero dual-SIM / SIM 2 logic.
 */
object SimRouting {
    private const val TAG = "AlKamelSimRouting"
    const val DEFAULT_SIM = 1
    const val SIM1 = DEFAULT_SIM

    private val SUBSCRIPTION_ID_EXTRAS = listOf(
        SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
        "subscription",
        "subId",
        "sub_id",
        "android.telephony.extra.SUBSCRIPTION_ID"
    )

    fun normalizeSim(sim: Int = DEFAULT_SIM): Int = DEFAULT_SIM

    /** Returns the system's active default SMS subscriptionId, or INVALID_SUBSCRIPTION_ID if unavailable. */
    fun defaultSmsSubscriptionId(): Int {
        val subId = runCatching { SubscriptionManager.getDefaultSmsSubscriptionId() }
            .getOrDefault(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        return if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && subId >= 0) {
            subId
        } else {
            SubscriptionManager.INVALID_SUBSCRIPTION_ID
        }
    }

    /** Extracts a valid subscriptionId from an incoming SMS intent if present, otherwise null. */
    fun subscriptionIdFromIntent(intent: Intent?): Int? {
        val extras = intent?.extras ?: return null
        for (key in SUBSCRIPTION_ID_EXTRAS) {
            if (!extras.containsKey(key)) continue
            @Suppress("DEPRECATION")
            val value = readIntExtraCompat(extras.get(key)) ?: continue
            if (value != SubscriptionManager.INVALID_SUBSCRIPTION_ID && value >= 0) {
                return value
            }
        }
        return null
    }

    /** Incoming SMS always routes through the system default SIM without multi-SIM filtering. */
    fun simFromIntent(context: Context, intent: Intent?): Int = DEFAULT_SIM

    fun simFromIntent(intent: Intent?): Int = DEFAULT_SIM

    fun simFromSubscriptionId(context: Context, subscriptionId: Int): Int = DEFAULT_SIM

    /**
     * Resolves the active default SMS subscriptionId without dual-SIM restrictions.
     */
    fun resolveSubscriptionForSim(context: Context, requestedSim: Int = DEFAULT_SIM): SimResolutionResult {
        val defaultSubId = defaultSmsSubscriptionId()
        return SimResolutionResult(
            sim = DEFAULT_SIM,
            subscriptionId = defaultSubId,
            matchedActiveSim = defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID
        )
    }

    /**
     * Resolves the subscriptionId to use for outgoing SMS: prefers the active system default
     * SMS subscriptionId (or a valid providedSubscriptionId), safely falling back to SmsManager.getDefault().
     */
    fun resolveForSending(
        context: Context,
        requestedSim: Int = DEFAULT_SIM,
        providedSubscriptionId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID
    ): SimResolutionResult {
        val defaultSubId = defaultSmsSubscriptionId()
        val effectiveSubId = when {
            defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID -> defaultSubId
            providedSubscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && providedSubscriptionId >= 0 ->
                providedSubscriptionId
            else -> SubscriptionManager.INVALID_SUBSCRIPTION_ID
        }
        return SimResolutionResult(
            sim = DEFAULT_SIM,
            subscriptionId = effectiveSubId,
            matchedActiveSim = effectiveSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID
        )
    }

    /**
     * Returns an [SmsManager] for the active default SMS subscription, with safe null-checked
     * fallback to [SmsManager.getDefault] on all Android versions.
     */
    @Suppress("DEPRECATION")
    fun smsManagerForSubscription(
        context: Context,
        subscriptionId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID
    ): SmsManager {
        val targetSubId = if (subscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && subscriptionId >= 0) {
            subscriptionId
        } else {
            defaultSmsSubscriptionId()
        }
        if (targetSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && targetSubId >= 0) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val created = runCatching {
                    context.getSystemService(SmsManager::class.java)?.createForSubscriptionId(targetSubId)
                }.getOrNull()
                if (created != null) {
                    logRoute("createForSubscriptionId", targetSubId, created)
                    return created
                }
            }
            val legacy = runCatching { SmsManager.getSmsManagerForSubscriptionId(targetSubId) }.getOrNull()
            if (legacy != null) {
                logRoute("getSmsManagerForSubscriptionId", targetSubId, legacy)
                return legacy
            }
        }
        val fallback = defaultSmsManager(context)
        logRoute("defaultSmsManager", targetSubId, fallback)
        return fallback
    }

    @Suppress("DEPRECATION")
    fun defaultSmsManager(context: Context): SmsManager {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val sys = runCatching { context.getSystemService(SmsManager::class.java) }.getOrNull()
            if (sys != null) return sys
        }
        return SmsManager.getDefault()
    }

    private fun logRoute(api: String, requestedSubId: Int, manager: SmsManager) {
        runCatching {
            val actualSubId = manager.subscriptionId
            Log.i(TAG, "SmsManager via $api: requestedSubId=$requestedSubId actualSubId=$actualSubId")
        }
    }

    private fun readIntExtraCompat(raw: Any?): Int? = when (raw) {
        is Int -> raw
        is Long -> raw.toInt()
        is Short -> raw.toInt()
        is String -> raw.trim().toIntOrNull()
        else -> null
    }

    fun label(sim: Int = DEFAULT_SIM): String = "الشريحة الافتراضية"
}
