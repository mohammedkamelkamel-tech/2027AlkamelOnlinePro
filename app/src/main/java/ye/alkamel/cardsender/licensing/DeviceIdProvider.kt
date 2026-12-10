package ye.alkamel.cardsender.licensing

import android.content.Context
import android.media.MediaDrm
import android.os.Build
import android.provider.Settings
import androidx.annotation.VisibleForTesting
import ye.alkamel.cardsender.StorageConstants
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/**
 * Derives and locally persists a deterministic, device-bound, human-readable
 * 16-character Device ID formatted as `XXXX-XXXX-XXXX-XXXX` locally without
 * requiring network access or dangerous runtime permissions.
 *
 * Stability across uninstall/reinstall:
 * - Primary source: `Settings.Secure.ANDROID_ID` (which stays identical across
 *   uninstall & reinstall on Android 8+ whenever the app uses a permanent
 *   Release Signing Keystore) combined with stable hardware descriptors.
 * - Deterministic fallback (never random): if `ANDROID_ID` is unavailable or
 *   known-invalid, falls back deterministically to Widevine hardware DRM ID
 *   (when present) + immutable `Build` hardware descriptors so the generated
 *   Device ID NEVER changes randomly after uninstall and reinstall.
 * - Persists the derived Device ID + hardware fingerprint hash locally in
 *   `SharedPreferences`, while automatically re-evaluating if copied to a
 *   different physical device (preserving anti-cloning `DeviceMismatch` checks).
 */
object DeviceIdProvider {

    private const val DOMAIN_PREFIX = "ALKAMEL-SALES-DEVICE-V2"
    private const val FALLBACK_SEED_PREFIX = "HW-FALLBACK-V1"
    private const val KEY_LEGACY_RANDOM_FALLBACK_SEED = "v2_fallback_device_seed"
    internal const val KEY_PERSISTED_DEVICE_ID = "v3_persisted_device_id"
    internal const val KEY_PERSISTED_SOURCE_HASH = "v3_persisted_device_source_hash"
    private const val KNOWN_BAD_ANDROID_ID = "9774D56D682E549C"
    private val HEX_16_REGEX = Regex("^[0-9A-F]{16}$")

    // Standard Widevine DRM scheme UUID (hardware-backed per-device ID, zero permissions required)
    private val WIDEVINE_UUID = UUID(-0x121074568629b532L, -0x5c37d8232ae2de13L)

    /**
     * Test hook to supply a deterministic Widevine ID in JVM/Robolectric unit tests.
     */
    @VisibleForTesting
    internal var widevineIdOverrideForTesting: (() -> String?)? = null

    private val prefsLock = Any()

