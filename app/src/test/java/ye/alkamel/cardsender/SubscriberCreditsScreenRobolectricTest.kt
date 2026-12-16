package ye.alkamel.cardsender

import android.app.Application
import android.content.Context
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSubscriptionManager
import ye.alkamel.cardsender.ui.screens.SubscriberCreditsScreen
import ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SubscriberCreditsScreenRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        clearAppState()
        val app = context as Application
        val subMgr = context.getSystemService(SubscriptionManager::class.java)
        val shadowSubMgr = Shadows.shadowOf(subMgr)
        val sim1 = ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(11)
            .setSimSlotIndex(0)
            .setDisplayName("SIM1")
            .buildSubscriptionInfo()
        shadowSubMgr.setActiveSubscriptionInfoList(listOf<SubscriptionInfo>(sim1))
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(11)
        Shadows.shadowOf(app).grantPermissions(
            android.Manifest.permission.SEND_SMS,
            android.Manifest.permission.READ_PHONE_STATE
        )
        ServiceControl.setEnabled(context, true)
        CardStore.addCategory(context, 100, SimRouting.SIM1)
        CardStore.addCategory(context, 200, SimRouting.SIM1)
    }

    @After
    fun tearDown() {
        clearAppState()
    }

    private fun clearAppState() {
        context.filesDir?.listFiles()?.forEach { it.deleteRecursively() }
        context.deleteDatabase(StorageConstants.AUTO_WALLET_DB_NAME)
        listOf(
            StorageConstants.PREF_PROCESSED_SMS,
            StorageConstants.PREF_SERVICE_CONTROL,
            StorageConstants.PREF_CARD_CATEGORIES,
            StorageConstants.PREF_ALLOCATIONS_LEDGER,
            StorageConstants.PREF_SMS_SENT_PARTS
        ).forEach { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test
    fun `movement history tracks add combine card-dispense and manual-settlement cleanly`() {
        val phone = "775500111"
        // 1. Add initial partial credit (+50)
        val add1 = SubscriberCreditManager.addCreditForReference(
            context = context,
            phone = phone,
            refId = "ref_add_50",
            surplusAmount = 50,
            sim = SimRouting.SIM1,
            note = "مبلغ جزئي 50 ريال"
        )
        assertEquals(50, add1.newBalance)

        // 2. Combine with second partial transfer (+30 -> 80)
        val add2 = SubscriberCreditManager.addCreditForReference(
            context = context,
            phone = phone,
            refId = "ref_add_30",
            surplusAmount = 30,
            sim = SimRouting.SIM1,
            note = "تجميع تحويل 30 ريال"
        )
        assertEquals(80, add2.newBalance)

        // 3. Subsequent 50 transfer -> 80 + 50 = 130 -> dispenses 100 card -> remaining 30
        val settled = SubscriberCreditManager.settleCombinedForReference(
            context = context,
            phone = phone,
            refId = "ref_settle_100",
            transferAfterLoan = 50,
            deliveredCardAmount = 100,
            sim = SimRouting.SIM1,
            note = "تجميع وصرف كرت 100 ريال"
        )
        assertEquals(30, settled.newBalance)

        // 4. Manual partial settlement (-10 -> 20)
        val manual = SubscriberCreditManager.manualSettle(
            context = context,
            phone = phone,
            amount = 10,
            note = "تسليم نقدي جزئي"
        )
        assertTrue(manual.applied)
        assertEquals(20, manual.newBalance)

        val history = SubscriberCreditManager.historyForPhone(context, phone)
        assertEquals(4, history.size)
        // Newest first
        assertEquals(CreditMovementType.MANUAL_SETTLEMENT, history[0].type)
        assertEquals(-10, history[0].amountDelta)
        assertEquals(20, history[0].newBalance)

        assertEquals(CreditMovementType.CARD_DISPENSED, history[1].type)
        assertEquals(100, history[1].cardAmount)
        assertEquals(50, history[1].transferAmount)
        assertEquals(30, history[1].newBalance)

        assertEquals(CreditMovementType.COMBINE_TRANSFER, history[2].type)
        assertEquals(30, history[2].amountDelta)
        assertEquals(80, history[2].newBalance)

        assertEquals(CreditMovementType.ADD_CREDIT, history[3].type)
        assertEquals(50, history[3].amountDelta)
        assertEquals(50, history[3].newBalance)
    }

    @Test
    fun `SubscriberCreditsScreen lists searches sorts opens detail view and executes reverify and manual settlement`() {
        val phoneSmall = "775500222"
        val phoneLarge = "775500333"
        CardStore.addCards(context, 100, "100888", SimRouting.SIM1)

        SubscriberCreditManager.addCreditForReference(context, phoneSmall, "r1", 40, SimRouting.SIM1, "رصيد أول")
        SubscriberCreditManager.addCreditForReference(context, phoneLarge, "r2", 150, SimRouting.SIM1, "رصيد أكبر")

        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                SubscriberCreditsScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()

        // Both subscribers appear in the main list
        composeRule.onNodeWithTag("subscriber_credits_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("subscriber_credit_card_$phoneSmall").assertExists()
        composeRule.onNodeWithTag("subscriber_credit_card_$phoneLarge").assertExists()

        // Sort chips work cleanly
        composeRule.onNodeWithTag("credits_sort_highest").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("subscriber_credit_card_$phoneLarge").assertExists()

        // Quick search by phone filters cleanly
        composeRule.onNodeWithTag("subscriber_credits_search").performTextInput("333")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("subscriber_credit_card_$phoneLarge").assertExists()
        composeRule.onNodeWithTag("subscriber_credit_card_$phoneSmall").assertDoesNotExist()

        // Tap subscriber card -> opens detail view with movement history, reverify, and manual settle
        composeRule.onNodeWithTag("subscriber_credit_card_$phoneLarge").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("subscriber_credit_detail_view").assertIsDisplayed()
        composeRule.onNodeWithTag("credit_detail_reverify_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("credit_detail_reverify_result").assertExists()

        // Perform full manual settlement from detail view -> zeroes balance & logs MANUAL_SETTLEMENT
        composeRule.onNodeWithTag("credit_detail_manual_settle_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("manual_settle_confirm_btn").performClick()
        composeRule.waitForIdle()

        assertEquals(0, SubscriberCreditManager.balance(context, phoneLarge))
        val history = SubscriberCreditManager.historyForPhone(context, phoneLarge)
        assertTrue(history.any { it.type == CreditMovementType.MANUAL_SETTLEMENT })
        assertNotNull(composeRule.onNode(hasTestTag("credit_detail_balance_text")))
    }
}
