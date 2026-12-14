package com.example.voiceassistant.data.repository

import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import com.example.voiceassistant.domain.model.SystemAppTarget
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SystemAppResolver @Inject constructor(
    private val packageManager: PackageManager
) {

    fun resolveAppLaunchIntent(target: SystemAppTarget?, appName: String): Intent? {
        // 1. Try standard Android category / action resolution for known system targets
        if (target != null) {
            resolveBySystemIntent(target)?.let { return it }

            // 2. Try known package launch intents if present on device
            for (pkg in target.knownPackages) {
                packageManager.getLaunchIntentForPackage(pkg)?.let { launchIntent ->
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    return launchIntent
                }
            }
        }

        // 3. Dynamically query all exported launcher activities by app label or alias
        val searchTerms = buildList {
            if (appName.isNotBlank()) add(appName.trim().lowercase())
            target?.aliases?.forEach { add(it.lowercase()) }
        }.distinct()

        return findLauncherIntentByLabel(searchTerms)
    }

    fun resolveCameraIntent(): Intent? {
        val captureIntent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        if (isResolvable(captureIntent)) {
            captureIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return captureIntent
        }
        return resolveAppLaunchIntent(SystemAppTarget.CAMERA, "Camera")
    }

    fun resolveSettingsIntent(): Intent? {
        val settingsIntent = Intent(Settings.ACTION_SETTINGS)
        if (isResolvable(settingsIntent)) {
            settingsIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return settingsIntent
        }
        return resolveAppLaunchIntent(SystemAppTarget.SETTINGS, "Settings")
    }

    fun resolveFilesIntent(): Intent? {
        val docIntent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        if (isResolvable(docIntent)) {
            docIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return docIntent
        }
        return resolveAppLaunchIntent(SystemAppTarget.FILES, "Files")
    }

    private fun resolveBySystemIntent(target: SystemAppTarget): Intent? {
        val candidateIntents: List<Intent> = when (target) {
            SystemAppTarget.PHONE -> listOf(
                Intent(Intent.ACTION_DIAL)
            )
            SystemAppTarget.CONTACTS -> listOf(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CONTACTS)
            )
            SystemAppTarget.MESSAGES -> listOf(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING)
            )
            SystemAppTarget.CAMERA -> listOf(
                Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
                Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            )
            SystemAppTarget.GALLERY -> listOf(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY)
            )
            SystemAppTarget.GOOGLE_MAPS -> listOf(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MAPS)
            )
            SystemAppTarget.SETTINGS -> listOf(
                Intent(Settings.ACTION_SETTINGS)
            )
            SystemAppTarget.FILES -> buildList {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_FILES))
                }
            }
            SystemAppTarget.CALCULATOR -> listOf(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR)
            )
            SystemAppTarget.CLOCK -> listOf(
                Intent(AlarmClock.ACTION_SHOW_ALARMS)
            )
            SystemAppTarget.BROWSER -> listOf(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
            )
            SystemAppTarget.YOUTUBE,
            SystemAppTarget.WHATSAPP -> emptyList()
        }

        for (candidate in candidateIntents) {
            if (isResolvable(candidate)) {
                candidate.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                return candidate
            }
        }
        return null
    }

    private fun findLauncherIntentByLabel(searchTerms: List<String>): Intent? {
        if (searchTerms.isEmpty()) return null
        val mainIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val activities: List<ResolveInfo> = try {
            packageManager.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
        } catch (_: Exception) {
            emptyList()
        }

        var partialMatch: ResolveInfo? = null
        for (info in activities) {
            val activityInfo = info.activityInfo ?: continue
            if (!activityInfo.exported) continue
            val label = info.loadLabel(packageManager).toString().trim().lowercase()
            if (searchTerms.any { term -> label == term }) {
                return buildExplicitLaunchIntent(activityInfo.packageName, activityInfo.name)
            }
            if (partialMatch == null && searchTerms.any { term -> label.contains(term) || term.contains(label) }) {
                partialMatch = info
            }
        }

        return partialMatch?.activityInfo?.let { info ->
            buildExplicitLaunchIntent(info.packageName, info.name)
        }
    }

    private fun buildExplicitLaunchIntent(packageName: String, className: String): Intent {
        return packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } ?: Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setClassName(packageName, className)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun isResolvable(intent: Intent): Boolean {
        return try {
            intent.resolveActivity(packageManager) != null
        } catch (_: Exception) {
            false
        }
    }
}