    /**
     * Returns the stable formatted Device ID (`XXXX-XXXX-XXXX-XXXX`) for this device
     * and persists it locally in [StorageConstants.PREF_LICENSE].
     *
     * Lock-free around Android IPC (`Settings.Secure`, `MediaDrm`) to prevent any
     * lock-ordering deadlock during cold Application startup or background broadcasts,
     * and Direct-Boot-safe when credential-encrypted storage is temporarily locked.
     */
    fun getDeviceId(context: Context): String {
        val app = context.applicationContext
        val rawAndroidId = runCatching {
            Settings.Secure.getString(app.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull()?.trim().orEmpty()

        val brand = Build.BRAND.orEmpty().trim().uppercase(Locale.US)
        val model = Build.MODEL.orEmpty().trim().uppercase(Locale.US)
        val manufacturer = Build.MANUFACTURER.orEmpty().trim().uppercase(Locale.US)

        val hardwareSeed = if (isUsableAndroidId(rawAndroidId)) {
            rawAndroidId.uppercase(Locale.US)
        } else {
            buildDeterministicFallbackSeed(
                manufacturer = manufacturer,
                brand = brand,
                model = model
            )
        }

        val computedDeviceId = deriveFromSeed(
            hardwareSeed = hardwareSeed,
            brand = brand,
            model = model,
            manufacturer = manufacturer
        )
        val sourceHash = sha256Hex("$DOMAIN_PREFIX|$hardwareSeed|$manufacturer|$brand|$model")

        synchronized(prefsLock) {
            val prefs = runCatching {
                app.getSharedPreferences(StorageConstants.PREF_LICENSE, Context.MODE_PRIVATE)
            }.getOrNull() ?: return computedDeviceId

            val persistedId = prefs.getString(KEY_PERSISTED_DEVICE_ID, null)
            val persistedHash = prefs.getString(KEY_PERSISTED_SOURCE_HASH, null)
            val hasLegacyRandomSeed = prefs.contains(KEY_LEGACY_RANDOM_FALLBACK_SEED)

            if (persistedHash == sourceHash &&
                persistedId != null &&
                normalizeCompact(persistedId) != null &&
                !hasLegacyRandomSeed
            ) {
                return formatDeviceId(persistedId)
            }

            runCatching {
                prefs.edit()
                    .remove(KEY_LEGACY_RANDOM_FALLBACK_SEED)
                    .putString(KEY_PERSISTED_DEVICE_ID, computedDeviceId)
                    .putString(KEY_PERSISTED_SOURCE_HASH, sourceHash)
                    .commit()
            }
        }

        return computedDeviceId
    }

    /**
     * Pure deterministic derivation function exposed for unit testing across
     * distinct virtual devices.
     */
    fun deriveFromSeed(
        hardwareSeed: String,
        brand: String = "",
        model: String = "",
        manufacturer: String = ""
    ): String {
        val material = "$DOMAIN_PREFIX|${hardwareSeed.trim().uppercase(Locale.US)}|$manufacturer|$brand|$model"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(material.toByteArray(Charsets.UTF_8))
        val compactHex = digest.take(8).joinToString("") { "%02X".format(Locale.US, it) }
        return formatDeviceId(compactHex)
    }

    /**
     * Normalizes a Device ID string by removing whitespace/hyphens and uppercasing.
     * Returns null if it does not represent a valid 16-hex-character Device ID.
     */
    fun normalizeCompact(rawDeviceId: String): String? {
        val cleaned = rawDeviceId
            .trim()
            .uppercase(Locale.US)
            .replace(Regex("[\\s\\-–—_]+"), "")
        return if (HEX_16_REGEX.matches(cleaned)) cleaned else null
    }

    /**
     * Formats a 16-character hex Device ID into `XXXX-XXXX-XXXX-XXXX`.
     */
    fun formatDeviceId(rawOrCompact: String): String {
        val compact = normalizeCompact(rawOrCompact)
            ?: rawOrCompact.trim().uppercase(Locale.US)
        return if (compact.length == 16 && HEX_16_REGEX.matches(compact)) {
            compact.chunked(4).joinToString("-")
        } else {
            compact
        }
    }

    private fun isUsableAndroidId(value: String): Boolean {
        if (value.length < 4) return false
        val upper = value.uppercase(Locale.US)
        if (upper == "UNKNOWN" || upper == "NULL" || upper == KNOWN_BAD_ANDROID_ID) return false
        if (upper.all { it == '0' }) return false
        return true
    }

    /**
     * Builds a 100% deterministic device-level fallback seed when `ANDROID_ID` is unavailable.
     * Never uses random bytes, so uninstalling and reinstalling the app always reproduces
     * the exact same Device ID on the same physical device.
     */
    private fun buildDeterministicFallbackSeed(
        manufacturer: String,
        brand: String,
        model: String
    ): String {
        val widevineHex = readWidevineDeviceIdHex().orEmpty()
        val device = Build.DEVICE.orEmpty().trim().uppercase(Locale.US)
        val board = Build.BOARD.orEmpty().trim().uppercase(Locale.US)
        val hardware = Build.HARDWARE.orEmpty().trim().uppercase(Locale.US)
        val product = Build.PRODUCT.orEmpty().trim().uppercase(Locale.US)
        val abis = runCatching { Build.SUPPORTED_ABIS.joinToString(",") }
            .getOrDefault("")
            .trim()
            .uppercase(Locale.US)

        val fallbackMaterial = listOf(
            FALLBACK_SEED_PREFIX,
            widevineHex,
            manufacturer,
            brand,
            model,
            device,
            board,
            hardware,
            product,
            abis
        ).joinToString("|")

        return "$FALLBACK_SEED_PREFIX-" + sha256Hex(fallbackMaterial).take(32)
    }

    private fun readWidevineDeviceIdHex(): String? {
        widevineIdOverrideForTesting?.let { overrideProvider ->
            return overrideProvider()?.trim()?.uppercase(Locale.US)?.takeIf { it.isNotEmpty() }
        }
        var drm: MediaDrm? = null
        return try {
            drm = MediaDrm(WIDEVINE_UUID)
            val bytes = drm.getPropertyByteArray(MediaDrm.PROPERTY_DEVICE_UNIQUE_ID)
            if (bytes.isNotEmpty()) {
                bytes.joinToString("") { "%02X".format(Locale.US, it) }
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    drm?.close()
                } else {
                    @Suppress("DEPRECATION")
                    drm?.release()
                }
            }
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02X".format(Locale.US, it) }
    }
}
