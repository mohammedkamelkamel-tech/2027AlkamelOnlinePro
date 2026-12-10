package ye.alkamel.cardsender

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Dynamic variable descriptor shown as one-tap insertion chips inside
 * «جميع صيغ الرسائل الخاصة بسلفني».
 */
data class SalafniTemplateVariable(
    val token: String,
    val label: String
)

/**
 * Runtime values substituted into a Salafni SMS template when dispatching actual SMS messages
 * or rendering a live preview inside the UI.
 */
data class SalafniTemplateValues(
    val cardAmount: Int = 0,
    val cardNumber: String = "",
    val customerPhone: String = "",
    val loanAmount: Int = 0,
    val remainingLoan: Int = 0,
    val remainingCredit: Int = 0,
    val purchaseCount: Int = 0,
    val requiredPurchases: Int = LoanManager.REQUIRED_PURCHASES
)

/**
 * All 11 SMS templates used across the «سلفني» (Salafni loans & subscriber credit) flows.
 * Every default template is strictly <= 69 UTF-16 characters (including `\n` line breaks,
 * spaces, symbols, and placeholder tokens) to fit cleanly within a single Arabic SMS segment.
 */
enum class SalafniMessageTemplateKey(
    val storageKey: String,
    val title: String,
    val description: String,
    val defaultTemplate: String,
    val variables: List<SalafniTemplateVariable>,
    val sampleValues: SalafniTemplateValues,
    val requiresCardNumber: Boolean = false
) {
    CARD_DISPATCH(
        storageKey = "card_dispatch",
        title = "صيغة إرسال كرت السلفة",
        description = "تُرسل للمشترك عند صرف كرت سلفة عبر رسالة «سلفني» أو السلفة اليدوية السريعة.",
        defaultTemplate = "شبكة الكامل - سلفة {المبلغ} ريال - رقم الكرت👇\n{رقم_الكرت}",
        variables = listOf(
            SalafniTemplateVariable("{المبلغ}", "مبلغ السلفة"),
            SalafniTemplateVariable("{الفئة}", "فئة الكرت"),
            SalafniTemplateVariable("{رقم_الكرت}", "رقم الكرت"),
            SalafniTemplateVariable("{رقم_العميل}", "رقم العميل")
        ),
        sampleValues = SalafniTemplateValues(
            cardAmount = 100,
            cardNumber = "4198937142",
            customerPhone = "772072056",
            loanAmount = 100
        ),
        requiresCardNumber = true
    ),

    CARD_WITH_LOAN_DEDUCTION(
        storageKey = "card_with_loan_deduction",
        title = "صيغة إرسال الكرت وخصم السلفة بنفس الوقت",
        description = "تُرسل عند تحويل مبلغ يكفي لسداد السلفة وصرف كرت بالفائض في نفس الرسالة.",
        defaultTemplate = "كرت {الفئة} ريال\nرقم الكرت👈{رقم_الكرت}\nخصم سلفة {مبلغ_السلفة} ريال",
        variables = listOf(
            SalafniTemplateVariable("{الفئة}", "فئة الكرت"),
            SalafniTemplateVariable("{رقم_الكرت}", "رقم الكرت"),
            SalafniTemplateVariable("{مبلغ_السلفة}", "مبلغ السلفة المخصوم"),
            SalafniTemplateVariable("{رقم_العميل}", "رقم العميل"),
            SalafniTemplateVariable("{الرصيد_الدائن}", "الرصيد الدائن المتبقي")
        ),
        sampleValues = SalafniTemplateValues(
            cardAmount = 100,
            cardNumber = "4198937142",
            customerPhone = "772072056",
            loanAmount = 100,
            remainingLoan = 0,
            remainingCredit = 0
        ),
        requiresCardNumber = true
    ),

    LOAN_DEDUCTION_FULL(
        storageKey = "loan_deduction_full",
        title = "صيغة خصم السلفة (سداد كامل)",
        description = "تُرسل عند خصم حوالة المشترك لسداد كامل مبلغ السلفة القائمة دون فائض.",
        defaultTemplate = "شبكة الكامل: تم خصم {مبلغ_السلفة} ريال وسداد كامل السلفة (المتبقي 0).",
        variables = listOf(
            SalafniTemplateVariable("{مبلغ_السلفة}", "المبلغ المخصوم"),
            SalafniTemplateVariable("{المتبقي}", "المتبقي من السلفة"),
            SalafniTemplateVariable("{رقم_العميل}", "رقم العميل")
        ),
        sampleValues = SalafniTemplateValues(
            customerPhone = "772072056",
            loanAmount = 100,
            remainingLoan = 0
        )
    ),

    LOAN_DEDUCTION_PARTIAL(
        storageKey = "loan_deduction_partial",
        title = "صيغة خصم السلفة (خصم جزئي مع متبقٍ)",
        description = "تُرسل عند خصم جزء من مبلغ السلفة من حوالة المشترك وبقاء رصيد متبقٍ عليه.",
        defaultTemplate = "تم خصم {مبلغ_السلفة} ريال من السلفة، المتبقي: {المتبقي} ريال.",
        variables = listOf(
            SalafniTemplateVariable("{مبلغ_السلفة}", "المبلغ المخصوم"),
            SalafniTemplateVariable("{المتبقي}", "المتبقي من السلفة"),
            SalafniTemplateVariable("{رقم_العميل}", "رقم العميل")
        ),
        sampleValues = SalafniTemplateValues(
            customerPhone = "772072056",
            loanAmount = 100,
            remainingLoan = 100
        )
    ),

    SERVICE_DISABLED(
        storageKey = "service_disabled",
        title = "صيغة في حال خدمة «سلفني» متوقفة",
        description = "تُرسل تلقائياً عندما يرسل المشترك كلمة «سلفني» بينما صرف السلف الجديدة متوقف.",
        defaultTemplate = "خدمة سلفني متوقفة حالياً. لا يتم صرف سلف جديدة.",
        variables = listOf(
            SalafniTemplateVariable("{رقم_العميل}", "رقم العميل")
        ),
        sampleValues = SalafniTemplateValues(
            customerPhone = "772072056"
        )
    ),

    NOT_ELIGIBLE_PURCHASES(
        storageKey = "not_eligible_purchases",
        title = "صيغة عدم استيفاء عدد المشتريات المطلوب",
        description = "تُرسل عند طلب «سلفني» قبل إتمام الحد الأدنى من المشتريات المؤكدة.",
        defaultTemplate = "سلفني تتطلب شراء {المطلوب} كروت على الأقل. مشترياتك: {المشتريات}.",
        variables = listOf(
            SalafniTemplateVariable("{المطلوب}", "الحد الأدنى"),
            SalafniTemplateVariable("{المشتريات}", "مشتريات العميل"),
            SalafniTemplateVariable("{رقم_العميل}", "رقم العميل")
        ),
        sampleValues = SalafniTemplateValues(
            customerPhone = "772072056",
            purchaseCount = 4,
            requiredPurchases = LoanManager.REQUIRED_PURCHASES
        )
    ),

    ALREADY_HAS_LOAN(
        storageKey = "already_has_loan",
        title = "صيغة وجود سلفة سابقة لم تُسدد",
        description = "تُرسل إذا طلب المشترك سلفة جديدة ولديه سلفة قائمة لم تُسدد بعد.",
        defaultTemplate = "عذراً، لديك سلفة غير مسددة. لا يمكن طلب سلفة قبل السداد.",
        variables = listOf(
            SalafniTemplateVariable("{رقم_العميل}", "رقم العميل"),
            SalafniTemplateVariable("{المتبقي}", "المتبقي من السلفة"),
            SalafniTemplateVariable("{مبلغ_السلفة}", "مبلغ السلفة")
        ),
        sampleValues = SalafniTemplateValues(
            customerPhone = "772072056",
            loanAmount = 100,
            remainingLoan = 100
        )
    ),

    REQUEST_IN_PROGRESS(
        storageKey = "request_in_progress",
        title = "صيغة تكرار الطلب أو قيد المعالجة",
        description = "تُرسل إذا أرسل المشترك طلب «سلفني» مكرراً بينما طلبه قيد التنفيذ.",
        defaultTemplate = "طلبك قيد المعالجة أو لديك سلفة قائمة. لا يمكن تكرار الطلب.",
        variables = listOf(
            SalafniTemplateVariable("{رقم_العميل}", "رقم العميل")
        ),
        sampleValues = SalafniTemplateValues(
            customerPhone = "772072056"
        )
    ),

    OUT_OF_STOCK(
        storageKey = "out_of_stock",
        title = "صيغة عدم توفر كرت سلفة في المخزون",
        description = "تُرسل عند طلب «سلفني» وعدم وجود كرت متوفر في مخزون فئة السلفة.",
        defaultTemplate = "عذراً، لا يتوفر حالياً كرت سلفة بقيمة {المبلغ} ريال. حاول لاحقاً.",
        variables = listOf(
            SalafniTemplateVariable("{المبلغ}", "مبلغ السلفة"),
            SalafniTemplateVariable("{الفئة}", "فئة الكرت"),
            SalafniTemplateVariable("{رقم_العميل}", "رقم العميل")
        ),
        sampleValues = SalafniTemplateValues(
            cardAmount = 100,
            loanAmount = 100,
            customerPhone = "772072056"
        )
    ),

    SEND_FAILED(
        storageKey = "send_failed",
        title = "صيغة تعذر إرسال كرت السلفة مؤقتاً",
        description = "تُرسل كإشعار بديل عند حدوث خطأ تقني لحظي أثناء إرسال كرت السلفة.",
        defaultTemplate = "تعذر إرسال كرت السلفة حالياً. حاول لاحقاً.",
        variables = listOf(
            SalafniTemplateVariable("{المبلغ}", "مبلغ السلفة"),
            SalafniTemplateVariable("{رقم_العميل}", "رقم العميل")
        ),
        sampleValues = SalafniTemplateValues(
            cardAmount = 100,
            loanAmount = 100,
            customerPhone = "772072056"
        )
    ),

    CREDIT_REMAINING_SUFFIX(
        storageKey = "credit_remaining_suffix",
        title = "صيغة إشعار الرصيد الدائن المتبقي",
        description = "تُضاف تلقائياً لرسالة الكرت عند بقاء رصيد دائن موجب للمشترك بعد الصرف أو سداد السلفة.",
        defaultTemplate = "الرصيد الدائن المتبقي لك: {الرصيد_الدائن} ريال. شكراً لك.",
        variables = listOf(
            SalafniTemplateVariable("{الرصيد_الدائن}", "الرصيد الدائن المتبقي"),
            SalafniTemplateVariable("{المتبقي}", "الرصيد المتبقي"),
            SalafniTemplateVariable("{الفئة}", "فئة الكرت"),
            SalafniTemplateVariable("{رقم_العميل}", "رقم العميل")
        ),
        sampleValues = SalafniTemplateValues(
            cardAmount = 200,
            customerPhone = "772072056",
            remainingCredit = 30
        )
    )
}

