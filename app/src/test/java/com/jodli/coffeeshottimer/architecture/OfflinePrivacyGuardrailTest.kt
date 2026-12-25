package com.jodli.coffeeshottimer.architecture

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies the offline-only privacy invariant against the merged AndroidManifest
 * (including any permissions contributed by transitive dependencies).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflinePrivacyGuardrailTest {

    @Test
    fun `merged manifest never requests INTERNET permission`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        @Suppress("DEPRECATION")
        val packageInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS
        )
        val requestedPermissions = packageInfo.requestedPermissions?.toSet().orEmpty()

        assertTrue(
            "Expected merged manifest to declare app permissions (e.g. VIBRATE), found none",
            Manifest.permission.VIBRATE in requestedPermissions
        )
        assertFalse(
            "App must remain strictly offline: android.permission.INTERNET must never be in the merged manifest " +
                "(found: $requestedPermissions)",
            Manifest.permission.INTERNET in requestedPermissions
        )
    }
}
