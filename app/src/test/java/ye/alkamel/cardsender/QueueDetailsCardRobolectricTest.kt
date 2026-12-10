package ye.alkamel.cardsender

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ye.alkamel.cardsender.ui.navigation.AppRoute
import ye.alkamel.cardsender.ui.screens.OperationsScreen
import ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class QueueDetailsCardRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, StorageConstants.PENDING_QUEUE_FILE).delete()
        File(context.filesDir, StorageConstants.OPERATIONS_LOG_FILE).delete()
        CardStore.initializeFiles(context)
    }

    @Test
    fun `clicking Queue Transfers card when queue is empty opens details sheet with empty state and review navigation`() {
        var navigatedRoute: AppRoute? = null
        composeRule.setContent {
            AlKamelSalesTheme {
                OperationsScreen(
                    onOpenDrawer = {},
                    onNavigateSubRoute = { navigatedRoute = it }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("ops_queue_summary_card"))
        composeRule.onNodeWithTag("ops_queue_summary_card").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("ops_queue_details_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("queue_sheet_empty_state").assertIsDisplayed()
        composeRule.onNodeWithText("الطابور فارغ حالياً").assertIsDisplayed()

        composeRule.onNodeWithTag("queue_sheet_open_review_btn")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertEquals(AppRoute.SmsReview, navigatedRoute)
    }

    @Test
    fun `clicking Queue Transfers card when queue has REVIEW item shows item details and error reason`() {
        PendingQueue.enqueue(
            context = context,
            fingerprint = "fp-ui-queue-1",
            amount = 100,
            phone = "777123456",
            sim = SimRouting.SIM1,
            subscriptionId = 11
        )
        val row = PendingQueue.pending(context).first()
        PendingQueue.attachAllocatedCard(context, row.id, "99887766")
        PendingQueue.markForReview(context, row.id, "فشل إرسال SMS عبر الشريحة 1: لا توجد خدمة شبكة حالياً")

        composeRule.setContent {
            AlKamelSalesTheme {
                OperationsScreen(
                    onOpenDrawer = {},
                    onNavigateSubRoute = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("ops_queue_summary_card"))
        composeRule.onNodeWithTag("ops_queue_summary_card").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("ops_queue_details_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("queue_sheet_item_${row.id}").assertIsDisplayed()
        composeRule.onNodeWithTag("queue_sheet_retry_${row.id}").assertIsDisplayed()
    }
}