/**
 * Persistent store, per-template enable/disable controller, and variable-rendering engine
 * for all «سلفني» SMS templates.
 *
 * Persisted synchronously in [StorageConstants.PREF_SALFNI_SETTINGS] so template texts and
 * enable/disable switches survive app close/device reboot immediately and are automatically
 * included in full Backup/Restore.
 */
object SalafniMessageTemplates {
    const val MAX_RECOMMENDED_LENGTH = 69

    private const val PREF_KEY_PREFIX = "salafni_msg_tpl_"
    private const val PREF_ENABLED_PREFIX = "salafni_msg_enabled_"
    private val _changes = MutableStateFlow(0L)
    val changes: StateFlow<Long> = _changes.asStateFlow()

    fun notifyExternalChange() {
        _changes.update { it + 1L }
    }

    /**
     * Exact SMS character count including `\n` line breaks (normalizing `\r\n` to `\n`).
     */
    fun charLength(text: String): Int = text.replace("\r\n", "\n").length

    private fun prefs(context: Context) =
        context.getSharedPreferences(StorageConstants.PREF_SALFNI_SETTINGS, Context.MODE_PRIVATE)

    private fun prefKey(key: SalafniMessageTemplateKey): String = "$PREF_KEY_PREFIX${key.storageKey}"

