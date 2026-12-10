package ye.alkamel.cardsender

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

import android.util.Log
import java.util.concurrent.Executors

class RewardGiftSentReceiver : BroadcastReceiver() {
    companion object {
        private val executor = Executors.newSingleThreadExecutor()
    }

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("gift_id") ?: return
        val index = intent.getIntExtra("part_index", 0)
        val count = intent.getIntExtra("part_count", 1)
        val sendResultCode = resultCode
        val app = context.applicationContext
        val pendingResult = goAsync()
        if (pendingResult == null) {
            CardStore.initializeFiles(app)
            handleSentCallback(app, id, index, count, sendResultCode)
            return
        }
        executor.execute {
            val wakeLock = BackgroundWakeLock.acquire(app, "alkamel:reward_sms_sent", 15_000L)
            try {
                CardStore.initializeFiles(app)
                handleSentCallback(app, id, index, count, sendResultCode)
            } catch (e: Exception) {
                Log.e("AlKamelCardSender", "RewardGiftSentReceiver callback error", e)
            } finally {
                BackgroundWakeLock.release(wakeLock)
                pendingResult.finish()
            }
        }
    }

    private fun handleSentCallback(context: Context, id: String, index: Int, count: Int, sendResultCode: Int) {
        val prefs = context.getSharedPreferences(StorageConstants.PREF_REWARD_SMS_PARTS, Context.MODE_PRIVATE)
        val key = "parts_$id"
        if (sendResultCode != Activity.RESULT_OK || count < 1 || index !in 0 until count) {
            prefs.edit().remove(key).commit()
            RewardManager.finishGift(context, id, false)
            return
        }
        val received = prefs.getStringSet(key, emptySet())?.toMutableSet() ?: mutableSetOf()
        if (!received.add(index.toString())) return
        if (received.size >= count) {
            prefs.edit().remove(key).commit()
            RewardManager.finishGift(context, id, true)
        } else prefs.edit().putStringSet(key, received).commit()
    }
}
