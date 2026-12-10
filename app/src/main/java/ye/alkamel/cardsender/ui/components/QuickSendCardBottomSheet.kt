package ye.alkamel.cardsender.ui.components

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import ye.alkamel.cardsender.CardQueueProcessor
import ye.alkamel.cardsender.CardStore
import ye.alkamel.cardsender.LoanManager
import ye.alkamel.cardsender.LoanSmsSentReceiver
import ye.alkamel.cardsender.PendingQueue
import ye.alkamel.cardsender.SimRouting
import ye.alkamel.cardsender.SmsDedup
import ye.alkamel.cardsender.StorageConstants
import ye.alkamel.cardsender.ui.theme.AlKamelIcons
import ye.alkamel.cardsender.ui.theme.AlKamelTheme
import ye.alkamel.cardsender.ui.theme.AlkamelColors
import ye.alkamel.cardsender.ui.theme.ArabicTextFormat

/**
 * Safe manual dispatch helper for «إرسال / بيع كرت سريع».
 *
 * Strictly preserves all business invariants:
 * - Normal card sales go through [PendingQueue] -> [CardQueueProcessor] -> [SmsSentReceiver];
 *   cards are NEVER deleted from [CardStore] until Android confirms RESULT_OK.
 * - Duplicate clicks within the dedup window are rejected via [SmsDedup] and [PendingQueue] fingerprint check.
 * - Loan issuance validates eligibility & prevents concurrent/duplicate loans via [LoanManager],
 *   and returns the card to inventory immediately on SMS submission failure or non-OK callback.
 */
object QuickCardDispatcher {
    data class DispatchOutcome(
        val success: Boolean,
        val message: String,
        val duplicateBlocked: Boolean = false
    )

    private val yemeniMobileRegex = Regex("""7[01378]\d{7}""")
    private val anyYemeniNineDigitRegex = Regex("""7\d{8}""")

    fun normalizePhone(raw: String): String {
        val asciiDigits = buildString(raw.length) {
            for (ch in raw) {
                when (ch) {
                    in '0'..'9' -> append(ch)
                    in '\u0660'..'\u0669' -> append(('0'.code + (ch.code - '\u0660'.code)).toChar())
                    in '\u06F0'..'\u06F9' -> append(('0'.code + (ch.code - '\u06F0'.code)).toChar())
                }
            }
        }
        if (asciiDigits.isEmpty()) return ""
        val stripped = when {
            asciiDigits.startsWith("00967") && asciiDigits.length >= 14 -> {
                val tail = asciiDigits.removePrefix("00967").trimStart('0')
                if (tail.length >= 9 && tail.startsWith("7")) tail.take(9) else asciiDigits.removePrefix("00967").takeLast(9)
            }
            asciiDigits.startsWith("0967") && asciiDigits.length >= 13 -> {
                val tail = asciiDigits.removePrefix("0967").trimStart('0')
                if (tail.length >= 9 && tail.startsWith("7")) tail.take(9) else asciiDigits.removePrefix("0967").takeLast(9)
            }
            asciiDigits.startsWith("967") && asciiDigits.length >= 12 -> {
                val tail = asciiDigits.removePrefix("967").trimStart('0')
                if (tail.length >= 9 && tail.startsWith("7")) tail.take(9) else asciiDigits.removePrefix("967").takeLast(9)
            }
            asciiDigits.startsWith("0") -> {
                val withoutLeadingZeros = asciiDigits.trimStart('0')
                if (withoutLeadingZeros.length == 9 && withoutLeadingZeros.startsWith("7")) {
                    withoutLeadingZeros
                } else {
                    asciiDigits
                }
            }
            else -> asciiDigits
        }
        // If extra wrapper digits exist (e.g. carrier prefix/suffix around a Yemeni mobile), extract cleanly.
        if (stripped.length > 9) {
            yemeniMobileRegex.find(stripped)?.value?.let { return it }
            anyYemeniNineDigitRegex.find(stripped)?.value?.let { return it }
        }
        return stripped
    }

    private fun isValidYemeniMobile(normalized: String): Boolean =
        normalized.length == 9 && yemeniMobileRegex.matches(normalized)

    private fun pickBestPhoneCandidate(candidates: Collection<String>): String? {
        val normalized = candidates
            .asSequence()
            .map { normalizePhone(it) }
            .filter { it.length >= 7 }
            .distinct()
            .toList()
        if (normalized.isEmpty()) return null
        return normalized.firstOrNull { isValidYemeniMobile(it) }
            ?: normalized.firstOrNull { it.length == 9 && anyYemeniNineDigitRegex.matches(it) }
            ?: normalized.firstOrNull { it.length >= 7 }
    }