    private fun enabledPrefKey(key: SalafniMessageTemplateKey): String = "$PREF_ENABLED_PREFIX${key.storageKey}"

    fun isEnabled(context: Context, key: SalafniMessageTemplateKey): Boolean =
        prefs(context).getBoolean(enabledPrefKey(key), true)

    fun loadAllEnabled(context: Context): Map<SalafniMessageTemplateKey, Boolean> {
        val shared = prefs(context)
        return SalafniMessageTemplateKey.entries.associateWith { key ->
            shared.getBoolean(enabledPrefKey(key), true)
        }
    }

    fun setEnabled(context: Context, key: SalafniMessageTemplateKey, enabled: Boolean): Boolean {
        val ok = prefs(context).edit().putBoolean(enabledPrefKey(key), enabled).commit()
        notifyExternalChange()
        return ok
    }

    fun isLoanDeductionNoticeEnabled(context: Context, remainingAmount: Int): Boolean {
        val key = if (remainingAmount > 0) {
            SalafniMessageTemplateKey.LOAN_DEDUCTION_PARTIAL
        } else {
            SalafniMessageTemplateKey.LOAN_DEDUCTION_FULL
        }
        return isEnabled(context, key)
    }

    fun load(context: Context, key: SalafniMessageTemplateKey): String {
        val saved = prefs(context).getString(prefKey(key), null)
        return saved?.takeIf { it.isNotBlank() } ?: key.defaultTemplate
    }

