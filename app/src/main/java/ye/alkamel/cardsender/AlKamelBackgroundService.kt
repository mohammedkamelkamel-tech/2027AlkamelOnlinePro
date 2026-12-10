package ye.alkamel.cardsender

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Lightweight partial WakeLock helper for broadcast receivers so incoming SMS transfers,
 * loan deductions, saved credit accounting, card dispensing, and SMS sent callbacks finish
 * cleanly even when the screen is off or the app UI has been closed.
 */
object BackgroundWakeLock {
    fun acquire(context: Context, tag: String, timeoutMs: Long): PowerManager.WakeLock? {
        return runCatching {
            val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                ?: return null
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag).apply {
                setReferenceCounted(false)
                acquire(timeoutMs.coerceIn(5_000L, 45_000L))
            }
        }.getOrNull()
    }

    fun release(wakeLock: PowerManager.WakeLock?) {
        runCatching {
            if (wakeLock != null && wakeLock.isHeld) {
                wakeLock.release()
            }
        }
    }
}

/**
 * Persistent Google-Play-compliant foreground service (foregroundServiceType="dataSync")
 * that keeps «الكامل-مبيعات» active in the background after the user closes or swipes away
 * the app UI, preventing OEM background killers (e.g. MIUI/HyperOS) from freezing SMS
 * transfer processing, loan settlement, saved credit accumulation, or card dispensing.
 */
class AlKamelBackgroundService : Service() {

    companion object {
        private const val TAG = "AlKamelBgService"
        private const val NOTIFICATION_ID = 4109
        private const val CHANNEL_ID = StorageConstants.CHANNEL_BACKGROUND_SERVICE

        fun shouldRun(context: Context): Boolean {
            val app = context.applicationContext
            return ServiceControl.isEnabled(app) && ye.alkamel.cardsender.licensing.OfflineLicenseManager.isLicensed(app)
        }

        fun startIfEnabled(context: Context) {
            val app = context.applicationContext
            if (!shouldRun(app)) return
            val intent = Intent(app, AlKamelBackgroundService::class.java)
            val started = runCatching {
                ContextCompat.startForegroundService(app, intent)
                true
            }.getOrElse { err ->
                Log.w(TAG, "Unable to start foreground service directly: ${err.message}")
                false
            }
            if (!started) {
                CardQueueFlushWorker.schedule(app)
            }
        }

        fun stop(context: Context) {
            val app = context.applicationContext
            runCatching {
                app.stopService(Intent(app, AlKamelBackgroundService::class.java))
            }
        }

        private val contestWakeLock = Any()
        private val contestScheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "alkamel-contest-scheduler").apply { isDaemon = true }
        }
        private var pendingContestWake: ScheduledFuture<*>? = null

        fun scheduleContestExpiryWake(context: Context, delayMs: Long) {
            val app = context.applicationContext
            synchronized(contestWakeLock) {
                pendingContestWake?.cancel(false)
                val safeDelay = delayMs.coerceAtLeast(0L)
                pendingContestWake = contestScheduler.schedule({
                    val wakeLock = BackgroundWakeLock.acquire(app, "alkamel:contest_expiry", 30_000L)
                    try {
                        CardStore.initializeFiles(app)
                        ContestManager.evaluateAndSettleExpired(app)
                    } catch (e: Exception) {
                        Log.e(TAG, "Scheduled contest expiry evaluation failed", e)
                    } finally {
                        BackgroundWakeLock.release(wakeLock)
                    }
                }, safeDelay, TimeUnit.MILLISECONDS)
            }
        }

        fun cancelContestExpiryWake() {
            synchronized(contestWakeLock) {
                pendingContestWake?.cancel(false)
                pendingContestWake = null
            }
        }

        fun syncWithServiceControl(context: Context) {
            val app = context.applicationContext
            if (shouldRun(app)) {
                CardQueueFlushWorker.ensureWatchdogScheduled(app)
                startIfEnabled(app)
                runCatching { ContestManager.scheduleBackgroundSettlement(app) }
            } else {
                CardQueueFlushWorker.cancelWatchdog(app)
                stop(app)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureForeground()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = applicationContext
        if (!shouldRun(app)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        ensureForeground()

        runCatching {
            CardStore.initializeFiles(app)
            SimRouting.activeSimSlots(app)
            IncomingSmsReconciler.ensureWatermarkInitialized(app)
            IncomingSmsReconciler.reconcileRecentInbox(app, drainSynchronously = false)
            WalletTransferEngine.reconcileInterruptedOperations(app, forceAll = false)
            CardQueueProcessor.process(app)
            ContestManager.evaluateAndSettleExpired(app)
            ContestManager.scheduleBackgroundSettlement(app)
        }.onFailure { err ->
            Log.e(TAG, "Error initializing background service cycle", err)
        }

        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        val app = applicationContext
        if (shouldRun(app)) {
            Log.i(TAG, "App UI removed from recents; continuing background processing")
            CardQueueFlushWorker.ensureWatchdogScheduled(app)
            CardQueueProcessor.process(app)
            CardQueueFlushWorker.schedule(app)
            runCatching { ContestManager.scheduleBackgroundSettlement(app) }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        super.onTimeout(startId, fgsType)
        val app = applicationContext
        Log.w(TAG, "Foreground service reached system dataSync timeout; handing off to WorkManager and stopping safely")
        cancelContestExpiryWake()
        if (shouldRun(app)) {
            CardQueueFlushWorker.ensureWatchdogScheduled(app)
            CardQueueFlushWorker.schedule(app)
            runCatching { ContestManager.scheduleBackgroundSettlement(app) }
        }
        stopSelf(startId)
    }

    private fun ensureForeground() {
        val notification = buildNotification()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed to enter foreground mode", err)
            stopSelf()
        }
    }

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "الخدمة الخلفية التلقائية",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "تشغيل استقبال التحويلات وسداد السلف وصرف الكروت عند إغلاق واجهة التطبيق"
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alkamel_service)
            .setContentTitle("الكامل اونلاين برو نشط في الخلفية")
            .setContentText("استقبال التحويلات، سداد السلف، الأرصدة الدائنة وصرف الكروت تلقائياً")
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentPendingIntent)
            .build()
    }
}

