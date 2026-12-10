package ye.alkamel.cardsender

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ye.alkamel.cardsender.licensing.DeviceIdProvider
import ye.alkamel.cardsender.licensing.Ed25519LicenseVerifier
import ye.alkamel.cardsender.licensing.LicenseFailureReason
import ye.alkamel.cardsender.licensing.LicenseType
import ye.alkamel.cardsender.licensing.LicenseVerificationResult

/**
 * Pure JVM unit tests for Ed25519 Offline Device-Bound Licensing:
 * - Production Public Key verification against an OpenSSL RFC 8032 signed vector
 * - Deterministic Device ID derivation & formatting
 * - LIFETIME Ed25519 code signing & verification
 * - EXPIRING Ed25519 code signing & verification (active, boundary, expired)
 * - Strict rejection of codes signed for another device, another keypair, tampered payload/signature, or legacy formats
 */
class Ed25519LicenseVerifierUnitTest {

    private val testKeyPair = Ed25519LicenseTestHelper.generateEphemeralKeyPair()

    private val deviceA = DeviceIdProvider.deriveFromSeed(
        hardwareSeed = "ANDROID_ID_DEVICE_ALPHA_001",
        brand = "SAMSUNG",
        model = "SM-S918B",
        manufacturer = "SAMSUNG"
    )

    private val deviceB = DeviceIdProvider.deriveFromSeed(
        hardwareSeed = "ANDROID_ID_DEVICE_BETA_002",
        brand = "XIAOMI",
        model = "2311DRK48G",
        manufacturer = "XIAOMI"
    )

    @Test
    fun `embedded production Ed25519 public key verifies OpenSSL-signed vector and rejects wrong device or tampered bytes`() {
        // Pre-signed externally with OpenSSL using the production Ed25519 Private Key (never stored in repo/APK)
        val vectorDeviceId = "1122-3344-5566-7788"
        val vectorCode =
            "AKM3.L.GH3l4a9-Oh7hPbLCCABd7S3aavaYr8JyWjgLPyGFazf3ubjzYPFEdySEF2KsXs3ft-wkienA2QgV_kwVHHq5AQ"

        assertEquals(32, Ed25519LicenseVerifier.PRODUCTION_PUBLIC_KEY_BYTES.size)

        val validResult = Ed25519LicenseVerifier.verifyCode(
            rawCode = vectorCode,
            deviceId = vectorDeviceId
        )
        assertTrue("Production public key must verify OpenSSL Ed25519 signature", validResult is LicenseVerificationResult.Valid)
        val valid = validResult as LicenseVerificationResult.Valid
        assertEquals(LicenseType.LIFETIME, valid.type)
        assertEquals(vectorDeviceId, valid.normalizedDeviceId)

        // Same valid production code MUST be rejected on a different device
        val wrongDevice = Ed25519LicenseVerifier.verifyCode(
            rawCode = vectorCode,
            deviceId = deviceB
        )
        assertEquals(
            LicenseFailureReason.INVALID_SIGNATURE_OR_WRONG_DEVICE,
            (wrongDevice as LicenseVerificationResult.Invalid).reason
        )

        // Tampering a data character in the Base64URL signature MUST fail Ed25519 verification
        val sig = vectorCode.substringAfter("AKM3.L.")
        val flippedMid = if (sig[20] == 'A') 'B' else 'A'
        val tamperedVector = "AKM3.L.${sig.substring(0, 20)}$flippedMid${sig.substring(21)}"
        val tamperedResult = Ed25519LicenseVerifier.verifyCode(
            rawCode = tamperedVector,
            deviceId = vectorDeviceId
        )
        assertEquals(
            LicenseFailureReason.INVALID_SIGNATURE_OR_WRONG_DEVICE,
            (tamperedResult as LicenseVerificationResult.Invalid).reason
        )

        // Non-canonical trailing padding bits (malleable Base64URL encoding) MUST also be rejected
        val nonCanonical = vectorCode.dropLast(1) + if (vectorCode.last() == 'Q') 'R' else 'Q'
        val nonCanonicalResult = Ed25519LicenseVerifier.verifyCode(
            rawCode = nonCanonical,
            deviceId = vectorDeviceId
        )
        assertTrue(nonCanonicalResult is LicenseVerificationResult.Invalid)
    }