    fun loadAll(context: Context): Map<SalafniMessageTemplateKey, String> {
        val shared = prefs(context)
        return SalafniMessageTemplateKey.entries.associateWith { key ->
            shared.getString(prefKey(key), null)?.takeIf { it.isNotBlank() } ?: key.defaultTemplate
        }
    }

    fun isCustomized(context: Context, key: SalafniMessageTemplateKey): Boolean {
        val saved = prefs(context).getString(prefKey(key), null)?.takeIf { it.isNotBlank() } ?: return false
        return saved != key.defaultTemplate
    }

    fun save(context: Context, key: SalafniMessageTemplateKey, rawTemplate: String): Boolean {
        val cleaned = normalizeStoredText(rawTemplate)
        val editor = prefs(context).edit()
        if (cleaned.isBlank() || cleaned == key.defaultTemplate) {
            editor.remove(prefKey(key))
        } else {
            editor.putString(prefKey(key), cleaned)
        }
        val ok = editor.commit()
        notifyExternalChange()
        return ok
    }

    fun saveAll(context: Context, templates: Map<SalafniMessageTemplateKey, String>): Boolean {
        val editor = prefs(context).edit()
        templates.forEach { (key, rawTemplate) ->
            val cleaned = normalizeStoredText(rawTemplate)
            if (cleaned.isBlank() || cleaned == key.defaultTemplate) {
                editor.remove(prefKey(key))
            } else {
                editor.putString(prefKey(key), cleaned)
            }
        }
        val ok = editor.commit()
        notifyExternalChange()
        return ok
    }

    fun reset(context: Context, key: SalafniMessageTemplateKey): Boolean {
        val ok = prefs(context).edit().remove(prefKey(key)).commit()
        notifyExternalChange()
        return ok
    }

    fun resetAll(context: Context): Boolean {
        val editor = prefs(context).edit()
        SalafniMessageTemplateKey.entries.forEach { key ->
            editor.remove(prefKey(key))
            editor.remove(enabledPrefKey(key))
        }
        val ok = editor.commit()
        notifyExternalChange()
        return ok
    }

    private fun normalizeStoredText(raw: String): String =
        raw.replace("\r\n", "\n").trim()

