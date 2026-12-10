package ye.alkamel.cardsender

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSubscriptionManager
import ye.alkamel.cardsender.ui.components.QuickCardDispatcher
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SimRoutingDualSimRobolectricTest {

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var subMgr: SubscriptionManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
        CardStore.initializeFiles(context)
        File(context.filesDir, StorageConstants.PENDING_QUEUE_FILE).delete()
        File(context.filesDir, StorageConstants.OPERATIONS_LOG_FILE).delete()
        context.getSharedPreferences(StorageConstants.PREF_PROCESSED_SMS, Context.MODE_PRIVATE)
            .edit().clear().commit()
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
    }

    private fun buildSubInfo(subId: Int, slotIndex: Int, displayName: String): SubscriptionInfo {
        return ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(subId)
            .setSimSlotIndex(slotIndex)
            .setDisplayName(displayName)
            .setCarrierName(displayName)
            .buildSubscriptionInfo()
    }

    private fun setupDualSimWithDefaultSim2() {
        val sim1Info = buildSubInfo(subId = 11, slotIndex = 0, displayName = "YemenMobile SIM1")
        val sim2Info = buildSubInfo(subId = 22, slotIndex = 1, displayName = "YOU SIM2")
        shadowOf(subMgr).setActiveSubscriptionInfos(sim1Info, sim2Info)
        // Simulate real dual-SIM phone where Android's default SMS SIM is SIM 2 (subId = 22)
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(22)
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        shadowOf(tm).setPhoneCount(2)
        shadowOf(tm).setActiveModemCount(2)
    }

    @Test
    fun `choosing SIM 1 resolves slot 0 subscriptionId even when system default SMS SIM is SIM 2`() {
        setupDualSimWithDefaultSim2()
        shadowOf(app).grantPermissions(Manifest.permission.READ_PHONE_STATE, Manifest.permission.SEND_SMS)

        val sim1Route = SimRouting.resolveSubscriptionForSim(context, SimRouting.SIM1)
        assertTrue(sim1Route.isValid)
        assertEquals(SimRouting.SIM1, sim1Route.sim)
        assertEquals(11, sim1Route.subscriptionId)

        val sim2Route = SimRouting.resolveSubscriptionForSim(context, SimRouting.SIM2)
        assertTrue(sim2Route.isValid)
        assertEquals(SimRouting.SIM2, sim2Route.sim)
        assertEquals(22, sim2Route.subscriptionId)

        // Quick Send on SIM 1 must enqueue SIM 1 with subscriptionId = 11 (NOT default SIM 2 = 22)
        CardStore.addCategory(context, 100, SimRouting.SIM1)
        CardStore.addCards(context, 100, "100111222", SimRouting.SIM1)
        val outcome1 = QuickCardDispatcher.enqueueSafeCardSale(
            context = context,
            rawPhone = "772072056",
            amount = 100,
            sim = SimRouting.SIM1,
            nowMillis = 1_760_000_100_000L,
            autoProcess = false
        )
        assertTrue(outcome1.success)
        val queuedSim1 = PendingQueue.pending(context).last()
        assertEquals(SimRouting.SIM1, queuedSim1.sim)
        assertEquals(11, queuedSim1.subscriptionId)

        // Quick Send on SIM 2 must enqueue SIM 2 with subscriptionId = 22
        CardStore.addCategory(context, 100, SimRouting.SIM2)
        CardStore.addCards(context, 100, "100333444", SimRouting.SIM2)
        val outcome2 = QuickCardDispatcher.enqueueSafeCardSale(
            context = context,
            rawPhone = "772072056",
            amount = 100,
            sim = SimRouting.SIM2,
            nowMillis = 1_760_000_200_000L,
            autoProcess = false
        )
        assertTrue(outcome2.success)
        val queuedSim2 = PendingQueue.pending(context).last()
        assertEquals(SimRouting.SIM2, queuedSim2.sim)
        assertEquals(22, queuedSim2.subscriptionId)
    }

    @Test
    fun `resolveForSending corrects a wrong SIM 2 subscriptionId back to SIM 1`() {
        setupDualSimWithDefaultSim2()
        shadowOf(app).grantPermissions(Manifest.permission.READ_PHONE_STATE)

        // Even if a stale queue item had SIM 2's subId (22) attached to a SIM 1 sale,
        // resolveForSending must rebind strictly to SIM 1's real subId (11).
        val corrected = SimRouting.resolveForSending(
            context = context,
            requestedSim = SimRouting.SIM1,
            providedSubscriptionId = 22
        )
        assertTrue(corrected.isValid)
        assertEquals(SimRouting.SIM1, corrected.sim)
        assertEquals(11, corrected.subscriptionId)
    }

    @Test
    fun `dual SIM without READ_PHONE_STATE blocks SIM 1 send instead of silently falling back to SIM 2`() {
        setupDualSimWithDefaultSim2()
        shadowOf(app).denyPermissions(Manifest.permission.READ_PHONE_STATE)
        shadowOf(app).grantPermissions(Manifest.permission.SEND_SMS)

        CardStore.addCategory(context, 100, SimRouting.SIM1)
        CardStore.addCards(context, 100, "100555666", SimRouting.SIM1)

        val sim1Route = SimRouting.resolveSubscriptionForSim(context, SimRouting.SIM1)
        assertFalse(sim1Route.isValid)
        assertNotNull(sim1Route.errorMessage)

        val outcome = QuickCardDispatcher.enqueueSafeCardSale(
            context = context,
            rawPhone = "772072056",
            amount = 100,
            sim = SimRouting.SIM1,
            nowMillis = 1_760_000_300_000L,
            autoProcess = false
        )
        assertFalse(outcome.success)
        assertTrue(PendingQueue.pending(context).isEmpty())
    }

    @Test
    fun `inactive SIM 1 never silently falls back to active SIM 2`() {
        val sim2Only = buildSubInfo(subId = 22, slotIndex = 1, displayName = "YOU SIM2")
        shadowOf(subMgr).setActiveSubscriptionInfos(sim2Only)
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(22)
        shadowOf(app).grantPermissions(Manifest.permission.READ_PHONE_STATE)

        val sim1Route = SimRouting.resolveSubscriptionForSim(context, SimRouting.SIM1)
        assertFalse(sim1Route.isValid)
        assertNotNull(sim1Route.errorMessage)

        val sim2Route = SimRouting.resolveSubscriptionForSim(context, SimRouting.SIM2)
        assertTrue(sim2Route.isValid)
        assertEquals(22, sim2Route.subscriptionId)
    }

    @Test
    fun `incoming SMS intent with OEM subscription extra and sim_id 1 resolves accurately to SIM 1`() {
        setupDualSimWithDefaultSim2()
        shadowOf(app).grantPermissions(Manifest.permission.READ_PHONE_STATE)

        // Many OEMs send "subscription" instead of EXTRA_SUBSCRIPTION_INDEX, plus a 1-based "sim_id" = 1
        val oemSim1Intent = Intent("android.provider.Telephony.SMS_RECEIVED").apply {
            putExtra("subscription", 11)
            putExtra("sim_id", 1)
        }
        assertEquals(11, SimRouting.subscriptionIdFromIntent(oemSim1Intent))
        assertEquals(SimRouting.SIM1, SimRouting.simFromIntent(context, oemSim1Intent))

        val sim2Intent = Intent("android.provider.Telephony.SMS_RECEIVED").apply {
            putExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX, 22)
        }
        assertEquals(22, SimRouting.subscriptionIdFromIntent(sim2Intent))
        assertEquals(SimRouting.SIM2, SimRouting.simFromIntent(context, sim2Intent))
    }

    @Test
    fun `dual SIM with empty activeSubscriptionInfoList never silently falls back to default SIM 2`() {
        // Simulates OEM/MIUI privacy returning empty list even when READ_PHONE_STATE is granted,
        // while system default SMS SIM is SIM 2 (subId = 22).
        shadowOf(app).grantPermissions(Manifest.permission.READ_PHONE_STATE, Manifest.permission.SEND_SMS)
        shadowOf(subMgr).setActiveSubscriptionInfoList(emptyList())
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(22)
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        shadowOf(tm).setPhoneCount(2)
        shadowOf(tm).setActiveModemCount(2)

        val sim1Route = SimRouting.resolveSubscriptionForSim(context, SimRouting.SIM1)
        assertFalse("SIM 1 must not fall back to default SIM 2 when active list is empty", sim1Route.isValid)
        assertNotNull(sim1Route.errorMessage)

        val sendRoute = SimRouting.resolveForSending(context, SimRouting.SIM1, 22)
        assertFalse("resolveForSending must not accept unverified SIM 2 subId for SIM 1", sendRoute.isValid)
        assertNotNull(sendRoute.errorMessage)
    }

    @Test
    fun `smsManagerForSubscription binds strictly to requested SIM 1 subId even when default is SIM 2`() {
        setupDualSimWithDefaultSim2()
        shadowOf(app).grantPermissions(Manifest.permission.READ_PHONE_STATE, Manifest.permission.SEND_SMS)

        val slots = SimRouting.activeSimSlots(context)
        assertEquals(11, slots[SimRouting.SIM1]?.subscriptionId)
        assertEquals("YemenMobile SIM1", slots[SimRouting.SIM1]?.carrierLabel)
        assertEquals(22, slots[SimRouting.SIM2]?.subscriptionId)
        assertEquals("YOU SIM2", slots[SimRouting.SIM2]?.carrierLabel)

        val sim1SmsManager = SimRouting.smsManagerForSubscription(context, 11)
        assertEquals(11, sim1SmsManager.subscriptionId)

        val sim2SmsManager = SimRouting.smsManagerForSubscription(context, 22)
        assertEquals(22, sim2SmsManager.subscriptionId)
    }

    @Test
    fun `default card SMS template uses exact 2-line format with arrow emoji and preserves custom saved templates`() {
        val prefs = context.getSharedPreferences(StorageConstants.PREF_MESSAGE_SETTINGS, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val expectedDefault = "شبكة الكامل - كرت {السعر} ريال\nرقم الكرت👈"
        assertEquals(expectedDefault, CardMessageTemplates.DEFAULT_TEMPLATE)
        assertTrue(CardMessageTemplates.DEFAULT_TEMPLATE.length <= CardMessageTemplates.MAX_LENGTH)
        assertEquals(42, CardMessageTemplates.DEFAULT_TEMPLATE.length)

        // Unset prefs -> default template
        assertEquals(expectedDefault, CardMessageTemplates.loadForSim(context, SimRouting.SIM1))
        assertEquals(expectedDefault, CardMessageTemplates.loadForSim(context, SimRouting.SIM2))

        // Blank "" saved by an older backup -> safely falls back to default template
        prefs.edit().putString("template", "").putString("template_sim1", "").putString("template_sim2", "").commit()
        assertEquals(expectedDefault, CardMessageTemplates.loadForSim(context, SimRouting.SIM1))
        assertEquals(expectedDefault, CardMessageTemplates.loadForSim(context, SimRouting.SIM2))

        // Formatted SMS keeps price substitution, newline, 👈 emoji, and full card number intact
        val rendered = CardMessageTemplates.formatCardSms(expectedDefault, 250, "1846693320")
        assertEquals("شبكة الكامل - كرت 250 ريال\nرقم الكرت👈1846693320", rendered)
        assertEquals(rendered, WalletSmsSender.buildCardMessage(context, "1846693320", 250, SimRouting.SIM1))

        // Custom saved templates for SIM 1 and SIM 2 are preserved without overwriting
        val customSim2 = "شبكة العجاج- كرت {السعر} ريال\nرقم الكرت👈"
        prefs.edit()
            .putString("template_sim1", expectedDefault)
            .putString("template_sim2", customSim2)
            .commit()
        assertEquals(expectedDefault, CardMessageTemplates.loadForSim(context, SimRouting.SIM1))
        assertEquals(customSim2, CardMessageTemplates.loadForSim(context, SimRouting.SIM2))
        assertEquals(
            "شبكة العجاج- كرت 250 ريال\nرقم الكرت👈1846693320",
            WalletSmsSender.buildCardMessage(context, "1846693320", 250, SimRouting.SIM2)
        )
    }
}
