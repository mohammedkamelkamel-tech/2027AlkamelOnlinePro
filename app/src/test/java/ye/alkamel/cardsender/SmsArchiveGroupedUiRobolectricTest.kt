package ye.alkamel.cardsender

import android.Manifest
import android.app.Application
import android.content.Context
import android.provider.Telephony
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class SmsArchiveGroupedUiRobolectricTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var app: Application
    private lateinit var context: Context

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        context.deleteDatabase(StorageConstants.SMS_ARCHIVE_DB_NAME)
        context.getSharedPreferences(StorageConstants.PREF_SMS_ARCHIVE_SYNC, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences(StorageConstants.PREF_SMS_ARCHIVE_STATUS, Context.MODE_PRIVATE)
            .edit().clear().commit()

        // Seed 6 messages for Subscriber A (DB keeps latest 5: ids 2..6) and 3 messages for Subscriber B (ids 21..23)
        SmsArchiveDb(context).use { db ->
            val items = mutableListOf<ArchivedSms>()
            for (i in 1..6) {
                items.add(
                    ArchivedSms(
                        id = i.toLong(),
                        threadId = 10L,
                        address = "771111111",
                        body = "شبكة الكامل - كرت 100 ريال\nرقم الكرت👈510000000$i",
                        date = 1_700_000_000_000L + i * 60_000L,
                        type = Telephony.Sms.MESSAGE_TYPE_SENT
                    )
                )
            }
            for (i in 1..3) {
                items.add(
                    ArchivedSms(
                        id = 20L + i,
                        threadId = 20L,
                        address = "772222222",
                        body = "شبكة الكامل - سلفة 200 ريال - رقم الكرت👇\n520000000$i",
                        date = 1_700_001_000_000L + i * 60_000L,
                        type = Telephony.Sms.MESSAGE_TYPE_SENT
                    )
                )
            }
            db.upsertBatch(items)
        }
    }

    @Test
    fun `archive groups messages by subscriber and expands latest 5 messages on tap`() {
        // Leave READ_SMS ungranted so on-launch auto-sync does not need a mock SMS provider
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.READ_SMS, Manifest.permission.READ_CONTACTS)

        ActivityScenario.launch(SmsArchiveActivity::class.java).use {
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                runCatching {
                    composeRule.onNodeWithTag("archive_recipient_card_771111111").fetchSemanticsNode()
                    true
                }.getOrDefault(false)
            }

            // Both subscriber cards exist as grouped headers
            composeRule.onNodeWithTag("archive_recipient_card_772222222").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("archive_recipient_card_771111111").performScrollTo().assertIsDisplayed()

            // Messages are collapsed initially (NOT displayed as a flat ungrouped list)
            composeRule.onNodeWithTag("archive_msg_card_6").assertDoesNotExist()
            composeRule.onNodeWithTag("archive_msg_card_23").assertDoesNotExist()

            // Tap Subscriber A -> expands ONLY Subscriber A's latest 5 messages (ids 6..2), not #1 (evicted) and not Subscriber B
            composeRule.onNodeWithTag("archive_recipient_card_771111111").performScrollTo().performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("archive_msg_card_6").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("archive_msg_card_5").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("archive_msg_card_4").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("archive_msg_card_3").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("archive_msg_card_2").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("archive_msg_card_1").assertDoesNotExist()
            composeRule.onNodeWithTag("archive_msg_card_23").assertDoesNotExist()

            // Scroll LazyColumn back up to Subscriber B and tap -> switches expansion to Subscriber B's 3 messages
            composeRule.onNodeWithTag("archive_list").performScrollToKey("772222222")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("archive_recipient_card_772222222").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("archive_msg_card_23").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("archive_msg_card_22").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("archive_msg_card_21").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("archive_msg_card_6").assertDoesNotExist()
        }
    }
}
