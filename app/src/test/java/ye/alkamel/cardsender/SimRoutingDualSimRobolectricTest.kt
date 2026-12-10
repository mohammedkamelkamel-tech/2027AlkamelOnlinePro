package ye.alkamel.cardsender

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.telephony.SubscriptionManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        CardStore.initializeFiles(context)
        File(context.filesDir, StorageConstants.PENDING_QUEUE_FILE).delete()
        File(context.filesDir, StorageConstants.OPERATIONS_LOG_FILE).delete()
        context.getSharedPreferences(StorageConstants.PREF_PROCESSED_SMS, Context.MODE_PRIVATE)
            .edit().clear().commit()
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
    }

    @Test
    fun `default SIM routing resolves system default SMS subscriptionId cleanly`() {
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(11)
        shadowOf(app).grantPermissions(Manifest.permission.SEND_SMS)

        val route = SimRouting.resolveSubscriptionForSim(context)
        assertTrue(route.isValid)
        assertEquals(SimRouting.DEFAULT_SIM, route.sim)
        assertEquals(11, route.subscriptionId)

        CardStore.addCategory(context, 100)
        CardStore.addCards(context, 100, "100111222")
        val outcome = QuickCardDispatcher.enqueueSafeCardSale(
            context = context,
            rawPhone = "772072056",
            amount = 100,
            sim = SimRouting.DEFAULT_SIM,
            nowMillis = 1_760_000_100_000L,
            autoProcess = false
        )
        assertTrue(outcome.success)
        val queued = PendingQueue.pending(context).last()
        assertEquals(SimRouting.DEFAULT_SIM, queued.sim)
        assertEquals(11, queued.subscriptionId)
    }

    @Test
    fun `resolveForSending prefers active default SMS subscriptionId and stays valid without READ_PHONE_STATE`() {
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(11)
        shadowOf(app).denyPermissions(Manifest.permission.READ_PHONE_STATE)
        shadowOf(app).grantPermissions(Manifest.permission.SEND_SMS)

        val resolved = SimRouting.resolveForSending(
            context = context,
            requestedSim = SimRouting.DEFAULT_SIM,
            providedSubscriptionId = 99
        )
        assertTrue(resolved.isValid)
        assertNull(resolved.errorMessage)
        assertEquals(SimRouting.DEFAULT_SIM, resolved.sim)
        assertEquals(11, resolved.subscriptionId)
    }

    @Test
    fun `default SIM falls back safely to SmsManager getDefault when default subId is invalid`() {
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        shadowOf(app).denyPermissions(Manifest.permission.READ_PHONE_STATE)
        shadowOf(app).grantPermissions(Manifest.permission.SEND_SMS)

        val route = SimRouting.resolveSubscriptionForSim(context)
        assertTrue(route.isValid)
        assertEquals(SimRouting.DEFAULT_SIM, route.sim)
        assertEquals(SubscriptionManager.INVALID_SUBSCRIPTION_ID, route.subscriptionId)

        val smsManager = SimRouting.smsManagerForSubscription(context)
        assertNotNull(smsManager)

        CardStore.addCategory(context, 100)
        CardStore.addCards(context, 100, "100555666")
        val outcome = QuickCardDispatcher.enqueueSafeCardSale(
            context = context,
            rawPhone = "772072056",
            amount = 100,
            sim = SimRouting.DEFAULT_SIM,
            nowMillis = 1_760_000_300_000L,
            autoProcess = false
        )
        assertTrue(outcome.success)
        assertEquals(1, PendingQueue.pending(context).size)
    }

    @Test
    fun `incoming SMS intent extracts subscriptionId safely and always routes to DEFAULT_SIM`() {
        val oemIntent = Intent("android.provider.Telephony.SMS_RECEIVED").apply {
            putExtra("subscription", 11)
        }
        assertEquals(11, SimRouting.subscriptionIdFromIntent(oemIntent))
        assertEquals(SimRouting.DEFAULT_SIM, SimRouting.simFromIntent(context, oemIntent))

        val emptyIntent = Intent("android.provider.Telephony.SMS_RECEIVED")
        assertNull(SimRouting.subscriptionIdFromIntent(emptyIntent))
        assertEquals(SimRouting.DEFAULT_SIM, SimRouting.simFromIntent(context, emptyIntent))
        assertEquals(SimRouting.DEFAULT_SIM, SimRouting.simFromIntent(context, null))
    }

    @Test
    fun `smsManagerForSubscription binds to active default SMS subscription when available`() {
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(11)
        val smsManager = SimRouting.smsManagerForSubscription(context, 11)
        assertNotNull(smsManager)
        assertEquals(11, smsManager.subscriptionId)
    }

    @Test
    fun `default card SMS template uses exact 2-line format with arrow emoji and preserves custom saved template`() {
        val prefs = context.getSharedPreferences(StorageConstants.PREF_MESSAGE_SETTINGS, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val expectedDefault = "شبكة الكامل - كرت {السعر} ريال\nرقم الكرت👈"
        assertEquals(expectedDefault, CardMessageTemplates.DEFAULT_TEMPLATE)
        assertTrue(CardMessageTemplates.DEFAULT_TEMPLATE.length <= CardMessageTemplates.MAX_LENGTH)
        assertEquals(42, CardMessageTemplates.DEFAULT_TEMPLATE.length)

        // Unset prefs -> default template
        assertEquals(expectedDefault, CardMessageTemplates.loadForSim(context))

        // Blank "" saved by an older backup -> safely falls back to default template
        prefs.edit().putString("template", "").putString("template_sim1", "").commit()
        assertEquals(expectedDefault, CardMessageTemplates.loadForSim(context))

        // Formatted SMS keeps price substitution, newline, 👈 emoji, and full card number intact
        val rendered = CardMessageTemplates.formatCardSms(expectedDefault, 250, "1846693320")
        assertEquals("شبكة الكامل - كرت 250 ريال\nرقم الكرت👈1846693320", rendered)
        assertEquals(rendered, WalletSmsSender.buildCardMessage(context, "1846693320", 250, SimRouting.DEFAULT_SIM))

        // Custom saved template is preserved without overwriting
        val customTemplate = "شبكة العجاج- كرت {السعر} ريال\nرقم الكرت👈"
        prefs.edit().putString("template_sim1", customTemplate).commit()
        assertEquals(customTemplate, CardMessageTemplates.loadForSim(context))
        assertEquals(
            "شبكة العجاج- كرت 250 ريال\nرقم الكرت👈1846693320",
            WalletSmsSender.buildCardMessage(context, "1846693320", 250, SimRouting.DEFAULT_SIM)
        )
    }
}