    @Test
    fun `embedded production Ed25519 public key verifies standalone JS tool EXPIRING vector before expiry and rejects after expiry or wrong device`() {
        // Signed offline by vendor-tools/alkamel-sales-keygen.html using the matching Ed25519 Private Key
        // (Private key is NEVER stored in the repository or APK)
        val vectorDeviceId = "1122-3344-5566-7788"
        val jsExpiringVector =
            "AKM3.E.20261231.ljCqyVdLwORyPEOdpP1USgyidlNtDEJb3o3aQ3dIYJhsh0JnoTow9qEmtnKJPQXoOm-iFe-E2hDyv7W8IdZvDQ"
        val expiryEndMs = Ed25519LicenseVerifier.parseExpiryEndOfDayUtc("20261231")!!

        // Active before expiry
        val activeRes = Ed25519LicenseVerifier.verifyCode(
            rawCode = jsExpiringVector,
            deviceId = vectorDeviceId,
            nowMillis = expiryEndMs - 86_400_000L
        )
        assertTrue("Production public key must verify JS vendor tool EXPIRING code", activeRes is LicenseVerificationResult.Valid)
        val valid = activeRes as LicenseVerificationResult.Valid
        assertEquals(LicenseType.EXPIRING, valid.type)
        assertEquals("20261231", valid.expiryDateCompact)
        assertEquals(vectorDeviceId, valid.normalizedDeviceId)

        // Expired 1 ms after expiry date end-of-day UTC
        val expiredRes = Ed25519LicenseVerifier.verifyCode(
            rawCode = jsExpiringVector,
            deviceId = vectorDeviceId,
            nowMillis = expiryEndMs + 1L
        )
        assertEquals(
            LicenseFailureReason.EXPIRED,
            (expiredRes as LicenseVerificationResult.Invalid).reason
        )

        // Rejected on any other device
        val wrongDeviceRes = Ed25519LicenseVerifier.verifyCode(
            rawCode = jsExpiringVector,
            deviceId = deviceB,
            nowMillis = expiryEndMs - 86_400_000L
        )
        assertEquals(
            LicenseFailureReason.INVALID_SIGNATURE_OR_WRONG_DEVICE,
            (wrongDeviceRes as LicenseVerificationResult.Invalid).reason
        )
    }

    @Test
    fun `device id derivation is deterministic, formatted, and distinct across devices`() {
        val deviceA2 = DeviceIdProvider.deriveFromSeed(
            hardwareSeed = "android_id_device_alpha_001",
            brand = "SAMSUNG",
            model = "SM-S918B",
            manufacturer = "SAMSUNG"
        )
        assertEquals(deviceA, deviceA2)
        assertNotEquals(deviceA, deviceB)
        assertTrue(deviceA.matches(Regex("^[0-9A-F]{4}(-[0-9A-F]{4}){3}$")))
        assertEquals(deviceA.replace("-", ""), DeviceIdProvider.normalizeCompact("  ${deviceA.lowercase()}  "))
        assertNull(DeviceIdProvider.normalizeCompact("INVALID-DEVICE-ID"))
    }

    @Test
    fun `lifetime Ed25519 code verifies on target device including pasted whitespace and newlines`() {
        val code = Ed25519LicenseTestHelper.signLifetime(testKeyPair, deviceA)
        assertTrue(code.startsWith("AKM3.L."))

        val exact = Ed25519LicenseVerifier.verifyCode(
            rawCode = code,
            deviceId = deviceA,
            publicKeyBytes = testKeyPair.publicKeyBytes
        )
        assertTrue(exact is LicenseVerificationResult.Valid)
        val valid = exact as LicenseVerificationResult.Valid
        assertEquals(LicenseType.LIFETIME, valid.type)
        assertEquals(deviceA, valid.normalizedDeviceId)
        assertEquals(code, valid.normalizedCode)
        assertNull(valid.expiryEpochMillis)

        // Wrapped across lines (e.g. WhatsApp/SMS copy-paste) with lowercase prefix still verifies
        val wrapped = "  akm3.l.${code.substringAfter("AKM3.L.").chunked(24).joinToString("\n  ")}  "
        val resWrapped = Ed25519LicenseVerifier.verifyCode(
            rawCode = wrapped,
            deviceId = deviceA,
            publicKeyBytes = testKeyPair.publicKeyBytes
        )
        assertTrue(resWrapped is LicenseVerificationResult.Valid)
        assertEquals(code, (resWrapped as LicenseVerificationResult.Valid).normalizedCode)
    }

