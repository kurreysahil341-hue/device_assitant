package com.example.voiceassistant.data.repository

import android.Manifest
import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.CommandExecutionResult
import com.example.voiceassistant.domain.model.CommandIntent
import com.example.voiceassistant.domain.model.SystemAppTarget
import com.example.voiceassistant.domain.model.WebSearchEngine
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OfflineCommandRepositoryImplTest {

    private lateinit var application: Application
    private lateinit var resolver: SystemAppResolver
    private lateinit var repository: OfflineCommandRepositoryImpl

    @Before
    fun setup() {
        application = ApplicationProvider.getApplicationContext()
        resolver = mockk()
        repository = OfflineCommandRepositoryImpl(application, resolver)
    }

    @Test
    fun `buildCallIntent uses ACTION_CALL when CALL_PHONE granted and ACTION_DIAL as fallback`() {
        shadowOf(application).grantPermissions(Manifest.permission.CALL_PHONE)
        val directIntent = repository.buildCallIntent("9876543210", useDirectCall = true)
        assertEquals(Intent.ACTION_CALL, directIntent.action)
        assertEquals("tel:9876543210", directIntent.dataString)

        shadowOf(application).denyPermissions(Manifest.permission.CALL_PHONE)
        val dialFallback = repository.buildCallIntent("9876543210", useDirectCall = true)
        assertEquals(Intent.ACTION_DIAL, dialFallback.action)
        assertEquals("tel:9876543210", dialFallback.dataString)
    }

    @Test
    fun `launchSystemApp returns failure gracefully when target app is not installed`() {
        every { resolver.resolveAppLaunchIntent(SystemAppTarget.WHATSAPP, "WhatsApp") } returns null

        val result = repository.launchSystemApp(
            target = SystemAppTarget.WHATSAPP,
            appName = "WhatsApp",
            language = AssistantLanguage.ENGLISH
        )

        assertTrue(result is CommandExecutionResult.Failure)
    }

    @Test
    fun `executeWebIntent generates ACTION_VIEW for YouTube search and URLs`() {
        every { resolver.isResolvable(any()) } returns true

        val ytResult = repository.executeWebIntent(
            CommandIntent.WebSearch("kotlin coroutines", WebSearchEngine.YOUTUBE),
            AssistantLanguage.ENGLISH
        )
        assertTrue(ytResult is CommandExecutionResult.SpokenResponse)
        val ytIntent = (ytResult as CommandExecutionResult.SpokenResponse).launchIntent!!
        assertEquals(Intent.ACTION_VIEW, ytIntent.action)
        assertTrue(ytIntent.dataString!!.contains("youtube.com/results"))

        val urlResult = repository.executeWebIntent(
            CommandIntent.OpenUrl("https://developer.android.com"),
            AssistantLanguage.ENGLISH
        )
        assertTrue(urlResult is CommandExecutionResult.SpokenResponse)
        val urlIntent = (urlResult as CommandExecutionResult.SpokenResponse).launchIntent!!
        assertEquals(Intent.ACTION_VIEW, urlIntent.action)
        assertEquals("https://developer.android.com", urlIntent.dataString)
    }

    @Test
    fun `executeWebIntent returns Failure safely when no browser resolves intent`() {
        every { resolver.isResolvable(any()) } returns false

        val result = repository.executeWebIntent(
            CommandIntent.WebSearch("android", WebSearchEngine.GOOGLE),
            AssistantLanguage.ENGLISH
        )

        assertTrue(result is CommandExecutionResult.Failure)
    }

    @Test
    fun `getTimeDate returns offline SpokenResponse without network`() {
        val enResult = repository.getTimeDate(AssistantLanguage.ENGLISH)
        val hiResult = repository.getTimeDate(AssistantLanguage.HINDI)

        assertTrue(enResult is CommandExecutionResult.SpokenResponse)
        assertTrue((enResult as CommandExecutionResult.SpokenResponse).isOffline)
        assertTrue(hiResult is CommandExecutionResult.SpokenResponse)
        assertTrue((hiResult as CommandExecutionResult.SpokenResponse).isOffline)
    }
}
