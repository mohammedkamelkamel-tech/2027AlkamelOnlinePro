package ye.alkamel.cardsender

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import android.util.Log

import java.util.concurrent.Executors

class LoanSmsSentReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_PART_INDEX = "loan_part_index"
        const val EXTRA_PART_COUNT = "loan_part_count"
        private val executor = Executors.newSingleThreadExecutor()
    }

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("loan_id") ?: return
        val phone = intent.getStringExtra("loan_phone").orEmpty()
        val card = intent.getStringExtra("loan_card").orEmpty()
        val sim = intent.getIntExtra("loan_sim", 1)
        val amount = intent.getIntExtra("loan_amount", LoanManager.LOAN_AMOUNT).takeIf { it > 0 } ?: LoanManager.LOAN_AMOUNT
        val partIndex = intent.getIntExtra(EXTRA_PART_INDEX, 0)
        val partCount = intent.getIntExtra(EXTRA_PART_COUNT, 1)
        val sendResultCode = resultCode
        val app = context.applicationContext
        val pendingResult = goAsync()
        if (pendingResult == null) {
            CardStore.initializeFiles(app)
            handleSentCallback(app, id, phone, card, sim, amount, sendResultCode, partIndex, partCount)
            return
        }
        executor.execute {
            val wakeLock = BackgroundWakeLock.acquire(app, "alkamel:loan_sms_sent", 15_000L)
            try {
                CardStore.initializeFiles(app)
                handleSentCallback(app, id, phone, card, sim, amount, sendResultCode, partIndex, partCount)
            } catch (e: Exception) {
                Log.e("AlKamelLoan", "LoanSmsSentReceiver callback error", e)
            } finally {
                BackgroundWakeLock.release(wakeLock)
                pendingResult.finish()
            }
        }
    }

    internal fun handleSentCallback(
        context: Context,
        id: String,
        phone: String,
        card: String,
        sim: Int,
        amount: Int,
        sendResultCode: Int,
        partIndex: Int = 0,
        partCount: Int = 1
    ) {
        val prefs = context.getSharedPreferences(StorageConstants.PREF_SMS_SENT_PARTS, Context.MODE_PRIVATE)
        val key = "loan_parts_$id"
        if (!LoanManager.isPendingRequest(context, id)) {
            prefs.edit().remove(key).commit()
            return
        }
        if (sendResultCode != Activity.RESULT_OK || partCount < 1 || partIndex !in 0 until partCount) {
            prefs.edit().remove(key).commit()
            LoanManager.finishRequest(context, id, false)
            Log.w("AlKamelLoan", "Loan SMS failed for $phone; card stays locked in global ledger (amount=$amount, result=$sendResultCode)")
            return
        }
        if (partCount > 1) {
            val received = prefs.getStringSet(key, emptySet())?.toMutableSet() ?: mutableSetOf()
            if (!received.add(partIndex.toString())) return
            if (received.size < partCount) {
                prefs.edit().putStringSet(key, received).commit()
                return
            }
            prefs.edit().remove(key).commit()
        } else {
            prefs.edit().remove(key).commit()
        }
        if (card.isNotBlank()) {
            CardStore.deleteCard(context, amount, card, sim)
            CardStore.markCardPermanentlyConsumed(context, card)
        }
        LoanManager.finishRequest(context, id, true)
        Log.i("AlKamelLoan", "Loan SMS confirmed for $phone (amount=$amount)")
    }
}