    /**
     * Extracts and cleans a mobile number from a contact picker Intent result.
     * Supports Phone data URIs, Contacts/Lookup/RawContacts URIs (MIUI/HyperOS/Samsung/Pixel),
     * clipData URIs/text, tel: URIs, and OEM Intent extras, scanning all numbers on the contact
     * and preferring valid 9-digit Yemeni mobiles (77/78/71/73/70).
     */
    @Suppress("DEPRECATION")
    fun extractPhoneFromPickerResult(context: Context, data: Intent?): String? {
        if (data == null) return null
        val uriCandidates = mutableListOf<Uri>()
        data.data?.let(uriCandidates::add)

        val clip = data.clipData
        val textCandidates = mutableListOf<String>()
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                val item = clip.getItemAt(i)
                item.uri?.let(uriCandidates::add)
                item.text?.toString()?.takeIf { it.isNotBlank() }?.let(textCandidates::add)
            }
        }

        // Known string extras first
        listOfNotNull(
            data.getStringExtra(ContactsContract.Intents.Insert.PHONE),
            data.getStringExtra(Intent.EXTRA_PHONE_NUMBER),
            data.getStringExtra("phone"),
            data.getStringExtra("number"),
            data.getStringExtra("phone_number"),
            data.getStringExtra("selected_number")
        ).forEach(textCandidates::add)

        // Scan any additional OEM extras (Uri or String / List)
        data.extras?.let { bundle ->
            for (key in bundle.keySet()) {
                val value = runCatching { bundle.get(key) }.getOrNull() ?: continue
                when (value) {
                    is Uri -> uriCandidates.add(value)
                    is CharSequence -> {
                        val str = value.toString().trim()
                        if (str.startsWith("content://") || str.startsWith("tel:")) {
                            runCatching { Uri.parse(str) }.getOrNull()?.let(uriCandidates::add)
                        } else if (str.isNotBlank()) {
                            textCandidates.add(str)
                        }
                    }
                    is ArrayList<*> -> {
                        value.forEach { elem ->
                            when (elem) {
                                is Uri -> uriCandidates.add(elem)
                                is CharSequence -> elem.toString().takeIf { it.isNotBlank() }?.let(textCandidates::add)
                            }
                        }
                    }
                    is Array<*> -> {
                        value.forEach { elem ->
                            when (elem) {
                                is Uri -> uriCandidates.add(elem)
                                is CharSequence -> elem.toString().takeIf { it.isNotBlank() }?.let(textCandidates::add)
                            }
                        }
                    }
                }
            }
        }

        var securityError: SecurityException? = null
        for (uri in uriCandidates.distinct()) {
            try {
                extractPhoneFromContactUri(context, uri)?.let { return it }
            } catch (se: SecurityException) {
                securityError = se
            } catch (_: Exception) {
                // Continue trying remaining URIs or extras
            }
        }

        pickBestPhoneCandidate(textCandidates)?.let { return it }
        securityError?.let { throw it }
        return null
    }

    /**
     * Extracts and cleans a mobile number from either a Phone data URI (ACTION_PICK Phone.CONTENT_URI),
     * a Contacts / Lookup / RawContacts URI (ContactsContract.Contacts / PickContact / MIUI / HyperOS / Samsung),
     * or a tel: URI. Preserves LTR ASCII digits and strips country prefixes/symbols/spaces.
     */
    fun extractPhoneFromContactUri(context: Context, uri: Uri): String? {
        // 0) Direct tel: URI returned by some OEM dialers/pickers
        if (uri.scheme.equals("tel", ignoreCase = true)) {
            return pickBestPhoneCandidate(listOf(uri.schemeSpecificPart.orEmpty()))
        }

        val resolver = context.contentResolver
        val candidates = mutableListOf<String>()
        val fallbackYemeniCandidates = mutableListOf<String>()
        var contactIdFromData: String? = null
        var contactIdFromContactsUri: String? = null
        var rawContactId: String? = null
        var lookupKey: String? = null

        val mimeType = runCatching { resolver.getType(uri) }.getOrNull().orEmpty()
        val uriPath = uri.path.orEmpty().lowercase()
        val segments = uri.pathSegments.orEmpty()
        val isPhoneDataUri = mimeType == ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE ||
            uriPath.contains("/data") ||
            uriPath.contains("/phone")
        val isRawContactUri = uriPath.contains("/raw_contacts")
        val isContactsUri = mimeType == ContactsContract.Contacts.CONTENT_ITEM_TYPE ||
            uriPath.contains("/contacts")

        // Pre-extract lookupKey from .../contacts/lookup/{lookupKey}[/{id}] path if present
        val lookupSegIdx = segments.indexOfFirst { it.equals("lookup", ignoreCase = true) }
        if (lookupSegIdx >= 0 && lookupSegIdx + 1 < segments.size) {
            segments[lookupSegIdx + 1].takeIf { it.isNotBlank() }?.let { lookupKey = it }
        }
        if (isRawContactUri) {
            uri.lastPathSegment?.takeIf { it.all(Char::isDigit) }?.let { rawContactId = it }
        }

        fun safeGetString(cursor: Cursor, col: Int): String? {
            if (col < 0) return null
            return runCatching {
                when (cursor.getType(col)) {
                    Cursor.FIELD_TYPE_NULL, Cursor.FIELD_TYPE_BLOB -> null
                    else -> cursor.getString(col)
                }
            }.getOrNull()?.takeIf { it.isNotBlank() }
        }

        fun collectFromCursor(cursor: Cursor, allowIdAsContactId: Boolean) {
            val numberCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            val normCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER)
            val genericNumberCol = cursor.getColumnIndex("number")
            val genericPhoneCol = cursor.getColumnIndex("phone")
            val contactIdCol = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
            val rawContactIdCol = cursor.getColumnIndex(ContactsContract.Data.RAW_CONTACT_ID)
            val idCol = cursor.getColumnIndex(ContactsContract.Contacts._ID)
            val lookupKeyCol = cursor.getColumnIndex(ContactsContract.Contacts.LOOKUP_KEY)
            val mimeCol = cursor.getColumnIndex(ContactsContract.Data.MIMETYPE)
            val columnNames = runCatching { cursor.columnNames }.getOrNull().orEmpty()

            while (cursor.moveToNext()) {
                val mime = safeGetString(cursor, mimeCol)
                val isPhoneRowOrUnknown = mime.isNullOrBlank() ||
                    mime == ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE
                if (isPhoneRowOrUnknown) {
                    safeGetString(cursor, numberCol)?.let(candidates::add)
                    safeGetString(cursor, normCol)?.let(candidates::add)
                    safeGetString(cursor, genericNumberCol)?.let(candidates::add)
                    safeGetString(cursor, genericPhoneCol)?.let(candidates::add)
                }
                // Scan any additional OEM-named phone/number columns or strict Yemeni mobile string values
                for (i in columnNames.indices) {
                    val colName = columnNames[i].lowercase()
                    if (colName == "_id" || colName == "contact_id" || colName == "raw_contact_id" ||
                        colName == "lookup" || colName == "mimetype" || colName == "photo_id" ||
                        colName == "version" || colName == "times_contacted"
                    ) {
                        continue
                    }
                    val value = safeGetString(cursor, i) ?: continue
                    val looksLikePhoneCol = colName == "data1" || colName == "data4" ||
                        colName.contains("phone") || colName.contains("number") || colName.contains("tel")
                    if (isPhoneRowOrUnknown && looksLikePhoneCol) {
                        candidates.add(value)
                    } else if (isValidYemeniMobile(normalizePhone(value))) {
                        fallbackYemeniCandidates.add(value)
                    }
                }
                if (contactIdFromData.isNullOrBlank()) {
                    safeGetString(cursor, contactIdCol)?.let { contactIdFromData = it }
                }
                if (rawContactId.isNullOrBlank()) {
                    safeGetString(cursor, rawContactIdCol)?.let { rawContactId = it }
                }
                if (allowIdAsContactId && contactIdFromContactsUri.isNullOrBlank()) {
                    safeGetString(cursor, idCol)?.let { contactIdFromContactsUri = it }
                }
                if (lookupKey.isNullOrBlank()) {
                    safeGetString(cursor, lookupKeyCol)?.let { lookupKey = it }
                }
            }
        }

        var securityError: SecurityException? = null

        // 1) If URI points directly to the Phone / Data table, read Phone.NUMBER directly first
        if (isPhoneDataUri) {
            val phoneProjections = listOf(
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER,
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID
                ),
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                null
            )
            for (proj in phoneProjections) {
                try {
                    resolver.query(uri, proj, null, null, null)?.use { cursor ->
                        collectFromCursor(cursor, allowIdAsContactId = false)
                    }
                    if (candidates.any { isValidYemeniMobile(normalizePhone(it)) }) break
                } catch (se: SecurityException) {
                    securityError = se
                } catch (_: Exception) {
                    // Try next fallback projection
                }
            }
            pickBestPhoneCandidate(candidates)?.takeIf { isValidYemeniMobile(it) }?.let { return it }
        } else {
            // 1b) General Contacts / Lookup / RawContacts URI: query metadata without requesting data1 first
            val contactsProjections = listOf(
                null,
                arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY),
                arrayOf(ContactsContract.Contacts._ID),
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER)
            )
            for (proj in contactsProjections) {
                try {
                    resolver.query(uri, proj, null, null, null)?.use { cursor ->
                        collectFromCursor(cursor, allowIdAsContactId = !isRawContactUri)
                    }
                    if (candidates.any { isValidYemeniMobile(normalizePhone(it)) } ||
                        !contactIdFromContactsUri.isNullOrBlank() ||
                        !contactIdFromData.isNullOrBlank()
                    ) {
                        break
                    }
                } catch (se: SecurityException) {
                    securityError = se
                } catch (_: Exception) {
                    // Ignore invalid column errors on Contacts/Lookup URIs
                }
            }
            pickBestPhoneCandidate(candidates)?.takeIf { isValidYemeniMobile(it) }?.let { return it }
        }

        // 2) Resolve Contacts URI via Contacts.lookupContact when applicable
        val resolvedContactUri = try {
            ContactsContract.Contacts.lookupContact(resolver, uri)
        } catch (se: SecurityException) {
            securityError = se
            null
        } catch (_: Exception) {
            null
        } ?: uri.takeIf { isContactsUri || (!isPhoneDataUri && !isRawContactUri) }

        // 3) Extract CONTACT_ID and query ContactsContract.CommonDataKinds.Phone.CONTENT_URI for ALL numbers
        val resolvedContactId = contactIdFromData
            ?: contactIdFromContactsUri
            ?: resolvedContactUri?.let { cUri ->
                try {
                    resolver.query(cUri, arrayOf(ContactsContract.Contacts._ID), null, null, null)?.use { c ->
                        if (c.moveToFirst()) safeGetString(c, 0) else null
                    }
                } catch (se: SecurityException) {
                    securityError = se
                    null
                } catch (_: Exception) {
                    null
                } ?: cUri.lastPathSegment?.takeIf { it.all(Char::isDigit) }
            }
            ?: uri.lastPathSegment?.takeIf { !isPhoneDataUri && !isRawContactUri && it.all(Char::isDigit) }

        if (!resolvedContactId.isNullOrBlank()) {
            try {
                resolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER
                    ),
                    "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                    arrayOf(resolvedContactId),
                    "${ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY} DESC, ${ContactsContract.CommonDataKinds.Phone.IS_PRIMARY} DESC"
                )?.use { cursor ->
                    collectFromCursor(cursor, allowIdAsContactId = false)
                }
            } catch (se: SecurityException) {
                securityError = se
            } catch (_: Exception) {
                // Retry without sort order in case a custom provider rejects sort columns
                try {
                    resolver.query(
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                        "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
                        arrayOf(resolvedContactId),
                        null
                    )?.use { cursor ->
                        collectFromCursor(cursor, allowIdAsContactId = false)
                    }
                } catch (se: SecurityException) {
                    securityError = se
                } catch (_: Exception) {
                    // Continue to Data.CONTENT_URI fallback
                }
            }
            pickBestPhoneCandidate(candidates)?.takeIf { isValidYemeniMobile(it) }?.let { return it }

            // 3a) Query ContactsContract.Data.CONTENT_URI directly for Phone rows of this CONTACT_ID
            try {
                resolver.query(
                    ContactsContract.Data.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER,
                        ContactsContract.Data.MIMETYPE
                    ),
                    "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                    arrayOf(resolvedContactId, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE),
                    null
                )?.use { cursor ->
                    collectFromCursor(cursor, allowIdAsContactId = false)
                }
            } catch (se: SecurityException) {
                securityError = se
            } catch (_: Exception) {
                // Continue to LOOKUP_KEY / RawContact fallbacks
            }
            pickBestPhoneCandidate(candidates)?.takeIf { isValidYemeniMobile(it) }?.let { return it }
        }

        // 3b) Fallback by RAW_CONTACT_ID (for raw_contacts URIs)
        if (!rawContactId.isNullOrBlank()) {
            try {
                resolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER
                    ),
                    "${ContactsContract.Data.RAW_CONTACT_ID} = ?",
                    arrayOf(rawContactId),
                    null
                )?.use { cursor ->
                    collectFromCursor(cursor, allowIdAsContactId = false)
                }
            } catch (se: SecurityException) {
                securityError = se
            } catch (_: Exception) {
                // Continue to LOOKUP_KEY fallback
            }
            pickBestPhoneCandidate(candidates)?.takeIf { isValidYemeniMobile(it) }?.let { return it }
        }

        // 3c) Fallback by LOOKUP_KEY if CONTACT_ID query returned no valid mobile
        if (!lookupKey.isNullOrBlank()) {
            try {
                resolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER
                    ),
                    "${ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY} = ?",
                    arrayOf(lookupKey),
                    null
                )?.use { cursor ->
                    collectFromCursor(cursor, allowIdAsContactId = false)
                }
            } catch (se: SecurityException) {
                securityError = se
            } catch (_: Exception) {
                // Continue to sub-directory fallbacks
            }
            pickBestPhoneCandidate(candidates)?.takeIf { isValidYemeniMobile(it) }?.let { return it }
        }

        // 4) Sub-directory fallbacks (.../data and .../entities) which inherit temporary picker URI grants
        val subTargets = listOfNotNull(uri.takeIf { !isPhoneDataUri }, resolvedContactUri).distinct()
        for (baseUri in subTargets) {
            for (subDir in listOf(
                ContactsContract.Contacts.Data.CONTENT_DIRECTORY,
                ContactsContract.Contacts.Entity.CONTENT_DIRECTORY
            )) {
                try {
                    val dataSubUri = Uri.withAppendedPath(baseUri, subDir)
                    resolver.query(
                        dataSubUri,
                        arrayOf(
                            ContactsContract.CommonDataKinds.Phone.NUMBER,
                            ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER,
                            ContactsContract.Data.MIMETYPE
                        ),
                        "${ContactsContract.Data.MIMETYPE} = ?",
                        arrayOf(ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE),
                        null
                    )?.use { cursor ->
                        collectFromCursor(cursor, allowIdAsContactId = false)
                    }
                } catch (se: SecurityException) {
                    securityError = se
                } catch (_: Exception) {
                    // Try next sub-directory
                }
                pickBestPhoneCandidate(candidates)?.takeIf { isValidYemeniMobile(it) }?.let { return it }
            }
        }

        pickBestPhoneCandidate(candidates)?.let { return it }
        pickBestPhoneCandidate(fallbackYemeniCandidates)?.let { return it }
        securityError?.let { throw it }
        return null
    }

    fun resolveSubscriptionId(context: Context, sim: Int): Int {
        return SimRouting.resolveSubscriptionForSim(context, sim).subscriptionId
    }

    fun enqueueSafeCardSale(
        context: Context,
        rawPhone: String,
        amount: Int,
        sim: Int,
        nowMillis: Long = System.currentTimeMillis(),
        autoProcess: Boolean = true
    ): DispatchOutcome {
        val phone = normalizePhone(rawPhone)
        if (phone.length < 7) {
            return DispatchOutcome(false, "أدخل رقم جوال صحيحاً (7 أرقام على الأقل)")
        }
        val safeSim = SimRouting.normalizeSim(sim)
        val activeLoan = LoanManager.active(context, phone)
        val priorCredit = ye.alkamel.cardsender.SubscriberCreditManager.balance(context, phone)
        val loanRemaining = activeLoan?.effectiveRemaining?.takeIf { it > 0 } ?: 0
        val transferAfterLoan = if (activeLoan != null) (amount - loanRemaining).coerceAtLeast(0) else amount
        val availablePool = priorCredit + transferAfterLoan
        val inCreditFlow = (activeLoan != null && loanRemaining < amount) || priorCredit > 0
        val bestCardFromPool = if (inCreditFlow && availablePool > 0) {
            ye.alkamel.cardsender.SubscriberCreditManager.findBestDeliverableCategory(context, availablePool, safeSim)
        } else {
            null
        }
        val neededCardAmount = when {
            activeLoan == null && priorCredit == 0 -> amount
            inCreditFlow -> bestCardFromPool ?: 0
            else -> 0
        }
        if (activeLoan == null && priorCredit == 0 && neededCardAmount > 0) {
            val available = CardStore.count(context, neededCardAmount, safeSim)
            if (available <= 0) {
                return DispatchOutcome(
                    false,
                    "لا توجد كروت متاحة لفئة ${ArabicTextFormat.riyal(neededCardAmount)} على ${ArabicTextFormat.simLabel(safeSim)}"
                )
            }
        }
        val simResolution = SimRouting.resolveSubscriptionForSim(context, safeSim)
        if (!simResolution.isValid) {
            return DispatchOutcome(
                false,
                simResolution.errorMessage ?: "تعذر تحديد ${ArabicTextFormat.simLabel(safeSim)} بدقة"
            )
        }
        val bucket = nowMillis / 10_000L
        val fingerprint = "manual_${safeSim}_${amount}_${phone}_$bucket"
        if (SmsDedup.wasProcessed(context, fingerprint)) {
            return DispatchOutcome(
                success = false,
                message = "تمت معالجة هذا الإرسال مسبقاً؛ مُنع التكرار تلقائياً",
                duplicateBlocked = true
            )
        }
        val queued = PendingQueue.enqueue(
            context = context,
            fingerprint = fingerprint,
            amount = amount,
            phone = phone,
            sim = safeSim,
            subscriptionId = simResolution.subscriptionId
        )
        if (!queued) {
            return DispatchOutcome(
                success = false,
                message = "هذه العملية موجودة بالفعل في طابور الإرسال؛ مُنع التكرار",
                duplicateBlocked = true
            )
        }
        if (autoProcess) {
            CardQueueProcessor.process(context)
        }
        val feedback = when {
            activeLoan != null && loanRemaining > 0 -> {
                val deducted = minOf(amount, loanRemaining)
                val remainingAfter = (loanRemaining - deducted).coerceAtLeast(0)
                when {
                    remainingAfter > 0 ->
                        "تمت جدولة خصم ${ArabicTextFormat.riyal(deducted)} من سلفة $phone وإرسال إشعار المتبقي (${ArabicTextFormat.riyal(remainingAfter)}) عبر ${ArabicTextFormat.simLabel(safeSim)}"
                    bestCardFromPool != null -> {
                        val leftover = (availablePool - bestCardFromPool).coerceAtLeast(0)
                        if (leftover > 0) {
                            "تمت جدولة سداد السلفة (${ArabicTextFormat.riyal(deducted)}) وإرسال كرت ${ArabicTextFormat.riyal(bestCardFromPool)} وحفظ فائض ${ArabicTextFormat.riyal(leftover)} كرصيد دائن"
                        } else {
                            "تمت جدولة سداد كامل السلفة (${ArabicTextFormat.riyal(deducted)}) وإرسال كرت الفائض ${ArabicTextFormat.riyal(bestCardFromPool)} عبر ${ArabicTextFormat.simLabel(safeSim)}"
                        }
                    }
                    transferAfterLoan > 0 ->
                        "تم سداد السلفة (${ArabicTextFormat.riyal(deducted)}) وحفظ الفائض (${ArabicTextFormat.riyal(transferAfterLoan)}) كرصيد دائن للمشترك بدون تعليق أو رسالة SMS"
                    else ->
                        "تمت جدولة سداد كامل السلفة (${ArabicTextFormat.riyal(deducted)}) وإرسال إشعار السداد عبر ${ArabicTextFormat.simLabel(safeSim)}"
                }
            }
            priorCredit > 0 -> {
                if (bestCardFromPool != null) {
                    val leftover = (availablePool - bestCardFromPool).coerceAtLeast(0)
                    if (leftover > 0) {
                        "تم تجميع الرصيد الدائن (${ArabicTextFormat.riyal(priorCredit)}) مع المبلغ الجديد وإرسال كرت ${ArabicTextFormat.riyal(bestCardFromPool)} وحفظ فائض ${ArabicTextFormat.riyal(leftover)}"
                    } else {
                        "تم تجميع الرصيد الدائن (${ArabicTextFormat.riyal(priorCredit)}) مع المبلغ الجديد وإرسال كرت ${ArabicTextFormat.riyal(bestCardFromPool)} عبر ${ArabicTextFormat.simLabel(safeSim)}"
                    }
                } else {
                    "تمت إضافة ${ArabicTextFormat.riyal(amount)} إلى الرصيد الدائن (الإجمالي: ${ArabicTextFormat.riyal(availablePool)}) بانتظار اكتمال فئة كرت"
                }
            }
            else ->
                "تمت جدولة إرسال كرت ${ArabicTextFormat.riyal(amount)} عبر ${ArabicTextFormat.simLabel(safeSim)} للرقم $phone بأمان"
        }
        return DispatchOutcome(success = true, message = feedback)
    }

    /**
     * Dispenses an in-stock card of [cardAmount] directly from [rawPhone]'s saved credit balance
     * (e.g., 200-riyal card from 230-riyal credit -> remaining saved credit accurately becomes 30 riyal).
     */
    fun enqueueCardFromSavedCredit(
        context: Context,
        rawPhone: String,
        cardAmount: Int,
        sim: Int,
        nowMillis: Long = System.currentTimeMillis(),
        autoProcess: Boolean = true
    ): DispatchOutcome {
        val phone = normalizePhone(rawPhone)
        if (phone.length < 7) {
            return DispatchOutcome(false, "أدخل رقم جوال صحيحاً (7 أرقام على الأقل)")
        }
        if (cardAmount <= 0) {
            return DispatchOutcome(false, "اختر فئة كرت صحيحة للصرف من الرصيد الدائن")
        }
        val safeSim = SimRouting.normalizeSim(sim)
        val priorCredit = ye.alkamel.cardsender.SubscriberCreditManager.balance(context, phone)
        if (priorCredit < cardAmount) {
            return DispatchOutcome(
                false,
                "الرصيد الدائن المتاح (${ArabicTextFormat.riyal(priorCredit)}) أقل من فئة الكرت المطلوبة (${ArabicTextFormat.riyal(cardAmount)})"
            )
        }
        if (CardStore.count(context, cardAmount, safeSim) <= 0) {
            return DispatchOutcome(
                false,
                "لا توجد كروت متاحة لفئة ${ArabicTextFormat.riyal(cardAmount)} على ${ArabicTextFormat.simLabel(safeSim)}"
            )
        }
        val simResolution = SimRouting.resolveSubscriptionForSim(context, safeSim)
        if (!simResolution.isValid) {
            return DispatchOutcome(
                false,
                simResolution.errorMessage ?: "تعذر تحديد ${ArabicTextFormat.simLabel(safeSim)} بدقة"
            )
        }
        val bucket = nowMillis / 10_000L
        val fingerprint = "credit_spend_${safeSim}_${cardAmount}_${phone}_$bucket"
        if (SmsDedup.wasProcessed(context, fingerprint) ||
            PendingQueue.pending(context).any { it.fingerprint == fingerprint }
        ) {
            return DispatchOutcome(
                success = false,
                message = "تم تنفيذ هذا الصرف مسبقاً أو ما زال في طابور الإرسال؛ مُنع التكرار تلقائياً",
                duplicateBlocked = true
            )
        }
        val remainingAfter = (priorCredit - cardAmount).coerceAtLeast(0)
        val settleNote = if (remainingAfter > 0) {
            "صرف كرت $cardAmount ريال من الرصيد الدائن ($priorCredit ريال) • الرصيد الدائن المتبقي: $remainingAfter ريال"
        } else {
            "صرف كرت $cardAmount ريال من الرصيد الدائن ($priorCredit ريال) • الرصيد الدائن: 0 ريال"
        }
        val settled = ye.alkamel.cardsender.SubscriberCreditManager.settleCombinedForReference(
            context = context,
            phone = phone,
            refId = fingerprint,
            transferAfterLoan = 0,
            deliveredCardAmount = cardAmount,
            sim = safeSim,
            note = settleNote
        )
        if (!settled.applied) {
            return DispatchOutcome(false, "تعذر خصم قيمة الكرت من الرصيد الدائن")
        }
        val queued = PendingQueue.enqueueFromSavedCredit(
            context = context,
            fingerprint = fingerprint,
            cardAmount = cardAmount,
            phone = phone,
            sim = safeSim,
            subscriptionId = simResolution.subscriptionId,
            creditUsed = priorCredit,
            creditSavedAfter = settled.newBalance
        )
        if (!queued) {
            return DispatchOutcome(
                success = false,
                message = "هذه العملية موجودة بالفعل في طابور الإرسال؛ مُنع التكرار",
                duplicateBlocked = true
            )
        }
        if (autoProcess) {
            CardQueueProcessor.process(context)
        }
        val message = if (settled.newBalance > 0) {
            "تمت جدولة صرف كرت ${ArabicTextFormat.riyal(cardAmount)} من الرصيد الدائن • الرصيد الدائن المتبقي: ${ArabicTextFormat.riyal(settled.newBalance)}"
        } else {
            "تمت جدولة صرف كرت ${ArabicTextFormat.riyal(cardAmount)} من الرصيد الدائن وتصفير الرصيد بنجاح"
        }
        return DispatchOutcome(success = true, message = message)
    }

    fun dispatchSafeLoan(
        context: Context,
        rawPhone: String,
        sim: Int,
        amount: Int = LoanManager.LOAN_AMOUNT
    ): DispatchOutcome {
        if (amount <= 0) {
            return DispatchOutcome(false, "اختر فئة كرت صحيحة للسلفة")
        }
        val phone = normalizePhone(rawPhone)
        if (phone.length < 7) {
            return DispatchOutcome(false, "أدخل رقم جوال صحيحاً (7 أرقام على الأقل)")
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            return DispatchOutcome(false, "يلزم منح صلاحية إرسال الرسائل SMS قبل صرف السلفة")
        }
        if (!ye.alkamel.cardsender.SalafniMessageTemplates.isEnabled(context, ye.alkamel.cardsender.SalafniMessageTemplateKey.CARD_DISPATCH)) {
            return DispatchOutcome(
                false,
                "صيغة «إرسال كرت السلفة» معطّلة حالياً — فعّلها من تبويب «جميع صيغ الرسائل الخاصة بسلفني» لإرسال السلفة"
            )
        }
        val safeSim = SimRouting.normalizeSim(sim)
        val available = CardStore.count(context, amount, safeSim)
        if (available <= 0) {
            return DispatchOutcome(
                false,
                "لا يتوفر كرت فئة ${ArabicTextFormat.riyal(amount)} في ${ArabicTextFormat.simLabel(safeSim)}"
            )
        }
        val simResolution = SimRouting.resolveSubscriptionForSim(context, safeSim)
        if (!simResolution.isValid) {
            return DispatchOutcome(
                false,
                simResolution.errorMessage ?: "تعذر تحديد ${ArabicTextFormat.simLabel(safeSim)} بدقة"
            )
        }
        val loanId = LoanManager.createManualPending(context, phone, safeSim, amount)
            ?: return DispatchOutcome(false, "لدى العميل سلفة نشطة أو طلب قيد المعالجة بالفعل", duplicateBlocked = true)

        val card = CardStore.takeFirstCard(context, amount, safeSim)
        if (card.isNullOrBlank()) {
            LoanManager.finishRequest(context, loanId, false)
            return DispatchOutcome(
                false,
                "لا يتوفر كرت فئة ${ArabicTextFormat.riyal(amount)} في ${ArabicTextFormat.simLabel(safeSim)}"
            )
        }
        LoanManager.attachCard(context, loanId, card)
        return try {
            val message = ye.alkamel.cardsender.SalafniMessageTemplates.formatLoanCardDispatch(
                context = context,
                phone = phone,
                amount = amount,
                cardNumber = card
            )
            val sendResult = ye.alkamel.cardsender.SmsDispatchEngine.submitTrackedSms(
                context = context,
                phone = phone,
                message = message,
                requestedSim = safeSim,
                providedSubscriptionId = simResolution.subscriptionId,
                trackingId = "manual_loan:$loanId",
                attempt = 0
            ) { partIndex, partCount, _ ->
                Intent(context, LoanSmsSentReceiver::class.java).apply {
                    action = "${StorageConstants.ACTION_PREFIX}.LOAN_SENT.$loanId.$partIndex"
                    putExtra("loan_id", loanId)
                    putExtra("loan_phone", phone)
                    putExtra("loan_card", card)
                    putExtra("loan_sim", safeSim)
                    putExtra("loan_amount", amount)
                    putExtra(LoanSmsSentReceiver.EXTRA_PART_INDEX, partIndex)
                    putExtra(LoanSmsSentReceiver.EXTRA_PART_COUNT, partCount)
                }
            }
            if (!sendResult.success) {
                LoanManager.finishRequest(context, loanId, false)
                return DispatchOutcome(
                    false,
                    "تعذر إرسال رسالة السلفة وتم تجميد الكرت في دفتر التخصيص لمنع تكرار صرفه: ${sendResult.error}"
                )
            }
            DispatchOutcome(true, "تم إرسال طلب سلفة ${ArabicTextFormat.riyal(amount)} عبر ${ArabicTextFormat.simLabel(safeSim)} للرقم $phone")
        } catch (e: Exception) {
            LoanManager.finishRequest(context, loanId, false)
            DispatchOutcome(false, "تعذر إرسال رسالة السلفة وتم تجميد الكرت في دفتر التخصيص لمنع تكرار صرفه: ${e.message.orEmpty()}")
        }
    }
}

