package com.storybox

import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineManifestInstrumentedTest {

    @Test
    fun applicationUsesStoryBoxAppAndIsOffline() {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("com.storybox", appContext.packageName)
        assertTrue(appContext.applicationContext is StoryBoxApp)

        val packageInfo = appContext.packageManager.getPackageInfo(
            appContext.packageName,
            PackageManager.GET_PERMISSIONS
        )
        val requested = packageInfo.requestedPermissions?.toList().orEmpty()
        assertFalse(
            "离线应用不得声明 INTERNET 权限",
            requested.contains(android.Manifest.permission.INTERNET)
        )
        assertFalse(
            "离线应用不得声明 ACCESS_NETWORK_STATE 权限",
            requested.contains(android.Manifest.permission.ACCESS_NETWORK_STATE)
        )
    }
}
