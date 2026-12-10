package ye.alkamel.cardsender

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.ContactsContract
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ye.alkamel.cardsender.ui.screens.SubscriberContactHelper
import ye.alkamel.cardsender.ui.screens.SubscriberEditorSheet
import ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class SubscriberContactPickerRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private val sampleWallet = AutoWallet(
        id = 1L,
        name = "ون كاش",
        senderAddress = "OneCash",
        normalizedSender = "onecash",
        sampleMessage = "استلمت 100.00\nمن محمد كامل\nرصيدك1,191.64 ر.ي",
        enabled = true,
        createdAt = 1L
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("empty", ""))
    }

    @Test
    fun `extractPhoneFromClipboardText normalizes Yemen prefixes, Arabic digits, and embedded phone text`() {
        assertEquals("772072056", SubscriberContactHelper.extractPhoneFromClipboardText("+967 772-072-056"))
        assertEquals("772072056", SubscriberContactHelper.extractPhoneFromClipboardText("00967 772 072 056"))
        assertEquals("772072056", SubscriberContactHelper.extractPhoneFromClipboardText("٧٧٢٠٧٢٠٥٦"))
        assertEquals("771234567", SubscriberContactHelper.extractPhoneFromClipboardText("رقم العميل: 771234567 للتحويل"))
        assertNull(SubscriberContactHelper.extractPhoneFromClipboardText("مرحباً بدون رقم"))
        assertNull(SubscriberContactHelper.extractPhoneFromClipboardText("12345"))
        assertNull(SubscriberContactHelper.extractPhoneFromClipboardText("   "))
    }

    @Test
    fun `extractContactFromPickerResult returns phone and displayName and handles missing phone gracefully`() {
        val validIntent = Intent().apply {
            putExtra(ContactsContract.Intents.Insert.PHONE, "+967 773 444 555")
            putExtra(ContactsContract.Intents.Insert.NAME, "أحمد علي")
        }
        val validInfo = SubscriberContactHelper.extractContactFromPickerResult(context, validIntent)
        assertEquals("773444555", validInfo.phone)
        assertEquals("أحمد علي", validInfo.displayName)

        val noPhoneIntent = Intent().apply {
            putExtra(ContactsContract.Intents.Insert.NAME, "مشترك بدون رقم")
        }
        val missingInfo = SubscriberContactHelper.extractContactFromPickerResult(context, noPhoneIntent)
        assertNull(missingInfo.phone)
        assertEquals("مشترك بدون رقم", missingInfo.displayName)
    }

    @Test
    fun `SubscriberEditorSheet quick paste fills phone field and keeps manual save flow working`() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("phone", "+967 772 072 056"))

        var savedMessage: String? = null
        var savedPhone: String? = null
        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                SubscriberEditorSheet(
                    wallet = sampleWallet,
                    editingSubscriber = null,
                    onDismiss = {},
                    onSave = { msg, ph, _ ->
                        savedMessage = msg
                        savedPhone = ph
                    }
                )
            }
        }
        composeRule.waitForIdle()

        // Verify Contacts & Paste buttons are both displayed alongside the phone input
        composeRule.onNodeWithTag("subscriber_pick_contact_btn").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("subscriber_paste_phone_btn").performScrollTo().assertIsDisplayed()

        // Paste phone from clipboard in 1 tap
        composeRule.onNodeWithTag("subscriber_paste_phone_btn")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("subscriber_phone_input").assertTextContains("772072056")
        composeRule.onNodeWithTag("subscriber_phone_feedback").assertIsDisplayed()

        // Paste wallet transfer message and save
        val sampleSubMsg = "استلمت 200.00\nمن صالح عبدالله\nرصيدك500.00 ر.ي"
        composeRule.onNodeWithTag("subscriber_message_input").performScrollTo().performTextReplacement(sampleSubMsg)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("subscriber_save_btn")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        assertEquals(sampleSubMsg, savedMessage)
        assertEquals("772072056", savedPhone)
    }

    @Test
    fun `SubscriberEditorSheet handles empty clipboard gracefully without crashing or clearing input`() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("text", "نص بدون رقم جوال"))

        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                SubscriberEditorSheet(
                    wallet = sampleWallet,
                    editingSubscriber = null,
                    onDismiss = {},
                    onSave = { _, _, _ -> }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("subscriber_phone_input").performScrollTo().performTextReplacement("770112233")
        composeRule.onNodeWithTag("subscriber_paste_phone_btn")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        // Existing typed phone number must remain untouched and friendly error feedback must appear
        composeRule.onNodeWithTag("subscriber_phone_input").assertTextContains("770112233")
        composeRule.onNodeWithTag("subscriber_phone_feedback").assertIsDisplayed()
    }
}
