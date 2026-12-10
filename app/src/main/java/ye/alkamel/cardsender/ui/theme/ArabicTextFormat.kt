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

    /** Formats SIM labels consistently across the app. */
    fun simLabel(sim: Int): String = ltr(if (sim == 2) "SIM 2" else "SIM 1")

    /** Formats a single SIM stock readout (e.g. "SIM 1: 458") as one isolated LTR span so RTL never flips the colon or digits. */
    fun simStockPair(sim: Int, count: Int): String {
        val label = if (sim == 2) "SIM 2" else "SIM 1"
        val formatted = NumberFormat.getIntegerInstance(Locale.US).format(count)
        return ltr("$label: $formatted")
    }

    /** Formats dual-SIM stock summary cleanly in LTR order inside Arabic layouts. */
    fun simStockSummary(sim1Count: Int, sim2Count: Int): String {
        val s1 = NumberFormat.getIntegerInstance(Locale.US).format(sim1Count)
        val s2 = NumberFormat.getIntegerInstance(Locale.US).format(sim2Count)
        return ltr("SIM 1: $s1  •  SIM 2: $s2")
    }
}
