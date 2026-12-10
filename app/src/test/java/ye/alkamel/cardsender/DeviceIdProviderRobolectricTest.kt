package ye.alkamel.cardsender

import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ye.alkamel.cardsender.licensing.DeviceIdProvider
import ye.alkamel.cardsender.licensing.LicenseActivationResult
import ye.alkamel.cardsender.licensing.OfflineLicenseManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DeviceIdProviderRobolectricTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(StorageConstants.PREF_LICENSE, Context.MODE_PRIVATE)
            .edit().clear().commit()
        DeviceIdProvider.widevineIdOverrideForTesting = null
        OfflineLicenseManager.verificationPublicKeyOverride = null
    }

    @After
    fun tearDown() {
        DeviceIdProvider.widevineIdOverrideForTesting = null
        OfflineLicenseManager.verificationPublicKeyOverride = null
    }

    @Test
    fun `Device ID stays identical across simulated uninstall and reinstall with same ANDROID_ID`() {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "A9B8C7D6E5F40123")

        val testKeyPair = Ed25519LicenseTestHelper.generateEphemeralKeyPair()
        OfflineLicenseManager.verificationPublicKeyOverride = testKeyPair.publicKeyBytes

        val firstInstallDeviceId = DeviceIdProvider.getDeviceId(context)
        assertTrue(
            "Device ID must match XXXX-XXXX-XXXX-XXXX format: $firstInstallDeviceId",
            firstInstallDeviceId.matches(Regex("^[0-9A-F]{4}(-[0-9A-F]{4}){3}$"))
        )

        // Verify Device ID is persisted locally in SharedPreferences
        val prefs = context.getSharedPreferences(StorageConstants.PREF_LICENSE, Context.MODE_PRIVATE)
        assertEquals(firstInstallDeviceId, prefs.getString(DeviceIdProvider.KEY_PERSISTED_DEVICE_ID, null))

        // Activate using Ed25519 license bound to firstInstallDeviceId
        val lifetimeCode = Ed25519LicenseTestHelper.signLifetime(testKeyPair, firstInstallDeviceId)
        assertTrue(OfflineLicenseManager.activate(context, lifetimeCode) is LicenseActivationResult.Success)
        assertTrue(OfflineLicenseManager.isLicensed(context))

        // Simulate complete uninstall + reinstall (all app SharedPreferences wiped while device ANDROID_ID remains)
        prefs.edit().clear().commit()
        assertFalse(prefs.contains(DeviceIdProvider.KEY_PERSISTED_DEVICE_ID))

        val afterReinstallDeviceId = DeviceIdProvider.getDeviceId(context)
        assertEquals(
            "Device ID must remain strictly identical after uninstall and reinstall",
            firstInstallDeviceId,
            afterReinstallDeviceId
        )

        // Previously issued Ed25519 activation code still activates seamlessly after reinstall
        assertTrue(OfflineLicenseManager.activate(context, lifetimeCode) is LicenseActivationResult.Success)
        assertTrue(OfflineLicenseManager.isLicensed(context))
    }

    @Test
    fun `Device ID deterministic fallback never changes randomly after reinstall when ANDROID_ID is missing or invalid`() {
        DeviceIdProvider.widevineIdOverrideForTesting = { "0123456789ABCDEF0123456789ABCDEF" }

        val badValues = listOf("", "9774d56d682e549c", "0000000000000000", "unknown")
        val prefs = context.getSharedPreferences(StorageConstants.PREF_LICENSE, Context.MODE_PRIVATE)

        var referenceFallbackId: String? = null
        for (badAndroidId in badValues) {
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, badAndroidId)
            // Wipe SharedPreferences before every run to simulate fresh reinstall
            prefs.edit().clear().commit()

            val idBefore = DeviceIdProvider.getDeviceId(context)
            assertTrue(idBefore.matches(Regex("^[0-9A-F]{4}(-[0-9A-F]{4}){3}$")))

            // Simulate another uninstall/reinstall
            prefs.edit().clear().commit()
            val idAfter = DeviceIdProvider.getDeviceId(context)
            assertEquals("Deterministic fallback must never change randomly across reinstalls", idBefore, idAfter)

            if (referenceFallbackId == null) {
                referenceFallbackId = idBefore
            } else {
                assertEquals("All invalid ANDROID_ID inputs should resolve to the same deterministic hardware ID", referenceFallbackId, idBefore)
            }
        }
    }

    @Test
    fun `deriveFromSeed format normalization and cross-device uniqueness remain stable`() {
        val id1 = DeviceIdProvider.deriveFromSeed(
            hardwareSeed = "a1b2c3d4e5f67890",
            brand = "SAMSUNG",
            model = "SM-A546E",
            manufacturer = "SAMSUNG"
        )
        val id1SameCaseInsensitive = DeviceIdProvider.deriveFromSeed(
            hardwareSeed = "  A1B2C3D4E5F67890  ",
            brand = "SAMSUNG",
            model = "SM-A546E",
            manufacturer = "SAMSUNG"
        )
        val id2DifferentDevice = DeviceIdProvider.deriveFromSeed(
            hardwareSeed = "FFFF111122223333",
            brand = "SAMSUNG",
            model = "SM-A546E",
            manufacturer = "SAMSUNG"
        )

        assertTrue(id1.matches(Regex("^[0-9A-F]{4}(-[0-9A-F]{4}){3}$")))
        assertEquals(id1, id1SameCaseInsensitive)
        assertNotEquals(id1, id2DifferentDevice)
        assertEquals(id1.replace("-", ""), DeviceIdProvider.normalizeCompact("  ${id1.lowercase()}  "))
        assertEquals(id1, DeviceIdProvider.formatDeviceId(id1.replace("-", "")))
    }

    @Test
    fun `legacy random fallback seed is purged and replaced by stable ANDROID_ID derivation`() {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "1122334455667788")
        val prefs = context.getSharedPreferences(StorageConstants.PREF_LICENSE, Context.MODE_PRIVATE)
        prefs.edit()
            .putString("v2_fallback_device_seed", "LEGACY-RANDOM-UUID-1234")
            .putString(DeviceIdProvider.KEY_PERSISTED_DEVICE_ID, "AAAA-BBBB-CCCC-DDDD")
            .commit()

        val migratedId = DeviceIdProvider.getDeviceId(context)
        assertNotEquals("AAAA-BBBB-CCCC-DDDD", migratedId)
        assertFalse("Legacy random seed must be removed", prefs.contains("v2_fallback_device_seed"))

        // Full wipe (uninstall + reinstall) must yield exact same migratedId regardless of BuildConfig.VERSION_CODE
        assertTrue(BuildConfig.VERSION_CODE >= 100)
        prefs.edit().clear().commit()
        val afterReinstallId = DeviceIdProvider.getDeviceId(context)
        assertEquals(migratedId, afterReinstallId)
    }
}
