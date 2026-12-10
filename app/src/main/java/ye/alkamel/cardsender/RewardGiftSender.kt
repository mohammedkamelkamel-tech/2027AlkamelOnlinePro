package ye.alkamel.cardsender

import android.app.PendingIntent
import android.content.Context
import android.content.Intent

object RewardGiftSender {
    fun send(context: Context, gift: RewardManager.Gift): Boolean = try {
        val requiredCount = RewardManager.rules(context).firstOrNull { it.id == gift.ruleId }?.requiredCount ?: 10
        val message = "🎁 هدية من شبكة الكامل\nبعد شراء( $requiredCount ) كروت\nرقم الكرت😘${gift.card}"
        val sendResult = SmsDispatchEngine.submitTrackedSms(
            context = context,
            phone = gift.phone,
            message = message,
            requestedSim = gift.sim,
            providedSubscriptionId = gift.subscriptionId,
            trackingId = "gift:${gift.id}",
            attempt = 0
        ) { index, partCount, _ ->
            Intent(context, RewardGiftSentReceiver::class.java).apply {
                action = "${StorageConstants.ACTION_PREFIX}.GIFT_SENT.${gift.id}.$index"
                putExtra("gift_id", gift.id)
                putExtra("part_index", index)
                putExtra("part_count", partCount)
            }
        }
        if (!sendResult.success) {
            RewardManager.cancelGiftSubmission(context, gift.id)
            false
        } else {
            true
        }
    } catch (_: Exception) {
        RewardManager.cancelGiftSubmission(context, gift.id)
        false
    }
}
