package ye.alkamel.cardsender.licensing

import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

/**
 * Verify-only Offline Device-Bound Licensing engine using Ed25519 (RFC 8032)
 * asymmetric digital signatures.
 *
 * Security model:
 * - ONLY the 32-byte Ed25519 Public Key is embedded inside this APK.
 * - The Ed25519 Private Key is NEVER included in the APK or app source code;
 *   it lives exclusively in the vendor's offline key generator.
 * - Every activation code binds the target device's canonical 16-hex Device ID
 *   and license type/expiry into a signed UTF-8 payload:
 *   * LIFETIME: `ALKAMEL-SALES|ED25519|V3|LIFETIME|<COMPACT_DEVICE_ID>|PERMANENT`
 *     Code format: `AKM3.L.<BASE64URL_64BYTE_SIGNATURE>`
 *   * EXPIRING: `ALKAMEL-SALES|ED25519|V3|EXPIRING|<COMPACT_DEVICE_ID>|<YYYYMMDD>`
 *     Code format: `AKM3.E.<YYYYMMDD>.<BASE64URL_64BYTE_SIGNATURE>`
 */
object Ed25519LicenseVerifier {

    const val CODE_PREFIX = "AKM3"
    const val TYPE_TOKEN_LIFETIME = "L"
    const val TYPE_TOKEN_EXPIRING = "E"
    const val PAYLOAD_HEADER = "ALKAMEL-SALES|ED25519|V3"

    private const val ED25519_PUBLIC_KEY_LEN = 32
    private const val ED25519_SIGNATURE_LEN = 64
    private val COMPACT_DATE_REGEX = Regex("^\\d{8}$")
    private val UTC_TZ: TimeZone = TimeZone.getTimeZone("UTC")

    /**
     * Production 32-byte Ed25519 Public Key (raw hex).
     * Public key ONLY — safe to embed in client APK for offline signature verification.
     */
    const val PRODUCTION_PUBLIC_KEY_HEX =
        "0FB70CDB9A88B8BB57761ACD1DE5168A04F2BF1CAA7F3DB261123B8D520F9DAB"

    val PRODUCTION_PUBLIC_KEY_BYTES: ByteArray
        get() = decodeHex(PRODUCTION_PUBLIC_KEY_HEX)

    /**
     * Builds the exact canonical UTF-8 payload bytes signed by the vendor's Ed25519 Private Key.
     */
    fun buildCanonicalPayload(
        type: LicenseType,
        compactDeviceId: String,
        expiryDateCompact: String? = null
    ): ByteArray {
        val text = when (type) {
            LicenseType.LIFETIME -> "$PAYLOAD_HEADER|LIFETIME|$compactDeviceId|PERMANENT"
            LicenseType.EXPIRING -> {
                require(!expiryDateCompact.isNullOrBlank()) { "EXPIRING payload requires YYYYMMDD date" }
                "$PAYLOAD_HEADER|EXPIRING|$compactDeviceId|$expiryDateCompact"
            }
        }
        return text.toByteArray(Charsets.UTF_8)
    }

    /**
     * Verifies a user-entered Ed25519 activation code offline against [deviceId] and [nowMillis].
     * Defaults to [PRODUCTION_PUBLIC_KEY_BYTES]; accepts an explicit [publicKeyBytes] for unit tests.
     */
    fun verifyCode(
        rawCode: String,
        deviceId: String,
        nowMillis: Long = System.currentTimeMillis(),
        publicKeyBytes: ByteArray = PRODUCTION_PUBLIC_KEY_BYTES
    ): LicenseVerificationResult {
        val trimmed = rawCode.trim()
        if (trimmed.isEmpty()) {
            return LicenseVerificationResult.Invalid(
                reason = LicenseFailureReason.EMPTY_CODE,
                message = "أدخل رمز التفعيل أولاً"
            )
        }

        if (publicKeyBytes.size != ED25519_PUBLIC_KEY_LEN) {
            return LicenseVerificationResult.Invalid(
                reason = LicenseFailureReason.INVALID_SIGNATURE_OR_WRONG_DEVICE,
                message = "مفتاح التحقق الرقمي غير صالح"
            )
        }

        val compactDevice = DeviceIdProvider.normalizeCompact(deviceId)
            ?: return LicenseVerificationResult.Invalid(
                reason = LicenseFailureReason.INVALID_SIGNATURE_OR_WRONG_DEVICE,
                message = "معرّف الجهاز غير صالح"
            )

        // Strip all whitespace/line-breaks (safe when copying multi-line codes from WhatsApp/SMS)
        // while PRESERVING exact case for the Base64URL Ed25519 signature.
        val cleaned = trimmed.replace(Regex("\\s+"), "")
        val parts = cleaned.split(".")
        if (parts.size < 3 || !parts[0].equals(CODE_PREFIX, ignoreCase = true)) {
            return LicenseVerificationResult.Invalid(
                reason = LicenseFailureReason.INVALID_FORMAT,
                message = "صيغة رمز التفعيل غير صحيحة"
            )
        }

        return when (parts[1].uppercase(Locale.US)) {
            TYPE_TOKEN_LIFETIME -> verifyLifetime(
                parts = parts,
                compactDevice = compactDevice,
                publicKeyBytes = publicKeyBytes
            )
            TYPE_TOKEN_EXPIRING -> verifyExpiring(
                parts = parts,
                compactDevice = compactDevice,
                nowMillis = nowMillis,
                publicKeyBytes = publicKeyBytes
            )
            else -> LicenseVerificationResult.Invalid(
                reason = LicenseFailureReason.INVALID_FORMAT,
                message = "نوع رمز التفعيل غير معروف"
            )
        }
    }

