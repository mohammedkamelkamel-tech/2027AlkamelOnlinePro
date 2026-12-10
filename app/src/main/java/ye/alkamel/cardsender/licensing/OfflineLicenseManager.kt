package ye.alkamel.cardsender.licensing

import android.content.Context
import androidx.annotation.VisibleForTesting
import ye.alkamel.cardsender.StorageConstants
import java.util.concurrent.TimeUnit

/**
 * Persistent Offline Device-Bound Licensing Manager for «الكامل-مبيعات» (Ed25519).
 *
 * - Fully offline (no server or internet required).
 * - Embeds ONLY the Ed25519 Public Key for signature verification (zero private key in APK).
 * - Cryptographically re-verifies the persisted Ed25519 signature against the live
 *   device's canonical Device ID on every status check.
 * - Persists activation synchronously via `SharedPreferences.Editor.commit()` so
 *   license status survives app termination and device reboots.
 * - Guards EXPIRING licenses against backward clock tampering using a persisted
 *   monotonic high-water mark (`v3_ed25519_last_verified_ms`).
 * - Automatically purges all legacy activation keys (v1 & v2) so old codes can never unlock.
 */
object OfflineLicenseManager {

    private const val PREFS = StorageConstants.PREF_LICENSE

    private const val KEY_SCHEMA_VERSION = "v3_ed25519_schema_version"
    private const val KEY_CODE = "v3_ed25519_code"
    private const val KEY_TYPE = "v3_ed25519_type"
    private const val KEY_DEVICE_ID = "v3_ed25519_device_id"
    private const val KEY_EXPIRY_DATE = "v3_ed25519_expiry_date"
    private const val KEY_EXPIRY_MS = "v3_ed25519_expiry_ms"
    private const val KEY_ACTIVATED_AT_MS = "v3_ed25519_activated_at_ms"
    private const val KEY_LAST_VERIFIED_MS = "v3_ed25519_last_verified_ms"

    private const val SCHEMA_V3_ED25519 = 3

    // Legacy v1 and v2 keys purged automatically so prior non-Ed25519 schemes never bypass verification.
    private val LEGACY_KEYS = listOf(
        "type", "expires_at", "code", "device",
        "v2_schema_version", "v2_license_code", "v2_license_type",
        "v2_device_id", "v2_expiry_date", "v2_expiry_ms",
        "v2_activated_at_ms", "v2_last_verified_ms"
    )

    // Flag >48h backward clock manipulation on EXPIRING licenses while allowing minor NTP/timezone adjustments.
    private const val CLOCK_ROLLBACK_FLAG_MS = 48L * 60L * 60L * 1000L
    private const val HIGH_WATER_PERSIST_INTERVAL_MS = 15L * 60L * 1000L

    /**
     * Test-only override allowing unit/Robolectric tests to supply an ephemeral
     * test Ed25519 public key without ever placing the production private key in the repo.
     * In production this is always null, so [Ed25519LicenseVerifier.PRODUCTION_PUBLIC_KEY_BYTES] is used.
     */
    @VisibleForTesting
    internal var verificationPublicKeyOverride: ByteArray? = null

    private fun activePublicKeyBytes(): ByteArray =
        verificationPublicKeyOverride ?: Ed25519LicenseVerifier.PRODUCTION_PUBLIC_KEY_BYTES

    fun getDeviceId(context: Context): String = DeviceIdProvider.getDeviceId(context)

