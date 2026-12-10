package ye.alkamel.cardsender

import android.app.PendingIntent
import android.content.Context
import android.content.Intent

object UnavailableNoticeSender {
    fun send(context: Context, notice: UnavailableCardManager.Notice): Boolean {
        return try {
            val message = UnavailableCardManager.message(context).trim()
            if (message.isBlank()) {
                UnavailableCardManager.finish(context, notice.id, false)
                return false
            }
            val sendResult = SmsDispatchEngine.submitTrackedSms(
                context = context,
                phone = notice.phone,
                message = message,
                requestedSim = notice.sim,
                providedSubscriptionId = notice.subscriptionId,
                trackingId = "unavail:${notice.id}",
                attempt = 0
            ) { index, partCount, _ ->
                Intent(context, UnavailableNoticeSentReceiver::class.java).apply {
                    action = "${StorageConstants.ACTION_PREFIX}.UNAVAILABLE_SENT.${notice.id}.$index"
                    putExtra("notice_id", notice.id)
                    putExtra("part_index", index)
                    putExtra("part_count", partCount)
                }
            }
            if (!sendResult.success) {
                UnavailableCardManager.finish(context, notice.id, false)
                false
            } else {
                true
            }
        } catch (_: Exception) {
            UnavailableCardManager.finish(context, notice.id, false)
            false
        }
    }
}