    private fun verifyLifetime(
        parts: List<String>,
        compactDevice: String,
        publicKeyBytes: ByteArray
    ): LicenseVerificationResult {
        if (parts.size != 3) {
            return LicenseVerificationResult.Invalid(
                reason = LicenseFailureReason.INVALID_FORMAT,
                message = "صيغة رمز التفعيل الدائم غير صحيحة"
            )
        }

        val sigBytes = decodeBase64UrlSignature(parts[2])
            ?: return LicenseVerificationResult.Invalid(
                reason = LicenseFailureReason.INVALID_FORMAT,
                message = "توقيع رمز التفعيل غير مكتمل أو تالف"
            )

        val payload = buildCanonicalPayload(
            type = LicenseType.LIFETIME,
            compactDeviceId = compactDevice
        )
        if (!verifyEd25519Signature(publicKeyBytes, payload, sigBytes)) {
            return LicenseVerificationResult.Invalid(
                reason = LicenseFailureReason.INVALID_SIGNATURE_OR_WRONG_DEVICE,
                message = "رمز التفعيل غير صالح أو مخصص لجهاز آخر"
            )
        }

        val canonicalSig = encodeBase64UrlNoPadding(sigBytes)
        return LicenseVerificationResult.Valid(
            type = LicenseType.LIFETIME,
            normalizedDeviceId = DeviceIdProvider.formatDeviceId(compactDevice),
            normalizedCode = "$CODE_PREFIX.$TYPE_TOKEN_LIFETIME.$canonicalSig",
            expiryDateCompact = null,
            expiryEpochMillis = null
        )
    }

    private fun verifyExpiring(
        parts: List<String>,
        compactDevice: String,
        nowMillis: Long,
        publicKeyBytes: ByteArray
    ): LicenseVerificationResult {
        if (parts.size != 4) {
            return LicenseVerificationResult.Invalid(
                reason = LicenseFailureReason.INVALID_FORMAT,
                message = "صيغة رمز التفعيل المحدد غير صحيحة"
            )
        }

        val dateCompact = parts[2]
        if (!COMPACT_DATE_REGEX.matches(dateCompact)) {
            return LicenseVerificationResult.Invalid(
                reason = LicenseFailureReason.INVALID_FORMAT,
                message = "صيغة تاريخ الانتهاء في رمز التفعيل غير صحيحة"
            )
        }

        val expiryMillis = parseExpiryEndOfDayUtc(dateCompact)
            ?: return LicenseVerificationResult.Invalid(
                reason = LicenseFailureReason.INVALID_EXPIRY_DATE,
                message = "تاريخ انتهاء الترخيص في الرمز غير صالح"
            )

        val sigBytes = decodeBase64UrlSignature(parts[3])
            ?: return LicenseVerificationResult.Invalid(
                reason = LicenseFailureReason.INVALID_FORMAT,
                message = "توقيع رمز التفعيل غير مكتمل أو تالف"
            )

        val payload = buildCanonicalPayload(
            type = LicenseType.EXPIRING,
            compactDeviceId = compactDevice,
            expiryDateCompact = dateCompact
        )
        if (!verifyEd25519Signature(publicKeyBytes, payload, sigBytes)) {
            return LicenseVerificationResult.Invalid(
                reason = LicenseFailureReason.INVALID_SIGNATURE_OR_WRONG_DEVICE,
                message = "رمز التفعيل غير صالح أو مخصص لجهاز آخر"
            )
        }

        if (nowMillis > expiryMillis) {
            return LicenseVerificationResult.Invalid(
                reason = LicenseFailureReason.EXPIRED,
                message = "انتهت صلاحية رمز التفعيل بتاريخ ${formatDisplayDate(dateCompact)}",
                expiryDateCompact = dateCompact,
                expiryEpochMillis = expiryMillis
            )
        }

        val canonicalSig = encodeBase64UrlNoPadding(sigBytes)
        return LicenseVerificationResult.Valid(
            type = LicenseType.EXPIRING,
            normalizedDeviceId = DeviceIdProvider.formatDeviceId(compactDevice),
            normalizedCode = "$CODE_PREFIX.$TYPE_TOKEN_EXPIRING.$dateCompact.$canonicalSig",
            expiryDateCompact = dateCompact,
            expiryEpochMillis = expiryMillis
        )
    }

