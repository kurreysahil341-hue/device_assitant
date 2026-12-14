package com.example.voiceassistant.data.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import com.example.voiceassistant.BuildConfig
import com.example.voiceassistant.domain.model.SecurityAssessment
import com.example.voiceassistant.domain.model.SecurityFlag
import com.example.voiceassistant.domain.repository.DeviceSecurityChecker
import com.example.voiceassistant.domain.repository.SecureStorageRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DeviceSecurityCheckerImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val packageManager: PackageManager,
    private val secureStorageRepository: SecureStorageRepository
) : DeviceSecurityChecker {

    override fun assess(): SecurityAssessment {
        val flags = mutableSetOf<SecurityFlag>()

        val isDebuggableFlag = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val debuggerAttached = Debug.isDebuggerConnected() || Debug.waitingForDebugger()
        val isTamperedRelease = !BuildConfig.DEBUG && (isDebuggableFlag || debuggerAttached)

        if (debuggerAttached) {
            flags.add(SecurityFlag.DEBUGGER_ATTACHED)
        }
        if (isTamperedRelease) {
            flags.add(SecurityFlag.TAMPER_DEBUGGABLE_RELEASE)
        }

        val rooted = detectRootIndicators()
        if (rooted) {
            flags.add(SecurityFlag.DEVICE_ROOTED)
        }

        val validSignature = hasValidSigningCertificates()
        if (!validSignature) {
            flags.add(SecurityFlag.INVALID_SIGNATURE)
        }

        val secureStorageOk = secureStorageRepository.isStorageAvailable
        if (!secureStorageOk) {
            flags.add(SecurityFlag.SECURE_STORAGE_UNAVAILABLE)
        }

        return SecurityAssessment(
            isDeviceRooted = rooted,
            isDebuggerAttached = debuggerAttached,
            isDebuggableFlagSet = isDebuggableFlag,
            isTamperSuspected = isTamperedRelease || !validSignature,
            isSecureStorageAvailable = secureStorageOk,
            flags = flags
        )
    }

    private fun detectRootIndicators(): Boolean {
        val buildTags = Build.TAGS
        if (!buildTags.isNullOrBlank() && buildTags.contains("test-keys")) {
            return true
        }

        val suPaths = listOf(
            "/system/app/Superuser.apk",
            "/sbin/su",
            "/system/bin/su",
            "/system/xbin/su",
            "/data/local/xbin/su",
            "/data/local/bin/su",
            "/system/sd/xbin/su",
            "/system/bin/failsafe/su",
            "/data/local/su",
            "/su/bin/su"
        )
        if (suPaths.any { path -> runCatching { File(path).exists() }.getOrDefault(false) }) {
            return true
        }

        val rootPackages = listOf(
            "com.topjohnwu.magisk",
            "eu.chainfire.supersu",
            "com.koushikdutta.superuser",
            "com.noshufou.android.su"
        )
        return rootPackages.any { pkg ->
            runCatching {
                packageManager.getPackageInfo(pkg, 0)
                true
            }.getOrDefault(false)
        }
    }

    @Suppress("DEPRECATION")
    private fun hasValidSigningCertificates(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES
                )
                val signingInfo = info.signingInfo ?: return BuildConfig.DEBUG
                val signers = signingInfo.apkContentsSigners
                if (signers.isNullOrEmpty()) BuildConfig.DEBUG else true
            } else {
                val info = packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNATURES
                )
                if (info.signatures.isNullOrEmpty()) BuildConfig.DEBUG else true
            }
        } catch (_: Exception) {
            // In non-packaged unit test contexts, avoid false-positive tamper alarms when package isn't installed
            BuildConfig.DEBUG
        }
    }
}
