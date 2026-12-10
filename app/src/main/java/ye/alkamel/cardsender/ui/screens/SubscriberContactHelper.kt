package ye.alkamel.cardsender.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.ContactsContract
import ye.alkamel.cardsender.WalletMessageParser
import ye.alkamel.cardsender.ui.components.QuickCardDispatcher

/**
 * Helper utilities for picking a subscriber's phone number (and optional display name)
 * from device Contacts or pasting a cleaned mobile number from the system clipboard.
 */
object SubscriberContactHelper {

    data class PickedContactInfo(
        val phone: String?,
        val displayName: String?
    )

    sealed class ClipboardPasteResult {
        data object Empty : ClipboardPasteResult()
        data object NoValidPhone : ClipboardPasteResult()
        data class Success(val phone: String) : ClipboardPasteResult()
    }

    private val yemeniMobileRegex = Regex("""7[01378]\d{7}""")
    private val anyNineDigitSevenRegex = Regex("""7\d{8}""")
    private val generalPhoneRegex = Regex("""(?<!\d)\d{7,15}(?!\d)""")

    /** Ordered picker intents preferring direct Phone picker with temporary URI read grants. */
    fun buildContactPickerIntents(): List<Intent> = listOf(
        Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        },
        Intent(Intent.ACTION_PICK).apply {
            type = ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        },
        Intent(Intent.ACTION_PICK, ContactsContract.Contacts.CONTENT_URI).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    )

    /**
     * Extracts both the cleaned mobile number and display name from a Contacts picker result.
     * Reuses [QuickCardDispatcher.extractPhoneFromPickerResult] for MIUI/HyperOS/Samsung resilience.
     * May throw [SecurityException] when an OEM URI requires READ_CONTACTS so the caller can request it.
     */
    fun extractContactFromPickerResult(context: Context, data: Intent?): PickedContactInfo {
        if (data == null) return PickedContactInfo(phone = null, displayName = null)
        val phone = QuickCardDispatcher.extractPhoneFromPickerResult(context, data)
            ?.take(14)
            ?.takeIf { WalletMessageParser.normalizePhone(it).length >= 7 }
        val displayName = extractDisplayNameFromPickerResult(context, data)
            ?.let { WalletMessageParser.cleanDisplayName(it) }
            ?.takeIf { it.isNotBlank() && !it.all { ch -> ch.isDigit() || ch == '+' || ch == '-' || ch == ' ' } }
        return PickedContactInfo(phone = phone, displayName = displayName)
    }

    /**
     * Reads the current system clipboard text and extracts a clean mobile number if present.
     */
    fun readPhoneFromClipboard(context: Context): ClipboardPasteResult {
        val rawText = runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clip = clipboard?.primaryClip
            if (clip == null || clip.itemCount <= 0) null
            else clip.getItemAt(0)?.coerceToText(context)?.toString()
        }.getOrNull()

        if (rawText.isNullOrBlank()) {
            return ClipboardPasteResult.Empty
        }
        val phone = extractPhoneFromClipboardText(rawText)
        return if (phone != null) {
            ClipboardPasteResult.Success(phone)
        } else {
            ClipboardPasteResult.NoValidPhone
        }
    }

    /**
     * Extracts a clean ASCII mobile number from arbitrary clipboard text (including +967/00967 prefixes,
     * Arabic-Indic digits, spaces/dashes, or a short message containing a phone number).
     */
    fun extractPhoneFromClipboardText(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        val normalizedDigitsText = WalletMessageParser.normalizeDigits(rawText)

        // 1) If clipboard text is primarily a formatted phone number (e.g. "+967 772-072-056")
        val compactCheck = normalizedDigitsText.trim()
        val hasLetters = compactCheck.any { it.isLetter() }
        if (!hasLetters) {
            val direct = QuickCardDispatcher.normalizePhone(compactCheck).take(14)
            if (direct.length >= 7) return direct
        }

        // 2) Otherwise scan text for an embedded Yemeni mobile number first, then a general 7-15 digit sequence
        val compactNoSep = normalizedDigitsText.replace(Regex("""[\s\-().]+"""), "")
        yemeniMobileRegex.find(compactNoSep)?.value?.let { return it }
        anyNineDigitSevenRegex.find(compactNoSep)?.value?.let { return it }

        // Check normalized chunks split by whitespace/punctuation
        val tokenCandidates = normalizedDigitsText
            .split(Regex("""[\s,;:\n\r]+"""))
            .map { QuickCardDispatcher.normalizePhone(it) }
            .filter { it.length >= 7 }
        tokenCandidates.firstOrNull { it.length == 9 && yemeniMobileRegex.matches(it) }?.let { return it }
        tokenCandidates.firstOrNull { it.length == 9 && anyNineDigitSevenRegex.matches(it) }?.let { return it }
        tokenCandidates.firstOrNull()?.take(14)?.let { return it }

        generalPhoneRegex.find(normalizedDigitsText)?.value?.let {
            val norm = QuickCardDispatcher.normalizePhone(it).take(14)
            if (norm.length >= 7) return norm
        }
        return null
    }

    private fun extractDisplayNameFromPickerResult(context: Context, data: Intent): String? {
        // 1) Check direct Intent extras if provided by OEM picker
        listOfNotNull(
            data.getStringExtra(ContactsContract.Intents.Insert.NAME),
            data.getStringExtra("display_name"),
            data.getStringExtra("name")
        ).firstOrNull { it.isNotBlank() }?.let { return it.trim() }

        val uris = buildList {
            data.data?.let(::add)
            val clip = data.clipData
            if (clip != null) {
                for (i in 0 until clip.itemCount) {
                    clip.getItemAt(i)?.uri?.let(::add)
                }
            }
        }.distinct()

        val resolver = context.contentResolver
        for (uri in uris) {
            if (uri.scheme.equals("tel", ignoreCase = true)) continue
            queryDisplayName(resolver, uri)?.let { return it }
            val lookupUri = runCatching { ContactsContract.Contacts.lookupContact(resolver, uri) }.getOrNull()
            if (lookupUri != null && lookupUri != uri) {
                queryDisplayName(resolver, lookupUri)?.let { return it }
            }
        }
        return null
    }

    private fun queryDisplayName(resolver: android.content.ContentResolver, uri: Uri): String? {
        val projections = listOf(
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME),
            arrayOf(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
            null
        )
        for (projection in projections) {
            val found = runCatching {
                resolver.query(uri, projection, null, null, null)?.use { cursor ->
                    if (!cursor.moveToFirst()) return@use null
                    val colIdx = listOf(
                        cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME),
                        cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
                        cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME),
                        cursor.getColumnIndex("display_name")
                    ).firstOrNull { it >= 0 } ?: return@use null
                    safeCursorString(cursor, colIdx)
                }
            }.getOrNull()
            if (!found.isNullOrBlank()) return found.trim()
        }
        return null
    }

    private fun safeCursorString(cursor: Cursor, col: Int): String? {
        if (col < 0) return null
        return runCatching {
            when (cursor.getType(col)) {
                Cursor.FIELD_TYPE_NULL, Cursor.FIELD_TYPE_BLOB -> null
                else -> cursor.getString(col)
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }
}