    fun isLicensed(
        context: Context,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean = getLicenseState(context, nowMillis) is LicenseState.Active

    /**
     * Evaluates and cryptographically re-verifies the persisted Ed25519 license for this device.
     */
    fun getLicenseState(
        context: Context,
        nowMillis: Long = System.currentTimeMillis()
    ): LicenseState {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        purgeLegacyKeysIfPresent(prefs)

        val currentDeviceId = DeviceIdProvider.getDeviceId(app)
        val storedCode = prefs.getString(KEY_CODE, null)?.trim()
        val storedDeviceId = prefs.getString(KEY_DEVICE_ID, null)?.trim()

        if (storedCode.isNullOrEmpty() || storedDeviceId.isNullOrEmpty()) {
            return LicenseState.Unlicensed(currentDeviceId)
        }

        if (!storedDeviceId.equals(currentDeviceId, ignoreCase = true)) {
            return LicenseState.DeviceMismatch(
                currentDeviceId = currentDeviceId,
                storedDeviceId = storedDeviceId
            )
        }

        val lastVerifiedMs = prefs.getLong(KEY_LAST_VERIFIED_MS, 0L)
        val activatedAtMs = prefs.getLong(KEY_ACTIVATED_AT_MS, nowMillis)
        val effectiveNow = maxOf(nowMillis, lastVerifiedMs)

        val verified = Ed25519LicenseVerifier.verifyCode(
            rawCode = storedCode,
            deviceId = currentDeviceId,
            nowMillis = effectiveNow,
            publicKeyBytes = activePublicKeyBytes()
        )

        return when (verified) {
            is LicenseVerificationResult.Valid -> {
                if (verified.type == LicenseType.EXPIRING &&
                    lastVerifiedMs > 0L &&
                    nowMillis + CLOCK_ROLLBACK_FLAG_MS < lastVerifiedMs
                ) {
                    return LicenseState.ClockTampered(
                        deviceId = currentDeviceId,
                        lastVerifiedAtMillis = lastVerifiedMs,
                        currentTimeMillis = nowMillis
                    )
                }

                if (nowMillis > lastVerifiedMs + HIGH_WATER_PERSIST_INTERVAL_MS) {
                    prefs.edit().putLong(KEY_LAST_VERIFIED_MS, nowMillis).commit()
                }

                val remaining = verified.expiryEpochMillis?.let { exp ->
                    (exp - effectiveNow).coerceAtLeast(0L)
                }
                LicenseState.Active(
                    type = verified.type,
                    deviceId = currentDeviceId,
                    normalizedCode = verified.normalizedCode,
                    expiryDateCompact = verified.expiryDateCompact,
                    expiryEpochMillis = verified.expiryEpochMillis,
                    activatedAtMillis = activatedAtMs,
                    remainingMillis = remaining
                )
            }

            is LicenseVerificationResult.Invalid -> {
                if (verified.reason == LicenseFailureReason.EXPIRED &&
                    verified.expiryDateCompact != null &&
                    verified.expiryEpochMillis != null
                ) {
                    LicenseState.Expired(
                        deviceId = currentDeviceId,
                        expiryDateCompact = verified.expiryDateCompact,
                        expiryEpochMillis = verified.expiryEpochMillis
                    )
                } else {
                    LicenseState.Unlicensed(currentDeviceId)
                }
            }
        }
    }

    /**
     * Verifies [rawCode] using the embedded Ed25519 Public Key against this device's Device ID
     * and persists the license permanently on success. Supports seamless renewal and upgrade.
     */
    fun activate(
        context: Context,
        rawCode: String,
        nowMillis: Long = System.currentTimeMillis()
    ): LicenseActivationResult {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        purgeLegacyKeysIfPresent(prefs)

        val currentDeviceId = DeviceIdProvider.getDeviceId(app)
        val lastVerifiedMs = prefs.getLong(KEY_LAST_VERIFIED_MS, 0L)
        val effectiveNow = maxOf(nowMillis, lastVerifiedMs)

        val verified = Ed25519LicenseVerifier.verifyCode(
            rawCode = rawCode,
            deviceId = currentDeviceId,
            nowMillis = effectiveNow,
            publicKeyBytes = activePublicKeyBytes()
        )

        return when (verified) {
            is LicenseVerificationResult.Invalid -> {
                LicenseActivationResult.Failure(
                    reason = verified.reason,
                    message = verified.message
                )
            }

            is LicenseVerificationResult.Valid -> {
                val editor = prefs.edit()
                LEGACY_KEYS.forEach { editor.remove(it) }
                editor
                    .putInt(KEY_SCHEMA_VERSION, SCHEMA_V3_ED25519)
                    .putString(KEY_CODE, verified.normalizedCode)
                    .putString(KEY_TYPE, verified.type.name)
                    .putString(KEY_DEVICE_ID, verified.normalizedDeviceId)
                    .putString(KEY_EXPIRY_DATE, verified.expiryDateCompact ?: "")
                    .putLong(KEY_EXPIRY_MS, verified.expiryEpochMillis ?: 0L)
                    .putLong(KEY_ACTIVATED_AT_MS, nowMillis)
                    .putLong(KEY_LAST_VERIFIED_MS, effectiveNow)
                    .commit()

                val remaining = verified.expiryEpochMillis?.let { exp ->
                    (exp - effectiveNow).coerceAtLeast(0L)
                }
                LicenseActivationResult.Success(
                    LicenseState.Active(
                        type = verified.type,
                        deviceId = verified.normalizedDeviceId,
                        normalizedCode = verified.normalizedCode,
                        expiryDateCompact = verified.expiryDateCompact,
                        expiryEpochMillis = verified.expiryEpochMillis,
                        activatedAtMillis = nowMillis,
                        remainingMillis = remaining
                    )
                )
            }
        }
    }

    /**
     * Clears persisted activation data while preserving any fallback device ID seed.
     */
    fun clearLicense(context: Context) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        LEGACY_KEYS.forEach { editor.remove(it) }
        editor
            .remove(KEY_SCHEMA_VERSION)
            .remove(KEY_CODE)
            .remove(KEY_TYPE)
            .remove(KEY_DEVICE_ID)
            .remove(KEY_EXPIRY_DATE)
            .remove(KEY_EXPIRY_MS)
            .remove(KEY_ACTIVATED_AT_MS)
            .remove(KEY_LAST_VERIFIED_MS)
            .commit()
    }

