package ye.alkamel.cardsender.ui.theme

import java.text.NumberFormat
import java.util.Locale

/**
 * Bidirectional (BiDi) & Numeric formatting utilities for Arabic RTL UI.
 * Prevents phone numbers, card codes, dates, license codes, and SIM labels
 * from reversing or jumbling inside mixed Arabic sentences.
 */
object ArabicTextFormat {
    private const val LRI = "\u2066"
    private const val PDI = "\u2069"

    /** Isolates LTR tokens (phone numbers, card serials, dates, codes) inside Arabic RTL copy. */
    fun ltr(value: String): String = "$LRI$value$PDI"

    /** Formats integers cleanly with Western Arabic digits and thousand separators. */
    fun number(value: Int): String = ltr(NumberFormat.getIntegerInstance(Locale.US).format(value))

    fun number(value: Long): String = ltr(NumberFormat.getIntegerInstance(Locale.US).format(value))

    /** Formats Yemeni Riyal currency amounts cleanly inside RTL strings. */
    fun riyal(amount: Int): String = "${number(amount)} ريال"

    /** Returns the unified default SIM display label. */
    fun simLabel(sim: Int = 1): String = "الشريحة الافتراضية"
}
