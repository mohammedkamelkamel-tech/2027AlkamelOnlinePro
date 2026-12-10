package ye.alkamel.cardsender

import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import ye.alkamel.cardsender.licensing.DeviceIdProvider
import ye.alkamel.cardsender.licensing.Ed25519LicenseVerifier
import ye.alkamel.cardsender.licensing.LicenseType
import java.security.SecureRandom

/**
 * Test-only Ed25519 keypair & signing helper (strictly under src/test — never packaged in APK).
 */
internal object Ed25519LicenseTestHelper {

    data class TestKeyPair(
        val privateKey: Ed25519PrivateKeyParameters,
        val publicKeyBytes: ByteArray
    )

    fun generateEphemeralKeyPair(): TestKeyPair {
        val gen = Ed25519KeyPairGenerator()
        gen.init(Ed25519KeyGenerationParameters(SecureRandom()))
        val pair = gen.generateKeyPair()
        val priv = pair.private as Ed25519PrivateKeyParameters
        val pub = pair.public as Ed25519PublicKeyParameters
        return TestKeyPair(privateKey = priv, publicKeyBytes = pub.encoded)
    }

    fun signLifetime(keyPair: TestKeyPair, deviceId: String): String {
        val compactDevice = requireNotNull(DeviceIdProvider.normalizeCompact(deviceId))
        val payload = Ed25519LicenseVerifier.buildCanonicalPayload(
            type = LicenseType.LIFETIME,
            compactDeviceId = compactDevice
        )
        val sigBytes = signPayload(keyPair.privateKey, payload)
        val sigB64u = Ed25519LicenseVerifier.encodeBase64UrlNoPadding(sigBytes)
        return "${Ed25519LicenseVerifier.CODE_PREFIX}.${Ed25519LicenseVerifier.TYPE_TOKEN_LIFETIME}.$sigB64u"
    }

    fun signExpiring(keyPair: TestKeyPair, deviceId: String, expiryDateCompact: String): String {
        val compactDevice = requireNotNull(DeviceIdProvider.normalizeCompact(deviceId))
        requireNotNull(Ed25519LicenseVerifier.parseExpiryEndOfDayUtc(expiryDateCompact))
        val payload = Ed25519LicenseVerifier.buildCanonicalPayload(
            type = LicenseType.EXPIRING,
            compactDeviceId = compactDevice,
            expiryDateCompact = expiryDateCompact
        )
        val sigBytes = signPayload(keyPair.privateKey, payload)
        val sigB64u = Ed25519LicenseVerifier.encodeBase64UrlNoPadding(sigBytes)
        return "${Ed25519LicenseVerifier.CODE_PREFIX}.${Ed25519LicenseVerifier.TYPE_TOKEN_EXPIRING}.$expiryDateCompact.$sigB64u"
    }

    fun signExpiringForDays(
        keyPair: TestKeyPair,
        deviceId: String,
        durationDays: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val targetMs = nowMillis + (durationDays.toLong() * 24L * 60L * 60L * 1000L)
        val dateCompact = Ed25519LicenseVerifier.formatCompactDateUtc(targetMs)
        return signExpiring(keyPair, deviceId, dateCompact)
    }

    private fun signPayload(privateKey: Ed25519PrivateKeyParameters, payload: ByteArray): ByteArray {
        val signer = Ed25519Signer()
        signer.init(true, privateKey)
        signer.update(payload, 0, payload.size)
        return signer.generateSignature()
    }
}