    /**
     * Renders [rawTemplate] by substituting all supported Arabic dynamic placeholders.
     */
    fun renderTemplate(
        rawTemplate: String,
        values: SalafniTemplateValues,
        ensureCardNumberIncluded: Boolean = false
    ): String {
        val effectiveAmount = when {
            values.cardAmount > 0 -> values.cardAmount
            values.loanAmount > 0 -> values.loanAmount
            else -> 0
        }
        val effectiveLoan = when {
            values.loanAmount > 0 -> values.loanAmount
            else -> effectiveAmount
        }
        val effectiveRemaining = when {
            values.remainingLoan > 0 -> values.remainingLoan
            values.remainingCredit > 0 -> values.remainingCredit
            else -> 0
        }

        val rendered = rawTemplate
            .replace("\\r\\n", "\n")
            .replace("\\n", "\n")
            .replace("\r\n", "\n")
            .replace("{الفئة}", effectiveAmount.toString())
            .replace("{السعر}", effectiveAmount.toString())
            .replace("{المبلغ}", effectiveAmount.toString())
            .replace("{رقم_الكرت}", values.cardNumber)
            .replace("{الكرت}", values.cardNumber)
            .replace("{رقم_العميل}", values.customerPhone)
            .replace("{العميل}", values.customerPhone)
            .replace("{مبلغ_السلفة}", effectiveLoan.toString())
            .replace("{السلفة}", effectiveLoan.toString())
            .replace("{المتبقي}", effectiveRemaining.toString())
            .replace("{الرصيد_الدائن}", values.remainingCredit.coerceAtLeast(0).toString())
            .replace("{الرصيد}", values.remainingCredit.coerceAtLeast(0).toString())
            .replace("{المشتريات}", values.purchaseCount.coerceAtLeast(0).toString())
            .replace("{المطلوب}", values.requiredPurchases.coerceAtLeast(0).toString())
            .trim()

        if (ensureCardNumberIncluded && values.cardNumber.isNotBlank() && !rendered.contains(values.cardNumber)) {
            return "$rendered\nرقم الكرت👈${values.cardNumber}"
        }
        return rendered
    }

    fun formatLoanCardDispatch(
        context: Context,
        phone: String,
        amount: Int,
        cardNumber: String
    ): String {
        val template = load(context, SalafniMessageTemplateKey.CARD_DISPATCH)
        return renderTemplate(
            rawTemplate = template,
            values = SalafniTemplateValues(
                cardAmount = amount,
                cardNumber = cardNumber,
                customerPhone = phone,
                loanAmount = amount
            ),
            ensureCardNumberIncluded = true
        )
    }

    fun formatCardWithLoanDeduction(
        context: Context,
        cardAmount: Int,
        cardNumber: String,
        deductedLoanAmount: Int,
        phone: String = "",
        remainingCredit: Int = 0
    ): String {
        val safeDeducted = deductedLoanAmount.coerceAtLeast(0)
        val safeCredit = remainingCredit.coerceAtLeast(0)
        val template = load(context, SalafniMessageTemplateKey.CARD_WITH_LOAN_DEDUCTION)
        val base = renderTemplate(
            rawTemplate = template,
            values = SalafniTemplateValues(
                cardAmount = cardAmount,
                cardNumber = cardNumber,
                customerPhone = phone,
                loanAmount = safeDeducted,
                remainingLoan = 0,
                remainingCredit = safeCredit
            ),
            ensureCardNumberIncluded = true
        )
        val templateHasCreditToken = template.contains("{الرصيد_الدائن}") || template.contains("{الرصيد}")
        return if (safeCredit > 0 && !templateHasCreditToken) {
            val creditLine = formatCreditRemainingLine(context, safeCredit, phone, cardAmount)
            if (creditLine.isNotBlank()) "$base\n$creditLine" else base
        } else {
            base
        }
    }