/**
 * 3D Quick Send / Sell Card Bottom Sheet matching `#sendCardSheet` from the interactive 3D reference.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickSendCardBottomSheet(
    initialSim: Int = 1,
    initialCategory: Int? = null,
    initialAsLoan: Boolean = false,
    onDismiss: () -> Unit,
    onDispatched: () -> Unit = {}
) {
    val context = LocalContext.current
    val ext = AlKamelTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedSim by remember(initialSim) { mutableIntStateOf(if (initialSim == 2) 2 else 1) }
    var simRefreshTick by remember { mutableIntStateOf(0) }
    var phoneText by remember { mutableStateOf("") }
    var asLoan by remember(initialAsLoan) { mutableStateOf(initialAsLoan) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        simRefreshTick++
    }

    val categories = remember(selectedSim, simRefreshTick) {
        val loaded = CardStore.categories(context, selectedSim)
        if (loaded.isNotEmpty()) loaded else listOf(100, 200, 250, 500)
    }
    val categoryCounts = remember(categories, selectedSim, simRefreshTick) {
        categories.associateWith { CardStore.count(context, it, selectedSim) }
    }
    var selectedCategory by remember(categories, initialCategory) {
        val preferred = when {
            initialCategory != null && initialCategory in categories -> initialCategory
            else -> categories.firstOrNull() ?: 100
        }
        mutableIntStateOf(preferred)
    }

    fun executeDispatch() {
        val outcome = if (asLoan) {
            QuickCardDispatcher.dispatchSafeLoan(
                context = context,
                rawPhone = phoneText,
                sim = selectedSim,
                amount = selectedCategory
            )
        } else {
            QuickCardDispatcher.enqueueSafeCardSale(
                context = context,
                rawPhone = phoneText,
                amount = selectedCategory,
                sim = selectedSim
            )
        }
        statusMessage = outcome.message
        statusIsError = !outcome.success
        Toast.makeText(context, outcome.message, Toast.LENGTH_SHORT).show()
        if (outcome.success) {
            onDispatched()
            onDismiss()
        }
    }

    val dispatchPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        simRefreshTick++
        val smsGranted = grants[Manifest.permission.SEND_SMS] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
        if (smsGranted) {
            executeDispatch()
        } else {
            statusIsError = true
            statusMessage = "يلزم منح صلاحية إرسال الرسائل SMS لتنفيذ الإرسال الفوري"
        }
    }

    var pendingContactIntent by remember { mutableStateOf<Intent?>(null) }
    var shouldLaunchPickerAfterPermission by remember { mutableStateOf(false) }

    fun applyPickedContactResult(data: Intent?, onSecurityError: (() -> Unit)? = null) {
        try {
            val picked = QuickCardDispatcher.extractPhoneFromPickerResult(context, data)
            if (!picked.isNullOrBlank()) {
                phoneText = picked.take(14)
                statusMessage = null
                statusIsError = false
            } else {
                statusIsError = true
                statusMessage = "تعذر العثور على رقم جوال صالح في جهة الاتصال المختارة"
            }
        } catch (_: SecurityException) {
            if (onSecurityError != null) {
                onSecurityError()
            } else {
                statusIsError = true
                statusMessage = "يرجى منح صلاحية قراءة جهات الاتصال لاستخراج الرقم"
            }
        } catch (_: Exception) {
            statusIsError = true
            statusMessage = "تعذر قراءة الرقم من جهة الاتصال"
        }
    }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val deferred = pendingContactIntent
        pendingContactIntent = null
        if (deferred != null) {
            if (granted) {
                applyPickedContactResult(deferred, onSecurityError = null)
            } else {
                statusIsError = true
                statusMessage = "تم رفض صلاحية جهات الاتصال؛ يمكنك إدخال الرقم يدوياً"
            }
        } else {
            shouldLaunchPickerAfterPermission = true
        }
    }

    val contactPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            applyPickedContactResult(result.data) {
                pendingContactIntent = result.data
                contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
            }
        }
    }

    fun openSystemContactPicker() {
        statusMessage = null
        statusIsError = false
        val intents = listOf(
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
        for (intent in intents) {
            try {
                contactPickerLauncher.launch(intent)
                return
            } catch (_: Exception) {
                // Try next picker intent
            }
        }
        statusIsError = true
        statusMessage = "لا يوجد تطبيق جهات اتصال متاح على الجهاز"
    }

    LaunchedEffect(shouldLaunchPickerAfterPermission) {
        if (shouldLaunchPickerAfterPermission) {
            shouldLaunchPickerAfterPermission = false
            openSystemContactPicker()
        }
    }

    val launchContactPicker: () -> Unit = {
        statusMessage = null
        statusIsError = false
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            openSystemContactPicker()
        } else {
            // Request READ_CONTACTS first so Contacts/Lookup URIs on MIUI/HyperOS/Samsung resolve cleanly
            contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
        }
    }

    val sheetBg = Brush.linearGradient(
        colors = listOf(ext.surfaceElevated, MaterialTheme.colorScheme.surface)
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("quick_send_sheet")
                .clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                .background(sheetBg)
                .border(
                    width = 1.dp,
                    color = ext.cardBorder,
                    shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
                )
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Centered Drag Handle
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(48.dp)
                    .height(5.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(ext.textMuted.copy(alpha = 0.45f))
            )

            // Header Row: Title + Circular Recessed Close Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "إرسال / بيع كرت سريع",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Recessed3D(
                    modifier = Modifier.size(38.dp),
                    cornerRadius = 19.dp,
                    contentPadding = PaddingValues(0.dp),
                    tag = "quick_send_close_btn",
                    onClick = onDismiss
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "إغلاق",
                        tint = ext.textMuted,
                        modifier = Modifier
                            .size(18.dp)
                            .align(Alignment.Center)
                    )
                }
            }

            // SIM 1 / SIM 2 Toggle + Live Verified Slot Binding Status
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SimSelectorBar(
                    selectedSim = selectedSim,
                    onSelect = {
                        selectedSim = it
                        statusMessage = null
                        statusIsError = false
                    },
                    includeAll = false
                )
                val activeSlots = remember(selectedSim, simRefreshTick) { SimRouting.activeSimSlots(context) }
                val liveRoute = remember(selectedSim, simRefreshTick) { SimRouting.resolveSubscriptionForSim(context, selectedSim) }
                val activeInfo = activeSlots[selectedSim]
                val routeHintText = when {
                    activeInfo != null && activeInfo.carrierLabel.isNotBlank() ->
                        "الإرسال الفعلي عبر ${ArabicTextFormat.simLabel(selectedSim)} • ${activeInfo.carrierLabel}"
                    activeInfo != null ->
                        "الإرسال الفعلي عبر ${ArabicTextFormat.simLabel(selectedSim)} (المدخل ${activeInfo.slotIndex + 1})"
                    !liveRoute.isValid && !liveRoute.errorMessage.isNullOrBlank() ->
                        liveRoute.errorMessage
                    else -> null
                }
                if (!routeHintText.isNullOrBlank()) {
                    val isWarning = !liveRoute.isValid
                    Text(
                        text = routeHintText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isWarning) ext.brandOrange else ext.brandBlue,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp)
                            .testTag("quick_send_sim_route_hint")
                    )
                }
            }

            // Recessed Recipient Phone Input (LTR Monospace Digits) + Contacts Picker Button
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "رقم هاتف المستلم",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = ext.textMuted
                    )
                    Text(
                        text = "أو اختر من جهات الاتصال",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ext.brandBlue
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Recessed3D(
                        modifier = Modifier.weight(1f),
                        cornerRadius = 18.dp,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            BasicTextField(
                                value = phoneText,
                                onValueChange = { input ->
                                    phoneText = input.filter { it.isDigit() || it == '+' }.take(14)
                                    statusMessage = null
                                    statusIsError = false
                                },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Start
                                ),
                                cursorBrush = SolidColor(ext.brandOrange),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("quick_send_phone_input"),
                                decorationBox = { innerTextField ->
                                    if (phoneText.isEmpty()) {
                                        Text(
                                            text = "772072056",
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = ext.textMuted.copy(alpha = if (ext.isDark) 0.65f else 0.78f)
                                        )
                                    }
                                    innerTextField()
                                }
                            )
                        }
                    }

                    val pickerShape = RoundedCornerShape(16.dp)
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .testTag("quick_send_pick_contact_btn")
                            .shadow(
                                elevation = 8.dp,
                                shape = pickerShape,
                                ambientColor = AlkamelColors.BrandBlue.copy(alpha = 0.40f),
                                spotColor = AlkamelColors.BrandBlueBright.copy(alpha = 0.45f)
                            )
                            .clip(pickerShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(AlkamelColors.BrandBlueBright, AlkamelColors.BrandBlue)
                                )
                            )
                            .border(1.dp, Color.White.copy(alpha = 0.30f), pickerShape)
                            .clickable(onClick = { launchContactPicker() }),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Contacts,
                            contentDescription = "اختيار رقم من جهات الاتصال",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            // Complete 4-Column Denomination Grid (displays ALL configured CardStore categories with no cap)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "اختر فئة الكرت (${ArabicTextFormat.number(categories.size)} فئة)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = ext.textMuted
                    )
                    val selCount = categoryCounts[selectedCategory] ?: 0
                    Text(
                        text = "المتاح: ${ArabicTextFormat.number(selCount)} كرت",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (selCount > 0) ext.brandOrange else ext.brandRed
                    )
                }

                val rows = categories.chunked(4)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quick_send_categories_grid"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    rows.forEach { rowCats ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowCats.forEach { amount ->
                                val active = selectedCategory == amount
                                val stock = categoryCounts[amount] ?: 0
                                val shape = RoundedCornerShape(14.dp)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("quick_send_cat_$amount")
                                        .then(
                                            if (active) {
                                                Modifier
                                                    .shadow(
                                                        elevation = 8.dp,
                                                        shape = shape,
                                                        ambientColor = AlkamelColors.BrandRed.copy(alpha = 0.45f),
                                                        spotColor = AlkamelColors.BrandOrangeBright.copy(alpha = 0.45f)
                                                    )
                                                    .clip(shape)
                                                    .background(AlkamelColors.OrangeRed3DGradient)
                                                    .border(1.dp, Color.White.copy(alpha = 0.28f), shape)
                                            } else {
                                                Modifier
                                                    .clip(shape)
                                                    .background(
                                                        Brush.linearGradient(
                                                            listOf(ext.surfaceElevated, MaterialTheme.colorScheme.surface)
                                                        )
                                                    )
                                                    .border(1.dp, if (ext.isDark) ext.cardBorder else ext.cardBorderStrong, shape)
                                            }
                                        )
                                        .clickable {
                                            selectedCategory = amount
                                            statusMessage = null
                                            statusIsError = false
                                        }
                                        .padding(vertical = 9.dp, horizontal = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = ArabicTextFormat.number(amount),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Black,
                                            color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = "${ArabicTextFormat.number(stock)}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = if (active) Color.White.copy(alpha = 0.85f) else ext.textMuted,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                            repeat(4 - rowCats.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // Recessed Loan Toggle Row matching HTML (Owner exception: any card category allowed here)
            Recessed3D(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 18.dp,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                tag = "quick_send_loan_row",
                onClick = {
                    asLoan = !asLoan
                    statusMessage = null
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Checkbox(
                        checked = asLoan,
                        onCheckedChange = { checked ->
                            asLoan = checked
                            statusMessage = null
                        },
                        colors = CheckboxDefaults.colors(
                            checkedColor = ext.brandRed,
                            uncheckedColor = ext.textMuted,
                            checkmarkColor = Color.White
                        ),
                        modifier = Modifier.testTag("quick_send_loan_checkbox")
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "تسجيل العملية كـ \"سلفة\" آجلة",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (asLoan) {
                            Text(
                                text = "استثناء يدوي: صرف فئة ${ArabicTextFormat.riyal(selectedCategory)} كسلفة (طلب المشترك يبقى ${ArabicTextFormat.riyal(LoanManager.LOAN_AMOUNT)} فقط)",
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.brandOrange,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Optional Validation / Feedback Strip
            statusMessage?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (statusIsError) ext.dangerContainer else ext.successContainer,
                    border = BorderStroke(1.dp, if (statusIsError) ext.dangerStroke else ext.successStroke),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (statusIsError) ext.danger else ext.success,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }

            // Primary 3D Orange-Red Submit CTA
            GradientButton3D(
                text = if (asLoan) "تأكيد صرف سلفة ${ArabicTextFormat.riyal(selectedCategory)}" else "تأكيد الإرسال الفوري",
                icon = AlKamelIcons.Bolt,
                variant = Button3DVariant.ORANGE_RED,
                cornerRadius = 18.dp,
                minHeight = 52.dp,
                modifier = Modifier.fillMaxWidth(),
                tag = "quick_send_confirm_btn",
                onClick = {
                    val missing = buildList {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
                            add(Manifest.permission.SEND_SMS)
                        }
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
                            add(Manifest.permission.READ_PHONE_STATE)
                        }
                    }
                    if (missing.isNotEmpty()) {
                        dispatchPermissionsLauncher.launch(missing.toTypedArray())
                    } else {
                        executeDispatch()
                    }
                }
            )
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
