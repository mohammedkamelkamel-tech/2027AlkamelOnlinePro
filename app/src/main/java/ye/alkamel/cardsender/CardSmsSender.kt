package ye.alkamel.cardsender

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log

/** Submits a card SMS and reports the device/network send result asynchronously. */
data class CardSendResult(val success: Boolean, val error: String = "")

/**
 * Single source of truth for loading and formatting SIM 1 / SIM 2 card SMS templates.
 * Preserves any non-blank user-saved custom template while gracefully falling back to
 * [StorageConstants.DEFAULT_CARD_SMS_TEMPLATE] when unset or blank.
 */
object CardMessageTemplates {
    const val DEFAULT_TEMPLATE: String = StorageConstants.DEFAULT_CARD_SMS_TEMPLATE
    const val MAX_LENGTH: Int = StorageConstants.MAX_CARD_SMS_TEMPLATE_LENGTH

    fun loadForSim(context: Context, sim: Int): String {
        val prefs = context.getSharedPreferences(StorageConstants.PREF_MESSAGE_SETTINGS, Context.MODE_PRIVATE)
        val simKey = if (SimRouting.normalizeSim(sim) == SimRouting.SIM2) "template_sim2" else "template_sim1"
        return prefs.getString(simKey, null)?.takeIf { it.isNotBlank() }
            ?: prefs.getString("template", null)?.takeIf { it.isNotBlank() }
            ?: DEFAULT_TEMPLATE
    }

    fun formatCardSms(
        rawTemplate: String,
        amount: Int,
        card: String,
        messageSuffix: String = ""
    ): String {
        val rendered = rawTemplate
            .replace("\\r\\n", "\n")
            .replace("\\n", "\n")
            .replace("{السعر}", amount.toString())
        val maxPrefix = (54 - card.length).coerceAtLeast(0)
        val safePrefix = safeTruncateUtf16(rendered, maxPrefix)
        return safePrefix + card + messageSuffix
    }

    private fun safeTruncateUtf16(value: String, maxChars: Int): String {
        if (maxChars <= 0) return ""
        if (value.length <= maxChars) return value
        // Avoid splitting a UTF-16 surrogate pair (such as the 👈 emoji) at the boundary.
        val end = if (Character.isHighSurrogate(value[maxChars - 1])) maxChars - 1 else maxChars
        return value.substring(0, end.coerceAtLeast(0))
    }
}

object CardSmsSender {
    fun send(
        context: Context,
        phone: String,
        card: String,
        amount: Int,
        subscriptionId: Int,
        queueId: String,
        messageSuffix: String = "",
        sim: Int? = null,
        attempt: Int = 0
    ): CardSendResult = try {
        val effectiveSim = sim?.let { SimRouting.normalizeSim(it) }
            ?: SimRouting.simFromSubscriptionId(context, subscriptionId)
            ?: SimRouting.SIM1
        val savedTemplate = CardMessageTemplates.loadForSim(context, effectiveSim)
        val message = CardMessageTemplates.formatCardSms(savedTemplate, amount, card, messageSuffix)
        sendTracked(context, phone, message, effectiveSim, subscriptionId, queueId, attempt)
    } catch (e: Exception) {
        Log.e("AlKamelCardSender", "SMS submission failed", e)
        CardSendResult(false, e.message ?: "تعذر إرسال الرسالة")
    }

    fun sendNotice(
        context: Context,
        phone: String,
        message: String,
        subscriptionId: Int,
        queueId: String,
        sim: Int? = null,
        attempt: Int = 0
    ): CardSendResult {
        val effectiveSim = sim?.let { SimRouting.normalizeSim(it) }
            ?: SimRouting.simFromSubscriptionId(context, subscriptionId)
            ?: SimRouting.SIM1
        return sendTracked(context, phone, message, effectiveSim, subscriptionId, queueId, attempt)
    }

    /**
     * Immediately resends an already-dispensed card recorded in [OperationLog] (when no longer in PendingQueue)
     * through the isolated per-SIM [SmsDispatchEngine], tracking delivery via [SmsSentReceiver].
     */
    fun resendRecordedCard(
        context: Context,
        operationId: String,
        phone: String,
        card: String,
        amount: Int,
        sim: Int,
        subscriptionId: Int = android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID
    ): CardSendResult {
        val normalizedSim = SimRouting.normalizeSim(sim)
        val savedTemplate = CardMessageTemplates.loadForSim(context, normalizedSim)
        val message = CardMessageTemplates.formatCardSms(savedTemplate, amount, card)
        val resendNonce = System.currentTimeMillis()
        return SmsDispatchEngine.submitTrackedSms(
            context = context,
            phone = phone,
            message = message,
            requestedSim = normalizedSim,
            providedSubscriptionId = subscriptionId,
            trackingId = "resend:$operationId:$resendNonce",
            attempt = 0
        ) { partIndex, partCount, _ ->
            Intent(context, SmsSentReceiver::class.java).apply {
                action = "${StorageConstants.ACTION_PREFIX}.SMS_RESEND.$operationId.$resendNonce.$partIndex"
                putExtra(SmsSentReceiver.EXTRA_RESEND_OP_ID, operationId)
                putExtra(SmsSentReceiver.EXTRA_RESEND_PHONE, phone)
                putExtra(SmsSentReceiver.EXTRA_RESEND_CARD, card)
                putExtra(SmsSentReceiver.EXTRA_RESEND_AMOUNT, amount)
                putExtra(SmsSentReceiver.EXTRA_RESEND_SIM, normalizedSim)
                putExtra(SmsSentReceiver.EXTRA_PART_INDEX, partIndex)
                putExtra(SmsSentReceiver.EXTRA_PART_COUNT, partCount)
            }
        }
    }

    private fun sendTracked(
        context: Context,
        phone: String,
        message: String,
        sim: Int,
        subscriptionId: Int,
        queueId: String,
        attempt: Int
    ): CardSendResult = SmsDispatchEngine.submitTrackedSms(
        context = context,
        phone = phone,
        message = message,
        requestedSim = sim,
        providedSubscriptionId = subscriptionId,
        trackingId = "queue:$queueId",
        attempt = attempt
    ) { partIndex, partCount, currentAttempt ->
        Intent(context, SmsSentReceiver::class.java).apply {
            action = "${StorageConstants.ACTION_PREFIX}.SMS_SENT.$queueId.$currentAttempt.$partIndex"
            putExtra(SmsSentReceiver.EXTRA_QUEUE_ID, queueId)
            putExtra(SmsSentReceiver.EXTRA_PART_INDEX, partIndex)
            putExtra(SmsSentReceiver.EXTRA_PART_COUNT, partCount)
            putExtra(SmsSentReceiver.EXTRA_ATTEMPT, currentAttempt)
            putExtra(SmsSentReceiver.EXTRA_RESEND_SIM, SimRouting.normalizeSim(sim))
        }
    }
}