    @Test
    fun `lifetime Ed25519 code for device A is rejected on device B and rejected with wrong keypair`() {
        val codeForA = Ed25519LicenseTestHelper.signLifetime(testKeyPair, deviceA)

        // Wrong device
        val resWrongDevice = Ed25519LicenseVerifier.verifyCode(
            rawCode = codeForA,
            deviceId = deviceB,
            publicKeyBytes = testKeyPair.publicKeyBytes
        )
        assertEquals(
            LicenseFailureReason.INVALID_SIGNATURE_OR_WRONG_DEVICE,
            (resWrongDevice as LicenseVerificationResult.Invalid).reason
        )

        // Code signed by an attacker's Ed25519 keypair is rejected by our public key
        val attackerPair = Ed25519LicenseTestHelper.generateEphemeralKeyPair()
        val forgedCode = Ed25519LicenseTestHelper.signLifetime(attackerPair, deviceA)
        val resForged = Ed25519LicenseVerifier.verifyCode(
            rawCode = forgedCode,
            deviceId = deviceA,
            publicKeyBytes = testKeyPair.publicKeyBytes
        )
        assertEquals(
            LicenseFailureReason.INVALID_SIGNATURE_OR_WRONG_DEVICE,
            (resForged as LicenseVerificationResult.Invalid).reason
        )
    }

    @Test
    fun `expiring Ed25519 code verifies while active, at exact boundary, rejects after expiry and on wrong device`() {
        val expiryDate = "20261231"
        val expiryEndOfDayMs = Ed25519LicenseVerifier.parseExpiryEndOfDayUtc(expiryDate)!!
        val code = Ed25519LicenseTestHelper.signExpiring(testKeyPair, deviceA, expiryDate)
        assertTrue(code.startsWith("AKM3.E.20261231."))

        val tenDaysBefore = expiryEndOfDayMs - (10L * 24L * 60L * 60L * 1000L)
        val activeRes = Ed25519LicenseVerifier.verifyCode(
            rawCode = code,
            deviceId = deviceA,
            nowMillis = tenDaysBefore,
            publicKeyBytes = testKeyPair.publicKeyBytes
        )
        assertTrue(activeRes is LicenseVerificationResult.Valid)
        val valid = activeRes as LicenseVerificationResult.Valid
        assertEquals(LicenseType.EXPIRING, valid.type)
        assertEquals(expiryDate, valid.expiryDateCompact)
        assertEquals(expiryEndOfDayMs, valid.expiryEpochMillis)

        // Exact end-of-day UTC millisecond is still valid
        val boundaryRes = Ed25519LicenseVerifier.verifyCode(
            rawCode = code,
            deviceId = deviceA,
            nowMillis = expiryEndOfDayMs,
            publicKeyBytes = testKeyPair.publicKeyBytes
        )
        assertTrue(boundaryRes is LicenseVerificationResult.Valid)

        // 1 ms past expiry -> EXPIRED
        val expiredRes = Ed25519LicenseVerifier.verifyCode(
            rawCode = code,
            deviceId = deviceA,
            nowMillis = expiryEndOfDayMs + 1L,
            publicKeyBytes = testKeyPair.publicKeyBytes
        )
        assertTrue(expiredRes is LicenseVerificationResult.Invalid)
        val expired = expiredRes as LicenseVerificationResult.Invalid
        assertEquals(LicenseFailureReason.EXPIRED, expired.reason)
        assertEquals(expiryDate, expired.expiryDateCompact)
        assertTrue(expired.message.contains("2026/12/31"))

        // Valid EXPIRING code for device A is rejected on device B
        val wrongDeviceRes = Ed25519LicenseVerifier.verifyCode(
            rawCode = code,
            deviceId = deviceB,
            nowMillis = tenDaysBefore,
            publicKeyBytes = testKeyPair.publicKeyBytes
        )
        assertEquals(
            LicenseFailureReason.INVALID_SIGNATURE_OR_WRONG_DEVICE,
            (wrongDeviceRes as LicenseVerificationResult.Invalid).reason
        )
    }

