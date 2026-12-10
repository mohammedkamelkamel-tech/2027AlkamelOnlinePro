package ye.alkamel.cardsender

import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.alkamel.sales.ui.graphics.RadialMetricRing
import com.alkamel.sales.ui.graphics.SalesSmoothAreaChart
import com.alkamel.sales.ui.graphics.TriColorAmbientGlow
import com.alkamel.sales.ui.graphics3d.Interactive3DBentoCard
import com.alkamel.sales.ui.theme.AlkamelSalesTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ye.alkamel.cardsender.ui.screens.CollectAndWinScreen
import ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class CollectAndWinAnd3DBentoRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        CardStore.initializeFiles(context)
        context.getSharedPreferences(StorageConstants.PREF_COLLECT_WIN, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun `reward manager supports custom and same-category rules simultaneously with independent toggles and counters`() {
        CardStore.addCards(context, 100, "100001\n100002", 1)
        CardStore.addCards(context, 250, "250001\n250002", 1)
        RewardManager.setEnabled(context, true)

        assertTrue(RewardManager.saveRule(context, 250, 2, 100, RewardManager.RuleType.CUSTOM_CATEGORY))
        assertTrue(RewardManager.saveRule(context, 250, 3, 250, RewardManager.RuleType.SAME_CATEGORY))

        val rules = RewardManager.rules(context)
        assertEquals(2, rules.size)
        val customRule = rules.first { it.ruleType == RewardManager.RuleType.CUSTOM_CATEGORY }
        val sameRule = rules.first { it.ruleType == RewardManager.RuleType.SAME_CATEGORY }
        assertEquals("R-250", customRule.id)
        assertEquals("R-SAME-250", sameRule.id)
        assertEquals(100, customRule.giftAmount)
        assertEquals(250, sameRule.giftAmount)

        // Purchase 1: both counters advance to 1, no gifts yet
        assertTrue(RewardManager.recordPurchaseAll(context, "771234567", 250, 1, 1).isEmpty())
        assertEquals(1, RewardManager.countForRule(context, "771234567", customRule))
        assertEquals(1, RewardManager.countForRule(context, "771234567", sameRule))

        // Purchase 2: customRule triggers (2/2 -> 100 riyal gift), sameRule advances to 2/3
        val giftsAt2 = RewardManager.recordPurchaseAll(context, "771234567", 250, 1, 1)
        assertEquals(1, giftsAt2.size)
        assertEquals(customRule.id, giftsAt2[0].ruleId)
        assertEquals(100, giftsAt2[0].giftAmount)
        assertEquals(2, RewardManager.countForRule(context, "771234567", sameRule))

        // Completing customRule gift resets ONLY customRule counter, preserving sameRule progress (2)
        RewardManager.finishGift(context, giftsAt2[0].id, true)
        assertEquals(0, RewardManager.countForRule(context, "771234567", customRule))
        assertEquals(2, RewardManager.countForRule(context, "771234567", sameRule))

        // Disable customRule independently -> purchase 3 advances ONLY sameRule and triggers 250 riyal gift
        assertTrue(RewardManager.setRuleEnabled(context, customRule.id, false))
        val giftsAt3 = RewardManager.recordPurchaseAll(context, "771234567", 250, 1, 1)
        assertEquals(1, giftsAt3.size)
        assertEquals(sameRule.id, giftsAt3[0].ruleId)
        assertEquals(250, giftsAt3[0].giftAmount)
        assertEquals(0, RewardManager.countForRule(context, "771234567", customRule))

        RewardManager.finishGift(context, giftsAt3[0].id, true)
        assertEquals(0, RewardManager.countForRule(context, "771234567", sameRule))
        assertEquals(2, RewardManager.history(context).size)
    }

    @Test
    fun `reward manager triggers both custom and same-category gifts together when both enabled and thresholds coincide`() {
        CardStore.addCards(context, 100, "111001", 1)
        CardStore.addCards(context, 250, "222001", 1)
        RewardManager.setEnabled(context, true)
        RewardManager.saveRule(context, 250, 2, 100, RewardManager.RuleType.CUSTOM_CATEGORY)
        RewardManager.saveRule(context, 250, 2, 250, RewardManager.RuleType.SAME_CATEGORY)

        assertTrue(RewardManager.recordPurchaseAll(context, "779998877", 250, 1, 1).isEmpty())
        val bothGifts = RewardManager.recordPurchaseAll(context, "779998877", 250, 1, 1)
        assertEquals(2, bothGifts.size)
        assertTrue(bothGifts.any { it.ruleId == "R-250" && it.giftAmount == 100 })
        assertTrue(bothGifts.any { it.ruleId == "R-SAME-250" && it.giftAmount == 250 })
    }

    @Test
    fun `collect and win screen shows live status badge, creates same-category rule, and toggles per-rule switch`() {
        composeRule.setContent {
            AlKamelSalesTheme(darkTheme = true) {
                CollectAndWinScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()

        // Title & initial disabled status badge visible
        composeRule.onNodeWithTag("rewards_master_title").assertIsDisplayed()
        composeRule.onNodeWithText("ملغى / متوقف").assertIsDisplayed()

        // Enable program -> live status switches to «مفعّل الآن»
        composeRule.onNodeWithTag("rewards_toggle_switch").performClick()
        composeRule.waitForIdle()
        assertTrue(RewardManager.isEnabled(context))
        composeRule.onNodeWithText("مفعّل الآن").assertIsDisplayed()

        // Open add rule sheet & pick SAME_CATEGORY mode (no gift amount input required)
        composeRule.onNodeWithTag("rewards_add_rule_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reward_mode_same").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reward_purchase_amount").performTextReplacement("250")
        composeRule.onNodeWithTag("reward_required_count").performTextReplacement("5")
        composeRule.onNodeWithTag("reward_save_rule_btn").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        val saved = RewardManager.rules(context)
        assertEquals(1, saved.size)
        assertEquals(RewardManager.RuleType.SAME_CATEGORY, saved[0].ruleType)
        assertEquals(250, saved[0].giftAmount)
        assertTrue(saved[0].enabled)

        // Scroll to the new rule card and toggle per-rule switch independently to disable rule
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("reward_rule_card_R-SAME-250"))
        composeRule.onNodeWithTag("reward_rule_toggle_R-SAME-250").performClick()
        composeRule.waitForIdle()
        assertFalse(RewardManager.rules(context).first { it.id == "R-SAME-250" }.enabled)
    }

    @Test
    fun `arabicTextFormat isolates LTR tokens and formats unified default SIM label cleanly`() {
        assertEquals("\u2066458\u2069", ArabicTextFormat.number(458))
        assertEquals("الشريحة الافتراضية", ArabicTextFormat.simLabel())
    }

    @Test
    fun `reference theme, graphics, and Interactive3DBentoCard render cleanly`() {
        composeRule.setContent {
            AlkamelSalesTheme(darkTheme = true) {
                androidx.compose.foundation.layout.Box(modifier = Modifier.fillMaxWidth()) {
                    TriColorAmbientGlow()
                    Interactive3DBentoCard(modifier = Modifier.fillMaxWidth(), darkTheme = true) {
                        androidx.compose.foundation.layout.Column {
                            Text("بطاقة 3D")
                            RadialMetricRing(progress = 0.72f) {
                                Text("72%")
                            }
                            SalesSmoothAreaChart(
                                values = listOf(10f, 25f, 18f, 42f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(80.dp)
                            )
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("بطاقة 3D").assertIsDisplayed()
        composeRule.onNodeWithText("72%").assertIsDisplayed()
    }
}