    /**
     * Verifies a 64-byte RFC 8032 Ed25519 signature using BouncyCastle
     * (compatible with Android API 24+ and standard JVM).
     */
    fun verifyEd25519Signature(
        publicKeyBytes: ByteArray,
        payload: ByteArray,
        signatureBytes: ByteArray
    ): Boolean {
        if (publicKeyBytes.size != ED25519_PUBLIC_KEY_LEN || signatureBytes.size != ED25519_SIGNATURE_LEN) {
            return false
        }
        return runCatching {
            val pubParams = Ed25519PublicKeyParameters(publicKeyBytes, 0)
            val verifier = Ed25519Signer()
            verifier.init(false, pubParams)
            verifier.update(payload, 0, payload.size)
            verifier.verifySignature(signatureBytes)
        }.getOrDefault(false)
    }

    /**
     * Parses a strict calendar date `YYYYMMDD` into its UTC end-of-day timestamp (`23:59:59.999 UTC`).
     * Returns null for non-existent calendar dates such as `20260230` or `20261301`.
     */
    fun parseExpiryEndOfDayUtc(compactDate: String): Long? {
        if (!COMPACT_DATE_REGEX.matches(compactDate)) return null
        val year = compactDate.substring(0, 4).toIntOrNull() ?: return null
        val month = compactDate.substring(4, 6).toIntOrNull() ?: return null
        val day = compactDate.substring(6, 8).toIntOrNull() ?: return null
        if (year !in 2020..2199 || month !in 1..12 || day !in 1..31) return null

        return runCatching {
            val cal = GregorianCalendar(UTC_TZ, Locale.US).apply {
                isLenient = false
                clear()
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month - 1)
                set(Calendar.DAY_OF_MONTH, day)
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
                set(Calendar.MILLISECOND, 999)
            }
            cal.timeInMillis
        }.getOrNull()
    }

    fun formatCompactDateUtc(epochMillis: Long): String {
        val cal = GregorianCalendar(UTC_TZ, Locale.US).apply {
            timeInMillis = epochMillis
        }
        val y = cal.get(Calendar.YEAR)
        val m = cal.get(Calendar.MONTH) + 1
        val d = cal.get(Calendar.DAY_OF_MONTH)
        return "%04d%02d%02d".format(Locale.US, y, m, d)
    }

    fun formatDisplayDate(compactDate: String): String {
        if (!COMPACT_DATE_REGEX.matches(compactDate)) return compactDate
        return "${compactDate.substring(0, 4)}/${compactDate.substring(4, 6)}/${compactDate.substring(6, 8)}"
    }

    private const val B64U_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    internal fun encodeBase64UrlNoPadding(bytes: ByteArray): String {
        val sb = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val hasB1 = (i + 1) < bytes.size
            val hasB2 = (i + 2) < bytes.size
            val b1 = if (hasB1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) bytes[i + 2].toInt() and 0xFF else 0

            sb.append(B64U_ALPHABET[b0 ushr 2])
            sb.append(B64U_ALPHABET[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            if (hasB1) {
                sb.append(B64U_ALPHABET[((b1 and 0x0F) shl 2) or (b2 ushr 6)])
            }
            if (hasB2) {
                sb.append(B64U_ALPHABET[b2 and 0x3F])
            }
            i += 3
        }
        return sb.toString()
    }

    internal fun decodeBase64UrlSignature(encoded: String): ByteArray? {
        val normalized = encoded
            .replace('+', '-')
            .replace('/', '_')
            .trimEnd('=')
        if (normalized.isEmpty() || normalized.length % 4 == 1) return null

        val out = ByteArray((normalized.length * 3) / 4)
        var outIdx = 0
        var buf = 0
        var bits = 0
        for (ch in normalized) {
            val v = when (ch) {
                in 'A'..'Z' -> ch.code - 'A'.code
                in 'a'..'z' -> ch.code - 'a'.code + 26
                in '0'..'9' -> ch.code - '0'.code + 52
                '-' -> 62
                '_' -> 63
                else -> return null
            }
            buf = (buf shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out[outIdx++] = ((buf ushr bits) and 0xFF).toByte()
            }
        }
        if (bits > 0 && (buf and ((1 shl bits) - 1)) != 0) return null
        return if (outIdx == ED25519_SIGNATURE_LEN) out else null
    }

    internal fun decodeHex(hex: String): ByteArray {
        val clean = hex.trim()
        require(clean.length % 2 == 0) { "Hex length must be even" }
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            val hi = Character.digit(clean[i * 2], 16)
            val lo = Character.digit(clean[i * 2 + 1], 16)
            require(hi >= 0 && lo >= 0) { "Invalid hex character in key" }
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }
}
