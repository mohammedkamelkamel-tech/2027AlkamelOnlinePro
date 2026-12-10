package ye.alkamel.cardsender

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import ye.alkamel.cardsender.licensing.DeviceIdProvider
import ye.alkamel.cardsender.licensing.Ed25519LicenseVerifier
import ye.alkamel.cardsender.licensing.LicenseActivationResult
import ye.alkamel.cardsender.licensing.LicenseFailureReason
import ye.alkamel.cardsender.licensing.LicenseState
import ye.alkamel.cardsender.licensing.LicenseType
import ye.alkamel.cardsender.licensing.OfflineLicenseManager
import ye.alkamel.cardsender.licensing.WhatsAppActivationHelper
import ye.alkamel.cardsender.licensing.WhatsAppLaunchResult
import ye.alkamel.cardsender.ui.screens.OfflineLicenseScreen
import ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class OfflineLicenseManagerRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var testKeyPair: Ed25519LicenseTestHelper.TestKeyPair

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        context.getSharedPreferences(StorageConstants.PREF_LICENSE, Context.MODE_PRIVATE)
            .edit().clear().commit()
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "A1B2C3D4E5F67890")
        testKeyPair = Ed25519LicenseTestHelper.generateEphemeralKeyPair()
        OfflineLicenseManager.verificationPublicKeyOverride = testKeyPair.publicKeyBytes
    }

    @After
    fun tearDown() {
        OfflineLicenseManager.verificationPublicKeyOverride = null
    }

    private fun registerWhatsAppHandler(packageName: String, activityName: String) {
        val spm = shadowOf(context.packageManager)
        val component = ComponentName(packageName, activityName)
        spm.addActivityIfNotPresent(component)
        val filter = IntentFilter(Intent.ACTION_SEND).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addDataType("text/plain")
        }
        spm.addIntentFilterForActivity(component, filter)
    }

    @Test
    fun `lifetime Ed25519 activation persists permanently across checks and rejects wrong device codes`() {
        assertFalse(OfflineLicenseManager.isLicensed(context))
        val deviceId = OfflineLicenseManager.getDeviceId(context)
        assertTrue(deviceId.matches(Regex("^[0-9A-F]{4}(-[0-9A-F]{4}){3}$")))

        // Code signed for a different device must fail
        val otherDeviceId = DeviceIdProvider.deriveFromSeed("OTHER_DEVICE_999")
        val wrongCode = Ed25519LicenseTestHelper.signLifetime(testKeyPair, otherDeviceId)
        val wrongResult = OfflineLicenseManager.activate(context, wrongCode)
        assertTrue(wrongResult is LicenseActivationResult.Failure)
        assertEquals(
            LicenseFailureReason.INVALID_SIGNATURE_OR_WRONG_DEVICE,
            (wrongResult as LicenseActivationResult.Failure).reason
        )
        assertFalse(OfflineLicenseManager.isLicensed(context))

        // Valid device-bound LIFETIME Ed25519 code activates and persists synchronously
        val validCode = Ed25519LicenseTestHelper.signLifetime(testKeyPair, deviceId)
        val successResult = OfflineLicenseManager.activate(context, validCode)
        assertTrue(successResult is LicenseActivationResult.Success)
        assertEquals(LicenseType.LIFETIME, (successResult as LicenseActivationResult.Success).state.type)
        assertTrue(OfflineLicenseManager.isLicensed(context))
        assertEquals("مفعّل مدى الحياة", OfflineLicenseManager.statusSummary(context))

        // If persisted file is copied onto another device (different ANDROID_ID), it is rejected
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "FFFF111122223333")
        val movedDeviceId = OfflineLicenseManager.getDeviceId(context)
        assertNotEquals(deviceId, movedDeviceId)
        assertFalse(OfflineLicenseManager.isLicensed(context))
        assertTrue(OfflineLicenseManager.getLicenseState(context) is LicenseState.DeviceMismatch)
    }

    @Test
    fun `expiring Ed25519 license activates, expires cleanly, guards against clock rollback, and upgrades to lifetime`() {
        val deviceId = OfflineLicenseManager.getDeviceId(context)
        val expiryDate = "20261220"
        val expiryEndMs = Ed25519LicenseVerifier.parseExpiryEndOfDayUtc(expiryDate)!!
        val fiveDaysBefore = expiryEndMs - (5L * 24L * 60L * 60L * 1000L)
        val twoDaysAfter = expiryEndMs + (2L * 24L * 60L * 60L * 1000L)

        val expCode = Ed25519LicenseTestHelper.signExpiring(testKeyPair, deviceId, expiryDate)
        val actResult = OfflineLicenseManager.activate(context, expCode, nowMillis = fiveDaysBefore)
        assertTrue(actResult is LicenseActivationResult.Success)
        assertTrue(OfflineLicenseManager.isLicensed(context, nowMillis = fiveDaysBefore))
        assertTrue(OfflineLicenseManager.statusSummary(context, nowMillis = fiveDaysBefore).contains("2026/12/20"))

        // Advance time past expiry -> automatically transitions to Expired
        val expiredState = OfflineLicenseManager.getLicenseState(context, nowMillis = twoDaysAfter)
        assertTrue(expiredState is LicenseState.Expired)
        assertFalse(OfflineLicenseManager.isLicensed(context, nowMillis = twoDaysAfter))
        assertTrue(OfflineLicenseManager.statusSummary(context, nowMillis = twoDaysAfter).contains("منتهي الصلاحية"))

        // Clock rollback > 48h while still before expiry triggers ClockTampered guard
        OfflineLicenseManager.clearLicense(context)
        assertTrue(OfflineLicenseManager.activate(context, expCode, nowMillis = fiveDaysBefore) is LicenseActivationResult.Success)
        val rolledBack3Days = fiveDaysBefore - (3L * 24L * 60L * 60L * 1000L)
        val tamperedState = OfflineLicenseManager.getLicenseState(context, nowMillis = rolledBack3Days)
        assertTrue(tamperedState is LicenseState.ClockTampered)
        assertFalse(OfflineLicenseManager.isLicensed(context, nowMillis = rolledBack3Days))

        // Seamless upgrade from EXPIRING to LIFETIME for the same device
        val lifeCode = Ed25519LicenseTestHelper.signLifetime(testKeyPair, deviceId)
        val upgradeResult = OfflineLicenseManager.activate(context, lifeCode, nowMillis = twoDaysAfter)
        assertTrue(upgradeResult is LicenseActivationResult.Success)
        assertEquals(LicenseType.LIFETIME, (upgradeResult as LicenseActivationResult.Success).state.type)
        assertTrue(OfflineLicenseManager.isLicensed(context, nowMillis = twoDaysAfter))
    }

    @Test
    fun `legacy v1 and v2 activation keys and forged v3 preferences are purged and cannot unlock app`() {
        val prefs = context.getSharedPreferences(StorageConstants.PREF_LICENSE, Context.MODE_PRIVATE)
        prefs.edit()
            .putString("type", "LIFE")
            .putString("code", "L1-AAAAAAAAAAAA-BBBBBBBBBBBB")
            .putString("device", "A1B2C3D4E5F67890")
            .putString("v2_license_code", "AKM-LIFE-1111-2222-3333-4444")
            .commit()

        assertFalse("Legacy v1/v2 keys must NOT unlock Ed25519 licensing", OfflineLicenseManager.isLicensed(context))
        assertFalse("Legacy v1 keys must be purged", prefs.contains("type"))
        assertFalse("Legacy v2 keys must be purged", prefs.contains("v2_license_code"))

        // Simulate tampered v3 SharedPreferences with a code signed by an attacker's private key
        val deviceId = OfflineLicenseManager.getDeviceId(context)
        val attackerPair = Ed25519LicenseTestHelper.generateEphemeralKeyPair()
        val forgedCode = Ed25519LicenseTestHelper.signLifetime(attackerPair, deviceId)
        prefs.edit()
            .putString("v3_ed25519_code", forgedCode)
            .putString("v3_ed25519_type", "LIFETIME")
            .putString("v3_ed25519_device_id", deviceId)
            .commit()

        assertFalse("Forged stored code must fail Ed25519 re-verification", OfflineLicenseManager.isLicensed(context))
    }

    @Test
    fun `whatsapp activation helper handles single WhatsApp, multi WhatsApp chooser, and safe no-WhatsApp fallback`() {
        val deviceId = OfflineLicenseManager.getDeviceId(context)

        // 1. No WhatsApp installed -> safely copies formatted message to clipboard without crashing
        val fallbackResult = WhatsAppActivationHelper.launchActivationRequest(
            context = context,
            deviceId = deviceId,
            requestedType = LicenseType.EXPIRING
        )
        assertTrue(
            fallbackResult is WhatsAppLaunchResult.CopiedToClipboardOnly ||
                fallbackResult is WhatsAppLaunchResult.FallbackShareSheet
        )
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val copiedMsg = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue(copiedMsg.contains("الكامل اونلاين برو"))
        assertFalse(copiedMsg.contains("الكامل-مبيعات"))
        assertTrue(copiedMsg.contains(deviceId))
        assertTrue(copiedMsg.contains("EXPIRING"))

        // 2. Single WhatsApp installed -> launches directly to com.whatsapp with formatted message
        registerWhatsAppHandler(WhatsAppActivationHelper.PKG_WHATSAPP, "com.whatsapp.ContactPicker")
        val directResult = WhatsAppActivationHelper.launchActivationRequest(
            context = context,
            deviceId = deviceId,
            requestedType = LicenseType.LIFETIME
        )
        assertTrue(directResult is WhatsAppLaunchResult.LaunchedDirect)
        assertEquals(WhatsAppActivationHelper.PKG_WHATSAPP, (directResult as WhatsAppLaunchResult.LaunchedDirect).packageName)
        val startedDirect = shadowOf(app).nextStartedActivity
        assertNotNull(startedDirect)
        assertEquals(Intent.ACTION_SEND, startedDirect.action)
        assertEquals(WhatsAppActivationHelper.PKG_WHATSAPP, startedDirect.`package`)
        val sentText = startedDirect.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        assertTrue(sentText.contains("الكامل اونلاين برو"))
        assertFalse(sentText.contains("الكامل-مبيعات"))
        assertTrue(sentText.contains(deviceId))
        assertTrue(sentText.contains("LIFETIME"))

        // 3. Both WhatsApp and WhatsApp Business installed -> launches safe chooser with both variants
        registerWhatsAppHandler(WhatsAppActivationHelper.PKG_WHATSAPP_BUSINESS, "com.whatsapp.ContactPicker")
        val chooserResult = WhatsAppActivationHelper.launchActivationRequest(
            context = context,
            deviceId = deviceId,
            requestedType = LicenseType.EXPIRING
        )
        assertTrue(chooserResult is WhatsAppLaunchResult.LaunchedChooser)
        val candidates = (chooserResult as WhatsAppLaunchResult.LaunchedChooser).candidatePackages
        assertTrue(candidates.contains(WhatsAppActivationHelper.PKG_WHATSAPP))
        assertTrue(candidates.contains(WhatsAppActivationHelper.PKG_WHATSAPP_BUSINESS))
        val startedChooser = shadowOf(app).nextStartedActivity
        assertNotNull(startedChooser)
        assertEquals(Intent.ACTION_CHOOSER, startedChooser.action)
    }

    @Test
    fun `offline license screen displays status, copyable device id, WhatsApp request selector, paste, and Ed25519 activation`() {
        val deviceId = OfflineLicenseManager.getDeviceId(context)
        val validCode = Ed25519LicenseTestHelper.signLifetime(testKeyPair, deviceId)
        val wrongCode = Ed25519LicenseTestHelper.signLifetime(testKeyPair, DeviceIdProvider.deriveFromSeed("SOME_OTHER_PHONE"))
        var activatedState: LicenseState.Active? = null

        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = false) {
                OfflineLicenseScreen(
                    licenseState = LicenseState.Expired(
                        deviceId = deviceId,
                        expiryDateCompact = "20260115",
                        expiryEpochMillis = Ed25519LicenseVerifier.parseExpiryEndOfDayUtc("20260115")!!
                    ),
                    onActivated = { activatedState = it }
                )
            }
        }
        composeRule.waitForIdle()

        // Expired status badge and warning banner are displayed clearly
        composeRule.onNodeWithTag("license_status_badge").assertIsDisplayed()
        composeRule.onNodeWithText("الحالة: منتهي الصلاحية (2026/01/15)").assertIsDisplayed()
        composeRule.onNodeWithTag("license_status_banner").assertIsDisplayed()

        // Device ID is displayed and copy button copies exact value to clipboard
        composeRule.onNodeWithTag("license_device_id_value").performScrollTo().assertIsDisplayed().assertTextEquals(deviceId)
        composeRule.onNodeWithTag("license_copy_device_id_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals(deviceId, clipboard.primaryClip?.getItemAt(0)?.text?.toString())

        // Selecting EXPIRING and tapping WhatsApp request copies/prepares message containing EXPIRING & Device ID
        composeRule.onNodeWithTag("license_request_type_expiring").performScrollTo().performClick()
        composeRule.onNodeWithTag("license_whatsapp_request_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        val waCopied = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue(waCopied.contains("الكامل اونلاين برو"))
        assertFalse(waCopied.contains("الكامل-مبيعات"))
        assertTrue(waCopied.contains(deviceId))
        assertTrue(waCopied.contains("EXPIRING"))

        // Wrong-device code is rejected and does NOT activate
        composeRule.onNodeWithTag("license_code_input").performScrollTo().performTextReplacement(wrongCode)
        composeRule.onNodeWithTag("license_activate_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(null, activatedState)
        assertFalse(OfflineLicenseManager.isLicensed(context))

        // Paste valid Ed25519 code from clipboard and activate cleanly
        clipboard.setPrimaryClip(ClipData.newPlainText("code", validCode))
        composeRule.onNodeWithTag("license_paste_code_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("license_activate_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(LicenseType.LIFETIME, activatedState?.type)
        assertTrue(OfflineLicenseManager.isLicensed(context))
    }
}
