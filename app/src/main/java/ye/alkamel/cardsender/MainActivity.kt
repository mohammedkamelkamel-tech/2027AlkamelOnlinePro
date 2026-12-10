package ye.alkamel.cardsender

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import ye.alkamel.cardsender.licensing.Ed25519LicenseVerifier
import ye.alkamel.cardsender.licensing.LicenseState
import ye.alkamel.cardsender.licensing.LicenseType
import ye.alkamel.cardsender.licensing.OfflineLicenseManager
import ye.alkamel.cardsender.ui.components.SafetyConfirmDialog
import ye.alkamel.cardsender.ui.navigation.AlKamelNavHost
import ye.alkamel.cardsender.ui.screens.OfflineLicenseScreen
import ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Entry point for «الكامل-مبيعات» (ye.alkamel.sales).
 * Sets up Arabic RTL configuration, edge-to-edge Compose UI, independent WorkManager
 * schedules, storage initialization, runtime permissions, and offline device-bound license gate.
 */
class MainActivity : ComponentActivity() {

    private var licenseState by mutableStateOf<LicenseState>(LicenseState.Unlicensed(""))
    private var showBatteryDialog by mutableStateOf(false)
    private var darkThemeState by mutableStateOf(true)
    private var initializedAfterActivation = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { /* Permissions state is checked dynamically by receivers and queue processor. */ }

    override fun attachBaseContext(newBase: Context) {
        val locale = Locale("ar")
        Locale.setDefault(locale)
        val config = Configuration(newBase.resources.configuration).apply {
            setLocale(locale)
            setLayoutDirection(locale)
        }
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    private fun applySystemBarStyle(dark: Boolean) {
        val style = if (dark) {
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        }
        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        darkThemeState = ye.alkamel.cardsender.ui.theme.ThemePreference.isDarkMode(this)
        applySystemBarStyle(darkThemeState)
        super.onCreate(savedInstanceState)

        licenseState = OfflineLicenseManager.getLicenseState(this)
        if (licenseState is LicenseState.Active) {
            initializeOperationalEngine()
        }

        setContent {
            AlKamelSalesTheme(
                darkTheme = darkThemeState,
                onToggleTheme = { dark ->
                    darkThemeState = dark
                    ye.alkamel.cardsender.ui.theme.ThemePreference.setDarkMode(this@MainActivity, dark)
                    applySystemBarStyle(dark)
                }
            ) {
                val activeLicense = licenseState as? LicenseState.Active
                if (activeLicense == null) {
                    OfflineLicenseScreen(
                        licenseState = licenseState,
                        onActivated = { active ->
                            val message = when (active.type) {
                                LicenseType.LIFETIME ->
                                    "تم تفعيل التطبيق مدى الحياة على هذا الجهاز"
                                LicenseType.EXPIRING -> {
                                    val dateLabel = active.expiryDateCompact
                                        ?.let { Ed25519LicenseVerifier.formatDisplayDate(it) }
                                        .orEmpty()
                                    if (dateLabel.isNotBlank()) {
                                        "تم تفعيل التطبيق بنجاح حتى تاريخ $dateLabel"
                                    } else {
                                        "تم تفعيل التطبيق بنجاح على هذا الجهاز"
                                    }
                                }
                            }
                            Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                            licenseState = active
                            initializeOperationalEngine()
                        }
                    )
                } else {
                    LaunchedEffect(Unit) {
                        initializeOperationalEngine()
                    }
                    AlKamelNavHost()
                    if (showBatteryDialog) {
                        SafetyConfirmDialog(
                            title = "تنبيه مهم",
                            message = "يجب تفعيل العمل في الخلفية لضمان عمل «الكامل اونلاين برو» واستقبال الرسائل عند إغلاق الشاشة.",
                            confirmLabel = "فتح إعدادات الخلفية",
                            dismissLabel = "لاحقًا",
                            onConfirm = {
                                showBatteryDialog = false
                                BackgroundHelper.openBatteryOptimizationSettings(this@MainActivity)
                            },
                            onDismiss = { showBatteryDialog = false }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        licenseState = OfflineLicenseManager.getLicenseState(this)
        val savedDark = ye.alkamel.cardsender.ui.theme.ThemePreference.isDarkMode(this)
        if (savedDark != darkThemeState) {
            darkThemeState = savedDark
            applySystemBarStyle(savedDark)
        }
        if (licenseState is LicenseState.Active) {
            runCatching { SimRouting.activeSimSlots(this) }
            AlKamelBackgroundService.syncWithServiceControl(this)
            CardQueueProcessor.process(this)
            runCatching { ContestManager.evaluateAndSettleExpired(this) }
            runCatching { ContestManager.scheduleBackgroundSettlement(this) }
        }
    }

    private fun initializeOperationalEngine() {
        if (initializedAfterActivation) return
        initializedAfterActivation = true

        setupBackupSchedule()
        setupSmsArchiveSchedules()
        requestRequiredPermissions()
        CardStore.initializeFiles(this)
        runCatching { SimRouting.activeSimSlots(this) }
        runCatching {
            WalletTransferEngine.reconcileInterruptedOperations(this, forceAll = false)
        }
        AlKamelBackgroundService.syncWithServiceControl(this)
        CardQueueProcessor.process(this)
        runCatching { ContestManager.evaluateAndSettleExpired(this) }
        runCatching { ContestManager.scheduleBackgroundSettlement(this) }

        val noticePrefs = getSharedPreferences(StorageConstants.PREF_BACKGROUND_NOTICE, MODE_PRIVATE)
        if (!noticePrefs.getBoolean("shown", false)) {
            noticePrefs.edit().putBoolean("shown", true).commit()
            if (!BackgroundHelper.isIgnoringBatteryOptimizations(this)) {
                showBatteryDialog = true
            }
        }
    }

    private fun setupSmsArchiveSchedules() {
        SmsArchiveDb(this).close()
        val sync = PeriodicWorkRequestBuilder<SmsArchiveSyncWorker>(6, TimeUnit.HOURS).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            StorageConstants.WORK_SMS_ARCHIVE_SYNC,
            ExistingPeriodicWorkPolicy.KEEP,
            sync
        )
        val backup = PeriodicWorkRequestBuilder<SmsArchiveBackupWorker>(24, TimeUnit.HOURS).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            StorageConstants.WORK_SMS_ARCHIVE_BACKUP,
            ExistingPeriodicWorkPolicy.KEEP,
            backup
        )
    }

    private fun setupBackupSchedule() {
        val request = PeriodicWorkRequestBuilder<BackupWorker>(12, TimeUnit.HOURS).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            StorageConstants.WORK_FULL_BACKUP,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    private fun requestRequiredPermissions() {
        val needed = mutableListOf(
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_SMS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.READ_PHONE_STATE
        )
        if (Build.VERSION.SDK_INT >= 33) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }
}
