package ye.alkamel.cardsender.licensing

/**
 * Supported offline device-bound license types for «الكامل-مبيعات».
 */
enum class LicenseType {
    LIFETIME,
    EXPIRING
}

/**
 * Granular reason when offline license verification or activation fails.
 */
enum class LicenseFailureReason {
    EMPTY_CODE,
    INVALID_FORMAT,
    INVALID_EXPIRY_DATE,
    INVALID_SIGNATURE_OR_WRONG_DEVICE,
    EXPIRED,
    CLOCK_TAMPERED
}

/**
 * Result of pure cryptographic verification of an offline activation code
 * against a target Device ID and reference timestamp.
 */
sealed class LicenseVerificationResult {
    data class Valid(
        val type: LicenseType,
        val normalizedDeviceId: String,
        val normalizedCode: String,
        val expiryDateCompact: String?,
        val expiryEpochMillis: Long?
    ) : LicenseVerificationResult()

    data class Invalid(
        val reason: LicenseFailureReason,
        val message: String,
        val expiryDateCompact: String? = null,
        val expiryEpochMillis: Long? = null
    ) : LicenseVerificationResult()
}

/**
 * Current evaluated runtime state of the locally persisted device-bound license.
 */
sealed class LicenseState {
    data class Unlicensed(
        val deviceId: String
    ) : LicenseState()

    data class Active(
        val type: LicenseType,
        val deviceId: String,
        val normalizedCode: String,
        val expiryDateCompact: String?,
        val expiryEpochMillis: Long?,
        val activatedAtMillis: Long,
        val remainingMillis: Long?
    ) : LicenseState()

    data class Expired(
        val deviceId: String,
        val expiryDateCompact: String,
        val expiryEpochMillis: Long
    ) : LicenseState()

    data class DeviceMismatch(
        val currentDeviceId: String,
        val storedDeviceId: String
    ) : LicenseState()

    data class ClockTampered(
        val deviceId: String,
        val lastVerifiedAtMillis: Long,
        val currentTimeMillis: Long
    ) : LicenseState()
}

/**
 * Outcome returned when the user submits a license activation code.
 */
sealed class LicenseActivationResult {
    data class Success(val state: LicenseState.Active) : LicenseActivationResult()
    data class Failure(
        val reason: LicenseFailureReason,
        val message: String
    ) : LicenseActivationResult()
}
