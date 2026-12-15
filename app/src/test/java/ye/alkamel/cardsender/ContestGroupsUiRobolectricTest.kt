package ye.alkamel.cardsender

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ye.alkamel.cardsender.ui.screens.ContestScreen
import ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme
import java.io.File
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class ContestGroupsUiRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, StorageConstants.CARDS_ROOT_DIR).deleteRecursively()
        File(context.filesDir, StorageConstants.CONTEST_DATA_FILE).delete()
        File(context.filesDir, StorageConstants.CONTEST_GROUPS_FILE).delete()
        File(context.filesDir, StorageConstants.CONTEST_OUT_OF_WINDOW_FILE).delete()
        CardStore.initializeFiles(context)
        CardStore.addCategory(context, 100, SimRouting.SIM1)
    }

    @After
    fun tearDown() {
        AlKamelBackgroundService.cancelContestExpiryWake()
    }

    @Test
    fun `contest screen shows groups only first, opens selected group questions with dates and ended badge, and returns to groups`() {
        val now = System.currentTimeMillis()
        // Build dates relative to now so Day 1 is clearly ENDED/SETTLED and Day 2 is SCHEDULED in the future
        val yesterdayCal = Calendar.getInstance().apply {
            timeInMillis = now
            add(Calendar.DAY_OF_MONTH, -1)
        }
        val yesterdayKey = ContestManager.localDayKey(yesterdayCal.timeInMillis)
        val futureStartCal = Calendar.getInstance().apply {
            timeInMillis = now
            add(Calendar.DAY_OF_MONTH, 2)
        }
        val futureDateKey = ContestManager.localDayKey(futureStartCal.timeInMillis)

        // Group A: starts yesterday with 3 daily items -> Day 1 is ended/settled at `now`, Day 3 is future SCHEDULED
        val groupA = requireNotNull(
            ContestGroupManager.createGroup(
                context = context,
                name = "مجموعة رمضان الأولى",
                startDateKey = yesterdayKey,
                dailyStartMinuteOfDay = 10 * 60,
                dailyEndMinuteOfDay = 11 * 60,
                drafts = listOf(
                    ContestGroupQuestionDraft(questionText = "سؤال أ المنتهي", correctAnswerRaw = "1001", prizeCategory = 100),
                    ContestGroupQuestionDraft(questionText = "سؤال أ الثاني", correctAnswerRaw = "1002", prizeCategory = 100),
                    ContestGroupQuestionDraft(questionText = "سؤال أ المجدول", correctAnswerRaw = "1003", prizeCategory = 100)
                ),
                nowMillis = now - 48L * 3_600_000L
            )
        )
        ContestManager.evaluateAndSettleExpired(context, now)

        // Group B: separate future group whose questions must NOT appear inside Group A
        val groupB = ContestGroupManager.createGroup(
            context = context,
            name = "مجموعة المساء الثانية",
            startDateKey = futureDateKey,
            dailyStartMinuteOfDay = 20 * 60,
            dailyEndMinuteOfDay = 21 * 60,
            drafts = listOf(
                ContestGroupQuestionDraft(questionText = "سؤال ب الخاص بالمساء", correctAnswerRaw = "2001", prizeCategory = 100)
            ),
            nowMillis = now
        )
        assertNotNull(groupB)

        val allQuestions = ContestManager.questions(context)
        val qAEnded = allQuestions.first { it.questionText == "سؤال أ المنتهي" }
        val qAScheduled = allQuestions.first { it.questionText == "سؤال أ المجدول" }
        val qBOnly = allQuestions.first { it.questionText == "سؤال ب الخاص بالمساء" }
        assertTrue(qAEnded.endsAtMillis <= now)
        assertTrue(qAScheduled.startsAtMillis > now)

        composeRule.setContent {
            AlKamelSalesTheme {
                ContestScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()

        // 1. Initial view MUST show groups list ONLY — zero flat question cards!
        composeRule.onNodeWithTag("contest_groups_list").assertIsDisplayed()
        composeRule.onAllNodesWithTag("contest_questions_list").assertCountEquals(0)
        composeRule.onAllNodesWithTag("contest_question_card_${qAEnded.id}").assertCountEquals(0)
        composeRule.onAllNodesWithTag("contest_question_card_${qBOnly.id}").assertCountEquals(0)

        // Scroll to Group A card and verify it is compact (no expanded chips/footer) and opens on tap
        composeRule.onNodeWithTag("contest_groups_list")
            .performScrollToNode(hasTestTag("contest_group_card_${groupA.id}"))
        composeRule.onNodeWithTag("contest_group_card_${groupA.id}").assertIsDisplayed()
        composeRule.onNodeWithText("مجموعة رمضان الأولى").assertIsDisplayed()
        composeRule.onAllNodesWithTag("contest_question_date_${qAEnded.id}").assertCountEquals(0)
        composeRule.onNodeWithTag("contest_group_card_${groupA.id}").performClick()
        composeRule.waitForIdle()

        // 2. Inside Group A: shows ONLY Group A's questions, NOT Group B's!
        composeRule.onNodeWithTag("contest_questions_list").assertIsDisplayed()
        composeRule.onAllNodesWithTag("contest_question_card_${qBOnly.id}").assertCountEquals(0)

        // Ended question displays clear date box AND distinct "منتهي" badge
        composeRule.onNodeWithTag("contest_questions_list")
            .performScrollToNode(hasTestTag("contest_question_card_${qAEnded.id}"))
        composeRule.onNodeWithTag("contest_question_card_${qAEnded.id}").assertIsDisplayed()
        composeRule.onNodeWithTag("contest_question_date_${qAEnded.id}").assertIsDisplayed()
        composeRule.onNodeWithTag("contest_ended_badge_${qAEnded.id}").assertIsDisplayed()

        // Scheduled future question displays its date box and does NOT display "منتهي" badge
        composeRule.onNodeWithTag("contest_questions_list")
            .performScrollToNode(hasTestTag("contest_question_card_${qAScheduled.id}"))
        composeRule.onNodeWithTag("contest_question_card_${qAScheduled.id}").assertIsDisplayed()
        composeRule.onNodeWithTag("contest_question_date_${qAScheduled.id}").assertIsDisplayed()
        composeRule.onAllNodesWithTag("contest_ended_badge_${qAScheduled.id}").assertCountEquals(0)

        // 3. Clicking "العودة للمجموعات" returns cleanly to the groups-only list
        composeRule.onNodeWithTag("contest_questions_list")
            .performScrollToNode(hasTestTag("contest_back_to_groups_button"))
        composeRule.onNodeWithTag("contest_back_to_groups_button").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("contest_groups_list").assertIsDisplayed()
        composeRule.onAllNodesWithTag("contest_questions_list").assertCountEquals(0)
    }
}