/**
 * WorkManager safety-net worker that guarantees any queued sales, loan settlements,
 * or credit-balance deliveries still complete even if a broadcast window ended early
 * or the OS stopped the foreground service while the UI was closed.
 */
class CardQueueFlushWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {

    companion object {
        private const val TAG = "AlKamelQueueWorker"

        fun schedule(context: Context) {
            val app = context.applicationContext
            runCatching {
                val request = OneTimeWorkRequestBuilder<CardQueueFlushWorker>()
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    .build()
                WorkManager.getInstance(app).enqueueUniqueWork(
                    StorageConstants.WORK_QUEUE_FLUSH,
                    ExistingWorkPolicy.REPLACE,
                    request
                )
            }.onFailure { err ->
                Log.w(TAG, "WorkManager queue flush schedule skipped: ${err.message}")
            }
        }

        fun ensureWatchdogScheduled(context: Context) {
            val app = context.applicationContext
            runCatching {
                val periodic = PeriodicWorkRequestBuilder<CardQueueFlushWorker>(15, TimeUnit.MINUTES)
                    .build()
                WorkManager.getInstance(app).enqueueUniquePeriodicWork(
                    StorageConstants.WORK_BACKGROUND_WATCHDOG,
                    ExistingPeriodicWorkPolicy.KEEP,
                    periodic
                )
            }.onFailure { err ->
                Log.w(TAG, "WorkManager watchdog schedule skipped: ${err.message}")
            }
        }

        fun cancelWatchdog(context: Context) {
            val app = context.applicationContext
            runCatching {
                WorkManager.getInstance(app).cancelUniqueWork(StorageConstants.WORK_BACKGROUND_WATCHDOG)
            }.onFailure { err ->
                Log.w(TAG, "WorkManager watchdog cancel skipped: ${err.message}")
            }
        }
    }

    override fun doWork(): Result {
        val app = applicationContext
        val wakeLock = BackgroundWakeLock.acquire(app, "alkamel:queue_worker", 30_000L)
        return try {
            CardStore.initializeFiles(app)
            runCatching { SimRouting.activeSimSlots(app) }
            runCatching { IncomingSmsReconciler.reconcileRecentInbox(app, drainSynchronously = true) }
            runCatching { WalletTransferEngine.reconcileInterruptedOperations(app, forceAll = false) }
            CardQueueProcessor.processBlocking(app)
            runCatching { ContestManager.evaluateAndSettleExpired(app) }
            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "Background queue flush worker failed", e)
            Result.retry()
        } finally {
            BackgroundWakeLock.release(wakeLock)
        }
    }
}
