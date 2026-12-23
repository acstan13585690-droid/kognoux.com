package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.cloudinary.CloudinaryUploader
import com.example.data.notifications.NotificationHelper
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NotificationAndUploaderRobolectricTest {

    @Test
    fun notificationHelper_createsChannelsAndChecksCallExpiration() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        NotificationHelper.ensureChannels(context)

        val idA = NotificationHelper.notificationIdForCall("call_abc_123")
        val idA2 = NotificationHelper.notificationIdForCall("call_abc_123")
        val idB = NotificationHelper.notificationIdForCall("call_xyz_789")
        assertEquals(idA, idA2)
        assertNotEquals(idA, idB)

        val now = System.currentTimeMillis()
        assertFalse(NotificationHelper.isCallExpired(now - 5_000L))
        assertFalse(NotificationHelper.isCallExpired(0L))
        assertTrue(NotificationHelper.isCallExpired(now - 120_000L))
    }

    @Test
    fun cloudinaryUploader_failsSafelyWithoutFakeSuccessWhenUnconfigured() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val uploader = CloudinaryUploader(context)

        val desc = uploader.missingConfigDescription()
        assertTrue(desc.contains("Cloudflare Worker"))
        assertTrue(desc.contains("BACKEND_BASE_URL"))

        val result = uploader.uploadUri(Uri.parse("content://example/photo.jpg"))
        assertTrue("Unconfigured upload must fail rather than fake success", result.isFailure)
    }
}
