package ye.alkamel.cardsender

import android.Manifest
import android.app.Application
import android.content.Context
import android.net.Uri
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSmsManager
import org.robolectric.shadows.ShadowSubscriptionManager
import ye.alkamel.cardsender.ui.components.QuickCardDispatcher
import ye.alkamel.cardsender.ui.screens.LoansScreen
import ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class SalafniMessageTemplatesRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var context: Context

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        CardStore.initializeFiles(context)
        File(context.filesDir, StorageConstants.PENDING_QUEUE_FILE).delete()
        File(context.filesDir, StorageConstants.OPERATIONS_LOG_FILE).delete()
        File(context.filesDir, StorageConstants.LOANS_LEDGER_FILE).delete()
        File(context.filesDir, StorageConstants.CREDITS_LEDGER_FILE).delete()
        context.getSharedPreferences(StorageConstants.PREF_SALFNI_SETTINGS, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences(StorageConstants.PREF_PROCESSED_SMS, Context.MODE_PRIVATE)
            .edit().clear().commit()
        ServiceControl.setEnabled(context, true)

        val subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
        val sim1Info: SubscriptionInfo = ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(11)
            .setSimSlotIndex(0)
            .setDisplayName("SIM1")
            .setCarrierName("SIM1")
            .buildSubscriptionInfo()
        val sim2Info: SubscriptionInfo = ShadowSubscriptionManager.SubscriptionInfoBuilder.newBuilder()
            .setId(22)
            .setSimSlotIndex(1)
            .setDisplayName("SIM2")
            .setCarrierName("SIM2")
            .buildSubscriptionInfo()
        shadowOf(subMgr).setActiveSubscriptionInfos(sim1Info, sim2Info)
        ShadowSubscriptionManager.setDefaultSmsSubscriptionId(11)
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        shadowOf(tm).setPhoneCount(2)
        shadowOf(tm).setActiveModemCount(2)
        shadowOf(app).grantPermissions(Manifest.permission.SEND_SMS, Manifest.permission.READ_PHONE_STATE)
    }

    private fun lastSentSmsForSub(subId: Int): String? {
        val smsMgr = SimRouting.smsManagerForSubscription(context, subId)
        val shadow: ShadowSmsManager = shadowOf(smsMgr)
        val multipart = shadow.lastSentMultipartTextMessageParams
        if (multipart != null) {
            return multipart.parts.joinToString("")
        }
        return shadow.lastSentTextMessageParams?.text
    }

    private fun clearSentSms(subId: Int) {
        val shadow = shadowOf(SimRouting.smsManagerForSubscription(context, subId))
        shadow.clearLastSentTextMessageParams()
        shadow.clearLastSentMultipartTextMessageParams()
    }

    @Test
    fun `all 11 default Salafni templates are strictly within 69 characters including newlines`() {
        assertEquals(11, SalafniMessageTemplateKey.entries.size)
        for (key in SalafniMessageTemplateKey.entries) {
            val length = SalafniMessageTemplates.charLength(key.defaultTemplate)
            assertTrue(
                "Template ${key.name} exceeded 69 chars: length=$length, text=${key.defaultTemplate}",
                length in 1..SalafniMessageTemplates.MAX_RECOMMENDED_LENGTH
            )
            val preview = SalafniMessageTemplates.renderTemplate(key.defaultTemplate, key.sampleValues)
            assertTrue("Preview for ${key.name} should not be blank", preview.isNotBlank())
        }
    }

    @Test
    fun `default combined card and loan deduction template matches concise wording within 69 chars`() {
        val rendered = SalafniMessageTemplates.formatCardWithLoanDeduction(
            context = context,
            cardAmount = 100,
            cardNumber = "4198937142",
            deductedLoanAmount = 100,
            phone = "772072056",
            remainingCredit = 0
        )

        val expected = """
            كرت 100 ريال
            رقم الكرت👈4198937142
            خصم سلفة 100 ريال
        """.trimIndent()

        assertEquals(expected, rendered)
        assertTrue(SalafniMessageTemplates.charLength(rendered) <= SalafniMessageTemplates.MAX_RECOMMENDED_LENGTH)
    }

    @Test
    fun `saving custom templates and enabled flags persists across backup and restore and resets cleanly`() {
        val customStopped = "عذراً عزيزي {رقم_العميل}، خدمة سلفني متوقفة للصيانة حالياً."
        val customCombined = "كرتك فئة {الفئة} ريال: {رقم_الكرت}\nخُصمت سلفتك {مبلغ_السلفة} ريال بنجاح."

        assertTrue(SalafniMessageTemplates.save(context, SalafniMessageTemplateKey.SERVICE_DISABLED, customStopped))
        assertTrue(SalafniMessageTemplates.save(context, SalafniMessageTemplateKey.CARD_WITH_LOAN_DEDUCTION, customCombined))
        assertTrue(SalafniMessageTemplates.setEnabled(context, SalafniMessageTemplateKey.SERVICE_DISABLED, false))
        assertTrue(SalafniMessageTemplates.setEnabled(context, SalafniMessageTemplateKey.CREDIT_REMAINING_SUFFIX, false))

        assertTrue(SalafniMessageTemplates.isCustomized(context, SalafniMessageTemplateKey.SERVICE_DISABLED))
        assertFalse(SalafniMessageTemplates.isEnabled(context, SalafniMessageTemplateKey.SERVICE_DISABLED))
        assertFalse(SalafniMessageTemplates.isEnabled(context, SalafniMessageTemplateKey.CREDIT_REMAINING_SUFFIX))
        assertTrue(SalafniMessageTemplates.isEnabled(context, SalafniMessageTemplateKey.CARD_DISPATCH))

        // Backup to ZIP
        val backupFile = File(context.cacheDir, "salafni_templates_backup_test.zip")
        BackupManager.createBackupToFile(context, backupFile)

        // Wipe local templates and verify defaults + enabled=true return
        SalafniMessageTemplates.resetAll(context)
        assertFalse(SalafniMessageTemplates.isCustomized(context, SalafniMessageTemplateKey.SERVICE_DISABLED))
        assertTrue(SalafniMessageTemplates.isEnabled(context, SalafniMessageTemplateKey.SERVICE_DISABLED))
        assertTrue(SalafniMessageTemplates.isEnabled(context, SalafniMessageTemplateKey.CREDIT_REMAINING_SUFFIX))
        assertEquals(
            SalafniMessageTemplateKey.SERVICE_DISABLED.defaultTemplate,
            SalafniMessageTemplates.load(context, SalafniMessageTemplateKey.SERVICE_DISABLED)
        )

        // Restore backup and verify both custom templates AND disabled flags are restored verbatim
        val restoreResult = BackupManager.restoreBackup(context, Uri.fromFile(backupFile))
        assertTrue("Restore should succeed: $restoreResult", restoreResult is BackupManager.Result.Success)
        assertEquals(customStopped, SalafniMessageTemplates.load(context, SalafniMessageTemplateKey.SERVICE_DISABLED))
        assertEquals(customCombined, SalafniMessageTemplates.load(context, SalafniMessageTemplateKey.CARD_WITH_LOAN_DEDUCTION))
        assertFalse(SalafniMessageTemplates.isEnabled(context, SalafniMessageTemplateKey.SERVICE_DISABLED))
        assertFalse(SalafniMessageTemplates.isEnabled(context, SalafniMessageTemplateKey.CREDIT_REMAINING_SUFFIX))
        assertTrue(SalafniMessageTemplates.isEnabled(context, SalafniMessageTemplateKey.CARD_DISPATCH))
    }

    @Test
    fun `CardQueueProcessor and QuickCardDispatcher actually send saved Salafni templates over SMS`() {
        val phone = "772072056"
        CardStore.addCategory(context, 100, SimRouting.SIM1)
        CardStore.addCards(context, 100, "4198937142\n5511223344", SimRouting.SIM1)

        // 1. Custom loan card dispatch template via QuickCardDispatcher.dispatchSafeLoan
        SalafniMessageTemplates.save(
            context,
            SalafniMessageTemplateKey.CARD_DISPATCH,
            "تم صرف سلفة {المبلغ} ريال للرقم {رقم_العميل}\nالكرت: {رقم_الكرت}"
        )
        clearSentSms(11)
        val loanOutcome = QuickCardDispatcher.dispatchSafeLoan(context, phone, SimRouting.SIM1, 100)
        assertTrue(loanOutcome.success)
        val loanSms = lastSentSmsForSub(11)
        assertNotNull(loanSms)
        assertTrue(loanSms!!.contains("تم صرف سلفة 100 ريال للرقم $phone"))
        assertTrue(loanSms.contains("4198937142"))

        // Confirm loan becomes ACTIVE
        val pendingLoan = LoanManager.records(context).first()
        LoanManager.finishRequest(context, pendingLoan.id, true)

        // 2. Combined card + loan deduction via CardQueueProcessor using default concise format
        clearSentSms(11)
        assertTrue(PendingQueue.enqueue(context, "fp_200_repay_and_card", 200, phone, SimRouting.SIM1, 11))
        CardQueueProcessor.processNow(context)
        val combinedSms = lastSentSmsForSub(11)
        assertEquals(
            "كرت 100 ريال\nرقم الكرت👈5511223344\nخصم سلفة 100 ريال",
            combinedSms
        )

        // 3. Partial loan deduction custom template
        val loan200Id = LoanManager.createManualPending(context, phone, SimRouting.SIM1, 200)!!
        LoanManager.finishRequest(context, loan200Id, true)
        SalafniMessageTemplates.save(
            context,
            SalafniMessageTemplateKey.LOAN_DEDUCTION_PARTIAL,
            "خصم جزئي {مبلغ_السلفة} ريال للرقم {رقم_العميل} والمتبقي {المتبقي} ريال."
        )
        clearSentSms(11)
        assertTrue(PendingQueue.enqueue(context, "fp_100_partial", 100, phone, SimRouting.SIM1, 11))
        CardQueueProcessor.processNow(context)
        val partialSms = lastSentSmsForSub(11)
        assertEquals("خصم جزئي 100 ريال للرقم $phone والمتبقي 100 ريال.", partialSms)
    }

    @Test
    fun `disabled templates suppress automatic SMS without burning cards while enabled templates still work`() {
        val phone = "772072056"
        CardStore.addCategory(context, 100, SimRouting.SIM1)
        CardStore.addCards(context, 100, "9988776655", SimRouting.SIM1)

        // 1. Disabling CARD_DISPATCH blocks dispatchSafeLoan without consuming card or sending SMS
        SalafniMessageTemplates.setEnabled(context, SalafniMessageTemplateKey.CARD_DISPATCH, false)
        clearSentSms(11)
        val blockedLoan = QuickCardDispatcher.dispatchSafeLoan(context, phone, SimRouting.SIM1, 100)
        assertFalse(blockedLoan.success)
        assertEquals(null, lastSentSmsForSub(11))
        assertEquals(1, CardStore.count(context, 100, SimRouting.SIM1))
        SalafniMessageTemplates.setEnabled(context, SalafniMessageTemplateKey.CARD_DISPATCH, true)

        // 2. Disabling LOAN_DEDUCTION_PARTIAL deducts loan silently without sending SMS, while enabled LOAN_DEDUCTION_FULL still sends
        val loanId = LoanManager.createManualPending(context, phone, SimRouting.SIM1, 200)!!
        LoanManager.finishRequest(context, loanId, true)

        SalafniMessageTemplates.setEnabled(context, SalafniMessageTemplateKey.LOAN_DEDUCTION_PARTIAL, false)
        clearSentSms(11)
        assertTrue(PendingQueue.enqueue(context, "fp_disabled_partial", 100, phone, SimRouting.SIM1, 11))
        CardQueueProcessor.processNow(context)
        assertEquals(100, LoanManager.active(context, phone)?.effectiveRemaining)
        assertEquals(null, lastSentSmsForSub(11))

        // Enabled full deduction still sends its SMS normally
        clearSentSms(11)
        assertTrue(PendingQueue.enqueue(context, "fp_enabled_full", 100, phone, SimRouting.SIM1, 11))
        CardQueueProcessor.processNow(context)
        assertEquals(null, LoanManager.active(context, phone))
        val fullSms = lastSentSmsForSub(11)
        assertNotNull(fullSms)
        assertTrue(fullSms!!.contains("سداد كامل السلفة"))

        // 3. Disabling CREDIT_REMAINING_SUFFIX suppresses only the credit suffix line
        SalafniMessageTemplates.setEnabled(context, SalafniMessageTemplateKey.CREDIT_REMAINING_SUFFIX, false)
        assertEquals("", SalafniMessageTemplates.formatCreditRemainingLine(context, 50, phone))
        val combinedNoCredit = SalafniMessageTemplates.formatCardWithLoanDeduction(
            context = context,
            cardAmount = 100,
            cardNumber = "9988776655",
            deductedLoanAmount = 100,
            phone = phone,
            remainingCredit = 50
        )
        assertFalse(combinedNoCredit.contains("50"))
        assertTrue(combinedNoCredit.contains("9988776655"))

        // 4. Disabling CARD_WITH_LOAN_DEDUCTION skips SMS and does not consume card on surplus
        val loanId2 = LoanManager.createManualPending(context, phone, SimRouting.SIM1, 100)!!
        LoanManager.finishRequest(context, loanId2, true)
        SalafniMessageTemplates.setEnabled(context, SalafniMessageTemplateKey.CARD_WITH_LOAN_DEDUCTION, false)
        clearSentSms(11)
        assertTrue(PendingQueue.enqueue(context, "fp_disabled_combined", 200, phone, SimRouting.SIM1, 11))
        CardQueueProcessor.processNow(context)
        assertEquals(null, lastSentSmsForSub(11))
        assertEquals(1, CardStore.count(context, 100, SimRouting.SIM1))
    }

    @Test
    fun `LoansScreen scrollable tab bar toggles template switch and warns when exceeding 69 chars`() {
        composeRule.setContent {
            AlKamelSalesTheme {
                LoansScreen(onBack = {})
            }
        }

        // Scroll horizontal tab bar to the Salafni templates tab and click it
        composeRule.onNodeWithTag("loans_tabs_row")
            .performScrollToNode(hasTestTag("loans_tab_TEMPLATES"))
        composeRule.onNodeWithTag("loans_tab_TEMPLATES")
            .assertIsDisplayed()
            .performClick()

        // Verify the templates tab toolbar and scroll to CARD_DISPATCH template card
        composeRule.onNodeWithTag("loans_main_list")
            .performScrollToNode(hasTestTag("salafni_templates_toolbar_card"))
        composeRule.onNodeWithTag("salafni_templates_toolbar_card").assertIsDisplayed()

        composeRule.onNodeWithTag("loans_main_list")
            .performScrollToNode(hasTestTag("salafni_tpl_card_card_dispatch"))
        composeRule.onNodeWithTag("salafni_tpl_card_card_dispatch").assertIsDisplayed()

        // Toggle CARD_DISPATCH off -> persists false and shows disabled warning banner
        composeRule.onNodeWithTag("salafni_tpl_toggle_card_dispatch")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        assertFalse(SalafniMessageTemplates.isEnabled(context, SalafniMessageTemplateKey.CARD_DISPATCH))
        composeRule.onNodeWithTag("salafni_tpl_disabled_banner_card_dispatch")
            .performScrollTo()
            .assertIsDisplayed()

        // Toggle CARD_DISPATCH back on -> persists true
        composeRule.onNodeWithTag("salafni_tpl_toggle_card_dispatch")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        assertTrue(SalafniMessageTemplates.isEnabled(context, SalafniMessageTemplateKey.CARD_DISPATCH))

        // Enter >69-char text -> shows warning banner, still allows Save
        val longEditedText = "هذه صيغة طويلة جداً تتجاوز تسعة وستين حرفاً لاختبار التنبيه البصري {المبلغ} {رقم_الكرت}"
        assertTrue(SalafniMessageTemplates.charLength(longEditedText) > 69)
        composeRule.onNodeWithTag("salafni_tpl_input_card_dispatch")
            .performScrollTo()
            .performTextReplacement(longEditedText)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("salafni_tpl_limit_warning_card_dispatch")
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithTag("salafni_tpl_save_card_dispatch")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(longEditedText, SalafniMessageTemplates.load(context, SalafniMessageTemplateKey.CARD_DISPATCH))

        // Reset back to default via UI button
        composeRule.onNodeWithTag("salafni_tpl_reset_card_dispatch")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(
            SalafniMessageTemplateKey.CARD_DISPATCH.defaultTemplate,
            SalafniMessageTemplates.load(context, SalafniMessageTemplateKey.CARD_DISPATCH)
        )
    }
}