    fun formatLoanDeductionNotice(
        context: Context,
        deductedAmount: Int,
        remainingAmount: Int,
        phone: String = ""
    ): String {
        val safeDeducted = deductedAmount.coerceAtLeast(0)
        val safeRemaining = remainingAmount.coerceAtLeast(0)
        val key = if (safeRemaining > 0) {
            SalafniMessageTemplateKey.LOAN_DEDUCTION_PARTIAL
        } else {
            SalafniMessageTemplateKey.LOAN_DEDUCTION_FULL
        }
        return renderTemplate(
            rawTemplate = load(context, key),
            values = SalafniTemplateValues(
                customerPhone = phone,
                loanAmount = safeDeducted,
                remainingLoan = safeRemaining
            )
        )
    }

    fun formatServiceDisabled(context: Context, phone: String = ""): String =
        renderTemplate(
            rawTemplate = load(context, SalafniMessageTemplateKey.SERVICE_DISABLED),
            values = SalafniTemplateValues(customerPhone = phone)
        )

    fun formatNotEligiblePurchases(
        context: Context,
        phone: String,
        currentPurchases: Int,
        requiredPurchases: Int = LoanManager.REQUIRED_PURCHASES
    ): String =
        renderTemplate(
            rawTemplate = load(context, SalafniMessageTemplateKey.NOT_ELIGIBLE_PURCHASES),
            values = SalafniTemplateValues(
                customerPhone = phone,
                purchaseCount = currentPurchases,
                requiredPurchases = requiredPurchases
            )
        )

    fun formatAlreadyHasLoan(
        context: Context,
        phone: String,
        activeLoan: LoanRecord? = null
    ): String =
        renderTemplate(
            rawTemplate = load(context, SalafniMessageTemplateKey.ALREADY_HAS_LOAN),
            values = SalafniTemplateValues(
                customerPhone = phone,
                loanAmount = activeLoan?.amount ?: LoanManager.LOAN_AMOUNT,
                remainingLoan = activeLoan?.effectiveRemaining ?: LoanManager.LOAN_AMOUNT
            )
        )

    fun formatRequestInProgress(context: Context, phone: String = ""): String =
        renderTemplate(
            rawTemplate = load(context, SalafniMessageTemplateKey.REQUEST_IN_PROGRESS),
            values = SalafniTemplateValues(customerPhone = phone)
        )

    fun formatOutOfStock(
        context: Context,
        phone: String,
        amount: Int = LoanManager.LOAN_AMOUNT
    ): String =
        renderTemplate(
            rawTemplate = load(context, SalafniMessageTemplateKey.OUT_OF_STOCK),
            values = SalafniTemplateValues(
                cardAmount = amount,
                loanAmount = amount,
                customerPhone = phone
            )
        )

    fun formatSendFailed(
        context: Context,
        phone: String,
        amount: Int = LoanManager.LOAN_AMOUNT
    ): String =
        renderTemplate(
            rawTemplate = load(context, SalafniMessageTemplateKey.SEND_FAILED),
            values = SalafniTemplateValues(
                cardAmount = amount,
                loanAmount = amount,
                customerPhone = phone
            )
        )

    fun formatCreditRemainingLine(
        context: Context,
        remainingCredit: Int,
        phone: String = "",
        cardAmount: Int = 0
    ): String {
        val safeCredit = remainingCredit.coerceAtLeast(0)
        if (safeCredit <= 0) return ""
        if (!isEnabled(context, SalafniMessageTemplateKey.CREDIT_REMAINING_SUFFIX)) return ""
        return renderTemplate(
            rawTemplate = load(context, SalafniMessageTemplateKey.CREDIT_REMAINING_SUFFIX),
            values = SalafniTemplateValues(
                cardAmount = cardAmount,
                customerPhone = phone,
                remainingCredit = safeCredit
            )
        )
    }

    fun formatCreditRemainingSuffix(
        context: Context,
        remainingCredit: Int,
        phone: String = "",
        cardAmount: Int = 0
    ): String {
        val line = formatCreditRemainingLine(context, remainingCredit, phone, cardAmount)
        return if (line.isNotBlank()) "\n$line" else ""
    }
}