    @Test
    fun `tampered expiry date, tampered type, modified signature, invalid date, and legacy codes are rejected`() {
        val expCode = Ed25519LicenseTestHelper.signExpiring(testKeyPair, deviceA, "20261231")
        val now = Ed25519LicenseVerifier.parseExpiryEndOfDayUtc("20260601")!!

        // 1. Tamper expiry date 20261231 -> 20991231
        val tamperedDate = expCode.replace("20261231", "20991231")
        val resDate = Ed25519LicenseVerifier.verifyCode(tamperedDate, deviceA, now, testKeyPair.publicKeyBytes)
        assertEquals(LicenseFailureReason.INVALID_SIGNATURE_OR_WRONG_DEVICE, (resDate as LicenseVerificationResult.Invalid).reason)

        // 2. Tamper type EXPIRING -> LIFETIME keeping same Ed25519 signature
        val sigPart = expCode.substringAfter("AKM3.E.20261231.")
        val tamperedType = "AKM3.L.$sigPart"
        val resType = Ed25519LicenseVerifier.verifyCode(tamperedType, deviceA, now, testKeyPair.publicKeyBytes)
        assertEquals(LicenseFailureReason.INVALID_SIGNATURE_OR_WRONG_DEVICE, (resType as LicenseVerificationResult.Invalid).reason)

        // 3. Modify signature character
        val flipped = if (sigPart[10] == 'A') 'B' else 'A'
        val tamperedSig = "AKM3.E.20261231.${sigPart.substring(0, 10)}$flipped${sigPart.substring(11)}"
        val resSig = Ed25519LicenseVerifier.verifyCode(tamperedSig, deviceA, now, testKeyPair.publicKeyBytes)
        assertEquals(LicenseFailureReason.INVALID_SIGNATURE_OR_WRONG_DEVICE, (resSig as LicenseVerificationResult.Invalid).reason)

        // 4. Non-existent calendar date (Feb 30)
        val badDate = "AKM3.E.20260230.$sigPart"
        val resBadDate = Ed25519LicenseVerifier.verifyCode(badDate, deviceA, now, testKeyPair.publicKeyBytes)
        assertEquals(LicenseFailureReason.INVALID_EXPIRY_DATE, (resBadDate as LicenseVerificationResult.Invalid).reason)

        // 5. Legacy v1 (D1/L1) and legacy v2 (HMAC AKM-LIFE) codes are strictly rejected
        val legacyV1 = Ed25519LicenseVerifier.verifyCode("L1-1234567890AB-CDEF12345678", deviceA, now, testKeyPair.publicKeyBytes)
        val legacyV2 = Ed25519LicenseVerifier.verifyCode("AKM-LIFE-1111-2222-3333-4444", deviceA, now, testKeyPair.publicKeyBytes)
        assertEquals(LicenseFailureReason.INVALID_FORMAT, (legacyV1 as LicenseVerificationResult.Invalid).reason)
        assertEquals(LicenseFailureReason.INVALID_FORMAT, (legacyV2 as LicenseVerificationResult.Invalid).reason)

        // 6. Empty input
        val empty = Ed25519LicenseVerifier.verifyCode("   ", deviceA, now, testKeyPair.publicKeyBytes)
        assertEquals(LicenseFailureReason.EMPTY_CODE, (empty as LicenseVerificationResult.Invalid).reason)
        assertNotNull(empty.message)
    }
}
