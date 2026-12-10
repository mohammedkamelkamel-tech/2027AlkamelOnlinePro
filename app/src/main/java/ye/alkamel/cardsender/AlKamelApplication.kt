package ye.alkamel.cardsender

import android.app.Application
import android.util.Log

/**
 * Application entry point ensuring storage directories, verified SIM cache,
 * and background queue watchdog are ready even on cold background launches
 * (SMS broadcasts, sent callbacks, WorkManager, or boot) when no Activity UI is open.
 */
class AlKamelApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        runCatching {
            CardStore.initializeFiles(this)
            SimRouting.activeSimSlots(this)
            IncomingSmsReconciler.ensureWatermarkInitialized(this)
            if (AlKamelBackgroundService.shouldRun(this)) {
                CardQueueFlushWorker.ensureWatchdogScheduled(this)
            }
            ContestManager.evaluateAndSettleExpired(this)
            ContestManager.scheduleBackgroundSettlement(this)
        }.onFailure { err ->
            Log.w("AlKamelApp", "Background bootstrap skipped: ${err.message}")
        }
    }
}
