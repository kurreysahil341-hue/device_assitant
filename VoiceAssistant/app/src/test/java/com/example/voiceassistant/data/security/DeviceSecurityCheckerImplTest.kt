package com.example.voiceassistant.data.security

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.voiceassistant.domain.model.SecurityFlag
import com.example.voiceassistant.domain.repository.SecureStorageRepository
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeviceSecurityCheckerImplTest {

    @Test
    fun `flags unavailable encrypted storage without false tamper alarm in debug tests`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val storage = mockk<SecureStorageRepository> {
            every { isStorageAvailable } returns false
        }

        val checker = DeviceSecurityCheckerImpl(app, app.packageManager, storage)
        val assessment = checker.assess()

        assertFalse(assessment.isSecureStorageAvailable)
        assertTrue(SecurityFlag.SECURE_STORAGE_UNAVAILABLE in assessment.flags)
        assertFalse(assessment.isTamperSuspected)
    }

    @Test
    fun `reports clean storage availability when Keystore storage is available`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val storage = mockk<SecureStorageRepository> {
            every { isStorageAvailable } returns true
        }

        val checker = DeviceSecurityCheckerImpl(app, app.packageManager, storage)
        val assessment = checker.assess()

        assertTrue(assessment.isSecureStorageAvailable)
        assertFalse(SecurityFlag.SECURE_STORAGE_UNAVAILABLE in assessment.flags)
    }
}
