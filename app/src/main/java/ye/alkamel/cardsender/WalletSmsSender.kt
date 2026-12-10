package ye.alkamel.cardsender

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.util.Log

/** Transport abstraction for submitting wallet auto-transfer SMS (allows deterministic testing). */
internal interface WalletSmsTransport {
    fun send(
        context: Context,
        phone: String,
        message: String,
        subscriptionId: Int,
        operationUid: String
    ): CardSendResult
}

internal object DefaultWalletSmsTransport : WalletSmsTransport {
    override fun send(
        context: Context,
        phone: String,
        message: String,
        subscriptionId: Int,
        operationUid: String
    ): CardSendResult {
        val simHint = SimRouting.simFromSubscriptionId(context, subscriptionId) ?: SimRouting.SIM1
        return sendForSim(context, phone, message, simHint, subscriptionId, operationUid, attempt = 0)
    }

    internal fun sendForSim(
        context: Context,
        phone: String,
        message: String,
        sim: Int,
        subscriptionId: Int,
        operationUid: String,
        attempt: Int
    ): CardSendResult = SmsDispatchEngine.submitTrackedSms(
        context = context,
        phone = phone,
        message = message,
        requestedSim = sim,
        providedSubscriptionId = subscriptionId,
        trackingId = "wallet:$operationUid",
        attempt = attempt
    ) { partIndex, partCount, currentAttempt ->
        Intent(context, WalletSmsSentReceiver::class.java).apply {
            action = "${StorageConstants.ACTION_PREFIX}.WALLET_SMS_SENT.$operationUid.$currentAttempt.$partIndex"
            putExtra(WalletSmsSentReceiver.EXTRA_OPERATION_UID, operationUid)
            putExtra(WalletSmsSentReceiver.EXTRA_PART_INDEX, partIndex)
            putExtra(WalletSmsSentReceiver.EXTRA_PART_COUNT, partCount)
            putExtra(WalletSmsSentReceiver.EXTRA_ATTEMPT, currentAttempt)
            putExtra(WalletSmsSentReceiver.EXTRA_SIM, SimRouting.normalizeSim(sim))
        }
    }
}

/**
 * Formats and dispatches card SMS for Auto Wallet transfers using the app's existing
 * card message template settings via the isolated per-SIM [SmsDispatchEngine].
 */
object WalletSmsSender {
    @Volatile
    internal var transport: WalletSmsTransport = DefaultWalletSmsTransport

    fun buildCardMessage(
        context: Context,
        card: String,
        amount: Int,
        sim: Int,
        messageSuffix: String = ""
    ): String {
        val savedTemplate = CardMessageTemplates.loadForSim(context, sim)
        return CardMessageTemplates.formatCardSms(savedTemplate, amount, card, messageSuffix)
    }

    fun sendCard(
        context: Context,
        phone: String,
        card: String,
        amount: Int,
        sim: Int,
        subscriptionId: Int,
        operationUid: String,
        messageSuffix: String = "",
        attempt: Int = 0
    ): CardSendResult {
        val message = buildCardMessage(context, card, amount, sim, messageSuffix)
        val activeTransport = transport
        return if (activeTransport === DefaultWalletSmsTransport) {
            DefaultWalletSmsTransport.sendForSim(context, phone, message, sim, subscriptionId, operationUid, attempt)
        } else {
            activeTransport.send(context, phone, message, subscriptionId, operationUid)
        }
    }

    fun sendNotice(
        context: Context,
        phone: String,
        message: String,
        subscriptionId: Int,
        operationUid: String,
        sim: Int = SimRouting.SIM1,
        attempt: Int = 0
    ): CardSendResult {
        val activeTransport = transport
        return if (activeTransport === DefaultWalletSmsTransport) {
            DefaultWalletSmsTransport.sendForSim(context, phone, message, sim, subscriptionId, operationUid, attempt)
        } else {
            activeTransport.send(context, phone, message, subscriptionId, operationUid)
        }
    }
}