    /**
     * Returns a concise Arabic status summary for headers, drawer, and license card.
     */
    fun statusSummary(
        context: Context,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        return when (val state = getLicenseState(context, nowMillis)) {
            is LicenseState.Active -> when (state.type) {
                LicenseType.LIFETIME -> "مفعّل مدى الحياة"
                LicenseType.EXPIRING -> {
                    val leftMs = (state.remainingMillis ?: 0L).coerceAtLeast(0L)
                    val days = TimeUnit.MILLISECONDS.toDays(leftMs)
                    val hours = TimeUnit.MILLISECONDS.toHours(leftMs) % 24L
                    val minutes = TimeUnit.MILLISECONDS.toMinutes(leftMs) % 60L
                    val dateLabel = state.expiryDateCompact?.let { Ed25519LicenseVerifier.formatDisplayDate(it) }
                    when {
                        days >= 1L && dateLabel != null ->
                            "مفعّل حتى $dateLabel • متبقي $days يوم"
                        days >= 1L ->
                            "مفعّل • متبقي $days يوم"
                        dateLabel != null ->
                            "مفعّل حتى $dateLabel • متبقي $hours ساعة و$minutes دقيقة"
                        else ->
                            "مفعّل • متبقي $hours ساعة و$minutes دقيقة"
                    }
                }
            }
            is LicenseState.Expired ->
                "منتهي الصلاحية (${Ed25519LicenseVerifier.formatDisplayDate(state.expiryDateCompact)})"
            is LicenseState.ClockTampered ->
                "يرجى ضبط تاريخ ووقت الجهاز"
            is LicenseState.DeviceMismatch ->
                "الترخيص غير مطابق لهذا الجهاز"
            is LicenseState.Unlicensed ->
                "غير مفعّل"
        }
    }

    private fun purgeLegacyKeysIfPresent(prefs: android.content.SharedPreferences) {
        val hasLegacy = LEGACY_KEYS.any { prefs.contains(it) }
        if (hasLegacy) {
            val editor = prefs.edit()
            LEGACY_KEYS.forEach { editor.remove(it) }
            editor.commit()
        }
    }
}
