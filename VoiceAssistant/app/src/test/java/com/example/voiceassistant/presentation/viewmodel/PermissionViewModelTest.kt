package com.example.voiceassistant.presentation.viewmodel

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.voiceassistant.domain.model.AssistantLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PermissionViewModelTest {

    private lateinit var application: Application
    private lateinit var viewModel: PermissionViewModel

    @Before
    fun setup() {
        application = ApplicationProvider.getApplicationContext()
        shadowOf(application).denyPermissions(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE
        )
        viewModel = PermissionViewModel(application)
    }

    @Test
    fun `requestFeaturePermission opens rationale dialog when permission is missing`() {
        viewModel.requestFeaturePermission(Manifest.permission.RECORD_AUDIO, AssistantLanguage.ENGLISH)

        val prompt = viewModel.uiState.value.activePrompt
        assertNotNull(prompt)
        assertEquals(Manifest.permission.RECORD_AUDIO, prompt!!.permission)
        assertFalse(prompt.isPermanentlyDenied)
    }

    @Test
    fun `permanent denial is detected when rationale is false after launching system prompt`() {
        viewModel.markLaunchSystemPrompt(Manifest.permission.CALL_PHONE)
        viewModel.onPermissionResult(
            permission = Manifest.permission.CALL_PHONE,
            granted = false,
            shouldShowRationale = false,
            language = AssistantLanguage.ENGLISH
        )

        assertTrue(Manifest.permission.CALL_PHONE in viewModel.uiState.value.permanentlyDeniedPermissions)
        assertTrue(viewModel.uiState.value.activePrompt!!.isPermanentlyDenied)
    }

    @Test
    fun `granting permission updates snapshot and clears permanent denial`() {
        shadowOf(application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        viewModel.onPermissionResult(
            permission = Manifest.permission.RECORD_AUDIO,
            granted = true,
            shouldShowRationale = false,
            language = AssistantLanguage.ENGLISH
        )

        assertTrue(viewModel.uiState.value.snapshot.recordAudioGranted)
        assertNull(viewModel.uiState.value.activePrompt)
    }
}
