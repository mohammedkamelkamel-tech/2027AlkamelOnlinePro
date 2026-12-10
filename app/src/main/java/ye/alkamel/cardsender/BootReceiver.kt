package ye.alkamel.cardsender

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.util.concurrent.Executors

class BootReceiver : BroadcastReceiver() {
    companion object {
        private const val TAG = "AlKamelCardSender"
        private val executor = Executors.newSingleThreadExecutor()
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED
        ) {
            return
        }
        val app = context.applicationContext
        val pendingResult = goAsync()
        if (pendingResult == null) {
            runBootRecovery(app)
            return
        }
        executor.execute {
            val wakeLock = BackgroundWakeLock.acquire(app, "alkamel:boot_receiver", 30_000L)
            try {
                runBootRecovery(app)
            } catch (e: Exception) {
                Log.e(TAG, "BootReceiver background recovery error", e)
            } finally {
                BackgroundWakeLock.release(wakeLock)
                pendingResult.finish()
            }
        }
    }

    internal fun runBootRecovery(app: Context) {
        runCatching {
            CardStore.initializeFiles(app)
            runCatching { SimRouting.activeSimSlots(app) }
            WalletTransferEngine.reconcileInterruptedOperations(app, forceAll = true)
            AlKamelBackgroundService.syncWithServiceControl(app)
            if (ServiceControl.isEnabled(app)) {
                CardQueueFlushWorker.ensureWatchdogScheduled(app)
                CardQueueFlushWorker.schedule(app)
            }
            ContestManager.evaluateAndSettleExpired(app)
            ContestManager.scheduleBackgroundSettlement(app)
        }.onFailure { err ->
            Log.e(TAG, "BootReceiver recovery step failed", err)
        }
        Log.i(TAG, "Device rebooted; background service, queue watchdog, and SMS receiver are ready.")
    }
}