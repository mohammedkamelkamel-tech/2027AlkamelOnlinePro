package ye.alkamel.cardsender.licensing

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import ye.alkamel.cardsender.BuildConfig
import java.net.URLEncoder

/**
 * Outcome of attempting to launch a pre-formatted activation request via WhatsApp.
 */
sealed class WhatsAppLaunchResult {
    data class LaunchedDirect(val packageName: String, val message: String) : WhatsAppLaunchResult()
    data class LaunchedChooser(val candidatePackages: List<String>, val message: String) : WhatsAppLaunchResult()
    data class FallbackShareSheet(val message: String) : WhatsAppLaunchResult()
    data class CopiedToClipboardOnly(val message: String) : WhatsAppLaunchResult()
}

/**
 * Formats and safely launches offline license activation requests via WhatsApp
 * (supporting standard WhatsApp, WhatsApp Business, dual/multiple WhatsApp installs,
 * and safe fallback when WhatsApp is not installed).
 */
object WhatsAppActivationHelper {

    const val APP_NAME_AR = "الكامل اونلاين برو"
    const val PKG_WHATSAPP = "com.whatsapp"
    const val PKG_WHATSAPP_BUSINESS = "com.whatsapp.w4b"

    /**
     * Optional international vendor WhatsApp number (digits only, e.g. "9677XXXXXXXX").
     * When blank, WhatsApp opens cleanly to let the user select the vendor chat with the
     * formatted activation request message ready to send.
     */
    const val DEFAULT_VENDOR_PHONE = ""

    private val WHATSAPP_PACKAGES = listOf(PKG_WHATSAPP, PKG_WHATSAPP_BUSINESS)

    /**
     * Builds the structured Arabic activation request message containing the app name,
     * Device ID, and requested license type (LIFETIME or EXPIRING).
     */
    fun buildActivationRequestMessage(
        deviceId: String,
        requestedType: LicenseType,
        appVersion: String = BuildConfig.VERSION_NAME
    ): String {
        val typeDisplay = when (requestedType) {
            LicenseType.LIFETIME -> "مدى الحياة (LIFETIME)"
            LicenseType.EXPIRING -> "مدة محددة (EXPIRING)"
        }
        return buildString {
            appendLine("السلام عليكم، أرغب في تفعيل تطبيق «$APP_NAME_AR»")
            appendLine("• التطبيق: $APP_NAME_AR (v$appVersion)")
            appendLine("• معرّف الجهاز (Device ID): $deviceId")
            append("• نوع الترخيص المطلوب: $typeDisplay")
        }
    }

    /**
     * Finds all installed WhatsApp packages on this device that can handle the request intent
     * (including standard WhatsApp, WhatsApp Business, and any WhatsApp variant packages).
     */
    fun resolveInstalledWhatsAppPackages(
        context: Context,
        vendorPhone: String = DEFAULT_VENDOR_PHONE
    ): List<String> {
        val pm = context.packageManager
        val probeIntent = buildBaseIntent("probe", vendorPhone)
        val resolved = queryActivitiesCompat(pm, probeIntent)
            .mapNotNull { it.activityInfo?.packageName }
            .distinct()

        val matched = resolved.filter { pkg ->
            pkg in WHATSAPP_PACKAGES || pkg.contains("whatsapp", ignoreCase = true)
        }
        if (matched.isNotEmpty()) {
            // Keep canonical ordering: standard WhatsApp first, then WhatsApp Business, then others
            return matched.sortedBy { pkg ->
                when (pkg) {
                    PKG_WHATSAPP -> 0
                    PKG_WHATSAPP_BUSINESS -> 1
                    else -> 2
                }
            }
        }

        // Secondary explicit package check for OEMs with restricted implicit queries
        return WHATSAPP_PACKAGES.filter { pkg ->
            val explicit = buildBaseIntent("probe", vendorPhone).apply { setPackage(pkg) }
            queryActivitiesCompat(pm, explicit).isNotEmpty()
        }
    }

    /**
     * Launches WhatsApp directly when a single WhatsApp app is installed, displays a safe
     * chooser when multiple WhatsApp copies exist (e.g. WhatsApp + WhatsApp Business), or
     * copies the message and falls back gracefully when WhatsApp is unavailable.
     */
    fun launchActivationRequest(
        context: Context,
        deviceId: String,
        requestedType: LicenseType,
        vendorPhone: String = DEFAULT_VENDOR_PHONE
    ): WhatsAppLaunchResult {
        val message = buildActivationRequestMessage(
            deviceId = deviceId,
            requestedType = requestedType
        )
        val installedWhatsApps = resolveInstalledWhatsAppPackages(context, vendorPhone)

        // Case 1: Single WhatsApp installation -> open directly
        if (installedWhatsApps.size == 1) {
            val targetPkg = installedWhatsApps.first()
            val intent = buildBaseIntent(message, vendorPhone).apply {
                setPackage(targetPkg)
                applyNonActivityFlagsIfNeeded(context)
            }
            if (safeStartActivity(context, intent)) {
                return WhatsAppLaunchResult.LaunchedDirect(targetPkg, message)
            }
        }

        // Case 2: Multiple WhatsApp copies (e.g. WhatsApp + WhatsApp Business) -> explicit chooser
        if (installedWhatsApps.size > 1) {
            val targetedIntents = installedWhatsApps.map { pkg ->
                buildBaseIntent(message, vendorPhone).apply {
                    setPackage(pkg)
                }
            }
            val chooser = Intent.createChooser(targetedIntents.first(), "اختر نسخة واتساب").apply {
                if (targetedIntents.size > 1) {
                    putExtra(Intent.EXTRA_INITIAL_INTENTS, targetedIntents.drop(1).toTypedArray())
                }
                applyNonActivityFlagsIfNeeded(context)
            }
            if (safeStartActivity(context, chooser)) {
                return WhatsAppLaunchResult.LaunchedChooser(installedWhatsApps, message)
            }
        }

        // Case 3: WhatsApp not installed -> copy request text automatically & try system share fallback
        copyMessageToClipboard(context, message)

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "طلب تفعيل $APP_NAME_AR")
            putExtra(Intent.EXTRA_TEXT, message)
        }
        val shareHandlers = queryActivitiesCompat(context.packageManager, shareIntent)
        if (shareHandlers.isNotEmpty()) {
            val fallbackChooser = Intent.createChooser(shareIntent, "إرسال طلب التفعيل").apply {
                applyNonActivityFlagsIfNeeded(context)
            }
            if (safeStartActivity(context, fallbackChooser)) {
                return WhatsAppLaunchResult.FallbackShareSheet(message)
            }
        }

        return WhatsAppLaunchResult.CopiedToClipboardOnly(message)
    }

    internal fun buildBaseIntent(message: String, vendorPhone: String): Intent {
        val cleanPhone = vendorPhone.filter { it.isDigit() }
        return if (cleanPhone.isNotEmpty()) {
            val encoded = URLEncoder.encode(message, Charsets.UTF_8.name())
            Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?phone=$cleanPhone&text=$encoded"))
        } else {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, message)
            }
        }
    }

    private fun Intent.applyNonActivityFlagsIfNeeded(context: Context) {
        if (context !is Activity) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun safeStartActivity(context: Context, intent: Intent): Boolean {
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun copyMessageToClipboard(context: Context, message: String) {
        runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("طلب تفعيل $APP_NAME_AR", message))
        }
    }

    @Suppress("DEPRECATION")
    private fun queryActivitiesCompat(pm: PackageManager, intent: Intent) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
        } else {
            pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }
}
