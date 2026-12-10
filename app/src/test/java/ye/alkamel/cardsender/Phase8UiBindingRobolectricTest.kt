package ye.alkamel.cardsender

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ye.alkamel.cardsender.ui.screens.AddCardsScreen
import ye.alkamel.cardsender.ui.screens.AlternateNumbersScreen
import ye.alkamel.cardsender.ui.screens.CategoriesScreen
import ye.alkamel.cardsender.ui.screens.CategoryPrefixesScreen
import ye.alkamel.cardsender.ui.screens.CollectAndWinScreen
import ye.alkamel.cardsender.ui.screens.CustomWalletFormatsScreen
import ye.alkamel.cardsender.ui.screens.InventoryScreen
import ye.alkamel.cardsender.ui.screens.LoansScreen
import ye.alkamel.cardsender.ui.screens.MessageSettingsScreen
import ye.alkamel.cardsender.ui.screens.OperationsScreen
import ye.alkamel.cardsender.ui.screens.SalesScreen
import ye.alkamel.cardsender.ui.screens.StockAlertsScreen
import ye.alkamel.cardsender.ui.screens.UnavailableCardsScreen
import ye.alkamel.cardsender.ui.theme.AlKamelSalesTheme

/**
 * Phase 8 Compose UI Wiring Verification Tests via Robolectric.
 * Exercises real UI inputs, buttons, search (Arabic + digits), toggles,
 * add/edit/delete flows with confirmation dialogs, and confirms persistence
 * in the original storage engines.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi")
class Phase8UiBindingRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        CardStore.initializeFiles(context)
    }

    @Test
    fun `categories screen adds new category and persists to CardStore`() {
        composeRule.setContent {
            AlKamelSalesTheme {
                CategoriesScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("categories_new_amount_input").performTextInput("750")
        composeRule.onNodeWithTag("categories_add_btn").performClick()
        composeRule.waitForIdle()

        assertTrue(CardStore.categories(context, 1).contains(750))
    }

    @Test
    fun `add cards screen saves cards and persists to CardStore`() {
        composeRule.setContent {
            AlKamelSalesTheme {
                AddCardsScreen(onBack = {}, onOpenCategories = {}, onOpenMoveCards = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("add_cards_multiline_input"))
        composeRule.onNodeWithTag("add_cards_multiline_input").performTextReplacement("55667788\n55667799")
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("add_cards_save_btn"))
        composeRule.onNodeWithTag("add_cards_save_btn").performClick()
        composeRule.waitForIdle()

        val firstCategory = CardStore.categories(context, 1).first()
        assertEquals(2, CardStore.count(context, firstCategory, 1))
    }

    @Test
    fun `inventory screen displays real stock and searches card number`() {
        val firstCategory = CardStore.categories(context, 1).first()
        CardStore.addCards(context, firstCategory, "11223344\n99887766", 1)

        composeRule.setContent {
            AlKamelSalesTheme {
                InventoryScreen(onOpenDrawer = {}, onNavigateSubRoute = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("inv_search_cards"))
        composeRule.onNodeWithTag("inv_search_cards").performTextReplacement("99887766")
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("\u206699887766\u2069"))
        composeRule.onNodeWithText("\u206699887766\u2069").assertIsDisplayed()
    }

    @Test
    fun `alternate numbers screen adds edits searches Arabic note and deletes with confirmation`() {
        composeRule.setContent {
            AlKamelSalesTheme {
                AlternateNumbersScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()

        // 1. Add new mapping via BottomSheet
        composeRule.onNodeWithTag("alt_add_btn").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("alt_draft_alternate").performTextReplacement("554433")
        composeRule.onNodeWithTag("alt_draft_phone").performTextReplacement("771122334")
        composeRule.onNodeWithTag("alt_draft_note").performTextReplacement("بقالة الأمل")
        composeRule.onNodeWithTag("alt_save_btn").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        assertEquals("771122334", ContactMap.getPhone(context, "554433", 1))
        assertEquals(1, ContactMap.all(context, 1).size)

        // 2. Search using Arabic note text
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("alt_search_bar"))
        composeRule.onNodeWithTag("alt_search_bar").performTextReplacement("الأمل")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("بقالة الأمل").assertIsDisplayed()

        // 3. Edit existing mapping without creating a duplicate
        composeRule.onNodeWithContentDescription("تعديل الرابط").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("alt_draft_alternate").performTextReplacement("554499")
        composeRule.onNodeWithTag("alt_draft_phone").performTextReplacement("779988112")
        composeRule.onNodeWithTag("alt_draft_note").performTextReplacement("بقالة الأمل المعدلة")
        composeRule.onNodeWithTag("alt_save_btn").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        assertNull(ContactMap.getPhone(context, "554433", 1))
        assertEquals("779988112", ContactMap.getPhone(context, "554499", 1))
        assertEquals(1, ContactMap.all(context, 1).size)

        // 4. Delete mapping with confirmation dialog
        composeRule.onNodeWithContentDescription("حذف الرابط").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("confirm_dialog_ok_btn").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        assertNull(ContactMap.getPhone(context, "554499", 1))
        assertEquals(0, ContactMap.all(context, 1).size)
    }

    @Test
    fun `message settings screen saves custom SIM1 and SIM2 templates and blocks over 44 chars`() {
        composeRule.setContent {
            AlKamelSalesTheme {
                MessageSettingsScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()

        // Valid save (<= 44 chars on both SIM1 and default SIM2)
        composeRule.onNodeWithTag("msg_sim1_input").performTextReplacement("كرت {السعر} ريال:")
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("msg_save_btn"))
        composeRule.onNodeWithTag("msg_save_btn").performClick()
        composeRule.waitForIdle()

        val prefs = context.getSharedPreferences(StorageConstants.PREF_MESSAGE_SETTINGS, Context.MODE_PRIVATE)
        assertEquals("كرت {السعر} ريال:", prefs.getString("template_sim1", null))
        assertEquals("كرت {السعر} ريال:", prefs.getString("template", null))

        // Invalid (> 44 chars) must NOT overwrite persisted template
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("msg_sim1_input"))
        composeRule.onNodeWithTag("msg_sim1_input")
            .performTextReplacement("نص طويل جداً يتجاوز الحد الأقصى المسموح به وهو أربعة وأربعون حرفاً")
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("msg_save_btn"))
        composeRule.onNodeWithTag("msg_save_btn").performClick()
        composeRule.waitForIdle()
        assertEquals("كرت {السعر} ريال:", prefs.getString("template_sim1", null))

        // Reset button restores the exact new 2-line default template and saves cleanly
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("msg_reset_btn"))
        composeRule.onNodeWithTag("msg_reset_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("msg_save_btn"))
        composeRule.onNodeWithTag("msg_save_btn").performClick()
        composeRule.waitForIdle()
        assertEquals(StorageConstants.DEFAULT_CARD_SMS_TEMPLATE, prefs.getString("template_sim1", null))
        assertEquals(StorageConstants.DEFAULT_CARD_SMS_TEMPLATE, prefs.getString("template_sim2", null))
    }

    @Test
    fun `stock alerts screen persists updated threshold`() {
        composeRule.setContent {
            AlKamelSalesTheme {
                StockAlertsScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("alert_threshold_100"))
        composeRule.onNodeWithTag("alert_threshold_100").performTextReplacement("35")
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("alerts_save_btn"))
        composeRule.onNodeWithTag("alerts_save_btn").performClick()
        composeRule.waitForIdle()

        assertEquals(35, StockNotification.getThreshold(context, 100, 1))
    }

    @Test
    fun `category prefixes screen saves prefix per category`() {
        composeRule.setContent {
            AlKamelSalesTheme {
                CategoryPrefixesScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("prefix_input_100"))
        composeRule.onNodeWithTag("prefix_input_100").performTextReplacement("41")
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("prefixes_save_btn"))
        composeRule.onNodeWithTag("prefixes_save_btn").performClick()
        composeRule.waitForIdle()

        val prefs = context.getSharedPreferences(StorageConstants.PREF_CATEGORY_PREFIXES_SIM1, Context.MODE_PRIVATE)
        assertEquals("41", prefs.getString("100", null))
    }

    @Test
    fun `loans screen toggles service and reflects persisted state`() {
        composeRule.setContent {
            AlKamelSalesTheme {
                LoansScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()
        assertTrue(LoanManager.isServiceEnabled(context))
        composeRule.onNodeWithTag("loans_toggle_switch").performClick()
        composeRule.waitForIdle()
        assertFalse(LoanManager.isServiceEnabled(context))
    }

    @Test
    fun `collect and win screen toggles program and saves rule`() {
        composeRule.setContent {
            AlKamelSalesTheme {
                CollectAndWinScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("rewards_toggle_switch").performClick()
        composeRule.waitForIdle()
        assertTrue(RewardManager.isEnabled(context))

        composeRule.onNodeWithTag("rewards_add_rule_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("reward_purchase_amount").performTextReplacement("250")
        composeRule.onNodeWithTag("reward_required_count").performTextReplacement("10")
        composeRule.onNodeWithTag("reward_gift_amount").performTextReplacement("100")
        composeRule.onNodeWithTag("reward_save_rule_btn").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        assertEquals(1, RewardManager.rules(context).size)
        assertEquals(250, RewardManager.rules(context).first().purchaseAmount)
    }

    @Test
    fun `unavailable cards screen toggles service and saves apology message`() {
        composeRule.setContent {
            AlKamelSalesTheme {
                UnavailableCardsScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("unavailable_toggle_switch").performClick()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("unavailable_message_input"))
        composeRule.onNodeWithTag("unavailable_message_input").performTextReplacement("عذراً الكرت غير متوفر الآن")
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("unavailable_save_btn"))
        composeRule.onNodeWithTag("unavailable_save_btn").performClick()
        composeRule.waitForIdle()

        assertTrue(UnavailableCardManager.isEnabled(context))
        assertEquals("عذراً الكرت غير متوفر الآن", UnavailableCardManager.message(context))
    }

    @Test
    fun `custom wallet formats screen adds edits and deletes wallet format`() {
        composeRule.setContent {
            AlKamelSalesTheme {
                CustomWalletFormatsScreen(onBack = {})
            }
        }
        composeRule.waitForIdle()

        // Add
        composeRule.onNodeWithTag("wallet_add_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wallet_name_input").performTextReplacement("محفظة تجريبية")
        composeRule.onNodeWithTag("wallet_sender_input").performTextReplacement("CashTest")
        composeRule.onNodeWithTag("wallet_sample_input").performTextReplacement("تم استلام مبلغ 250 ريال")
        composeRule.onNodeWithTag("wallet_save_btn").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        val prefs = context.getSharedPreferences(StorageConstants.PREF_CUSTOM_WALLET_SMS, Context.MODE_PRIVATE)
        val rawAfterAdd = prefs.getString("wallets", "[]").orEmpty()
        assertTrue(rawAfterAdd.contains("CashTest"))
        assertTrue(rawAfterAdd.contains("محفظة تجريبية"))

        // Edit without duplicating
        composeRule.onNodeWithContentDescription("تعديل الصيغة").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("wallet_name_input").performTextReplacement("محفظة محدثة")
        composeRule.onNodeWithTag("wallet_save_btn").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()

        val rawAfterEdit = prefs.getString("wallets", "[]").orEmpty()
        assertTrue(rawAfterEdit.contains("محفظة محدثة"))
        assertFalse(rawAfterEdit.contains("محفظة تجريبية"))

        // Delete with confirmation
        composeRule.onNodeWithContentDescription("حذف الصيغة").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("confirm_dialog_ok_btn").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertEquals("[]", prefs.getString("wallets", "[]"))
    }

    @Test
    fun `operations screen displays processing log and filters with Arabic error text`() {
        OperationLog.start(context, 250, "776655443", "33445566", "q_1", 1)
        OperationLog.markQueueReview(context, "q_1", "نقص مخزون فئة 250")

        composeRule.setContent {
            AlKamelSalesTheme {
                OperationsScreen(onOpenDrawer = {}, onNavigateSubRoute = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("ops_search_bar"))
        composeRule.onNodeWithTag("ops_search_bar").performTextReplacement("نقص مخزون")
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(
            hasText("كرت: \u206633445566\u2069 • نقص مخزون فئة 250")
        )
        composeRule.onNodeWithText("كرت: \u206633445566\u2069 • نقص مخزون فئة 250").assertIsDisplayed()
    }

    @Test
    fun `sales screen displays real recorded sale and filters by digits`() {
        CardStore.recordSale(context, 500, "779988776", "8877665544", 1)
        composeRule.setContent {
            AlKamelSalesTheme {
                SalesScreen(onOpenDrawer = {}, onNavigateSubRoute = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sales_mode_sales").performClick()
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(hasTestTag("sales_search_bar"))
        composeRule.onNodeWithTag("sales_search_bar").performTextReplacement("8877665544")
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollToIndexAction()).performScrollToNode(
            hasText("رقم الكرت: \u20668877665544\u2069")
        )
        composeRule.onNodeWithText("رقم الكرت: \u20668877665544\u2069").assertIsDisplayed()
    }
}
