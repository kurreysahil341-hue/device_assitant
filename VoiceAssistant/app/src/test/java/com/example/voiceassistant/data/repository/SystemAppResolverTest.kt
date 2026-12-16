package com.example.voiceassistant.data.repository

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import com.example.voiceassistant.domain.model.SystemAppTarget
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SystemAppResolverTest {

    private lateinit var packageManager: PackageManager
    private lateinit var resolver: SystemAppResolver

    @Before
    fun setup() {
        packageManager = mockk(relaxed = true)
        resolver = SystemAppResolver(packageManager)
    }

    @Test
    fun `isResolvable returns true when PackageManager resolves activity and false on NPE or null`() {
        val intent = Intent(Intent.ACTION_DIAL)
        val resolveInfo = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = "com.android.dialer"
                name = "com.android.dialer.DialtactsActivity"
                exported = true
                applicationInfo = ApplicationInfo().apply {
                    packageName = "com.android.dialer"
                }
            }
        }

        every { packageManager.resolveActivity(any<Intent>(), any<Int>()) } returns resolveInfo
        every { packageManager.resolveActivity(any<Intent>(), any<PackageManager.ResolveInfoFlags>()) } returns resolveInfo
        assertTrue(resolver.isResolvable(intent))

        every { packageManager.resolveActivity(any<Intent>(), any<Int>()) } returns null
        every { packageManager.resolveActivity(any<Intent>(), any<PackageManager.ResolveInfoFlags>()) } returns null
        assertFalse(resolver.isResolvable(intent))

        every { packageManager.resolveActivity(any<Intent>(), any<Int>()) } throws NullPointerException("mock pm error")
        every { packageManager.resolveActivity(any<Intent>(), any<PackageManager.ResolveInfoFlags>()) } throws NullPointerException("mock pm error")
        assertFalse(resolver.isResolvable(intent))
    }

    @Test
    fun `resolveAppLaunchIntent falls back cleanly when PackageManager throws or returns null`() {
        every { packageManager.resolveActivity(any<Intent>(), any<Int>()) } returns null
        every { packageManager.resolveActivity(any<Intent>(), any<PackageManager.ResolveInfoFlags>()) } returns null
        every { packageManager.getLaunchIntentForPackage(any()) } returns null
        every { packageManager.queryIntentActivities(any<Intent>(), any<Int>()) } returns emptyList()

        val missing = resolver.resolveAppLaunchIntent(SystemAppTarget.YOUTUBE, "YouTube")
        assertNull(missing)

        val ytLaunch = Intent(Intent.ACTION_MAIN).setPackage("com.google.android.youtube")
        every { packageManager.getLaunchIntentForPackage("com.google.android.youtube") } returns ytLaunch

        val found = resolver.resolveAppLaunchIntent(SystemAppTarget.YOUTUBE, "YouTube")
        assertNotNull(found)
        assertTrue((found!!.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
    }
}
