package com.example.voiceassistant.utils

import android.app.Application
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InputSanitizerTest {

    @Test
    fun `sanitizeCommandText removes control characters and bounds length`() {
        val dirty = "Open\u0000\n\t YouTube   " + "a".repeat(600)
        val clean = InputSanitizer.sanitizeCommandText(dirty)

        assertFalse(clean.contains('\u0000'))
        assertFalse(clean.contains('\n'))
        assertTrue(clean.startsWith("Open YouTube "))
        assertEquals(500, clean.length)
    }

    @Test
    fun `validateHttpsUrl allows only strict https URLs without credentials`() {
        assertEquals(
            "https://api.example.com/v1/chat",
            InputSanitizer.validateHttpsUrl("https://api.example.com/v1/chat")
        )
        assertNull(InputSanitizer.validateHttpsUrl("http://api.example.com/v1/chat"))
        assertNull(InputSanitizer.validateHttpsUrl("https://user:pass@api.example.com/chat"))
        assertNull(InputSanitizer.validateHttpsUrl("javascript:alert(1)"))
    }

    @Test
    fun `validateExternalWebUrl upgrades http to https and blocks dangerous schemes`() {
        assertEquals("https://example.com", InputSanitizer.validateExternalWebUrl("http://example.com"))
        assertEquals("https://wikipedia.org", InputSanitizer.validateExternalWebUrl("wikipedia.org"))
        assertNull(InputSanitizer.validateExternalWebUrl("javascript:alert(1)"))
        assertNull(InputSanitizer.validateExternalWebUrl("file:///etc/passwd"))
        assertNull(InputSanitizer.validateExternalWebUrl("intent://scan/#Intent;end"))
    }

    @Test
    fun `sanitizeAndValidateIntent strips URI grant flags and rejects invalid tel or http intents`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val pm = app.packageManager

        val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:9876543210")).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val resolveInfo = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = "com.android.dialer"
                name = "com.android.dialer.DialtactsActivity"
                exported = true
            }
        }
        shadowOf(pm).addResolveInfoForIntent(dialIntent, resolveInfo)

        assertTrue(InputSanitizer.sanitizeAndValidateIntent(app, dialIntent, pm))
        assertEquals(0, dialIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)

        val unsafeTel = Intent(Intent.ACTION_CALL, Uri.parse("tel:*#06#"))
        assertFalse(InputSanitizer.sanitizeAndValidateIntent(app, unsafeTel, pm))

        val cleartextView = Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com"))
        assertFalse(InputSanitizer.sanitizeAndValidateIntent(app, cleartextView, pm))
    }
}
