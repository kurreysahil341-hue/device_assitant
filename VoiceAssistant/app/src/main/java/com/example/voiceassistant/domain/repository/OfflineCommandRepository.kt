package com.example.voiceassistant.domain.repository

import android.content.Intent
import com.example.voiceassistant.domain.model.AssistantLanguage
import com.example.voiceassistant.domain.model.CommandExecutionResult
import com.example.voiceassistant.domain.model.CommandIntent
import com.example.voiceassistant.domain.model.NetworkState
import com.example.voiceassistant.domain.model.SystemAppTarget

interface OfflineCommandRepository {
    fun launchSystemApp(
        target: SystemAppTarget?,
        appName: String,
        language: AssistantLanguage
    ): CommandExecutionResult

    fun openCamera(language: AssistantLanguage): CommandExecutionResult

    fun openSettings(language: AssistantLanguage): CommandExecutionResult

    fun openFiles(language: AssistantLanguage): CommandExecutionResult

    fun checkNetworkStatus(
        networkState: NetworkState,
        language: AssistantLanguage
    ): CommandExecutionResult

    fun getTimeDate(language: AssistantLanguage): CommandExecutionResult

    fun buildCallIntent(
        phoneNumber: String,
        useDirectCall: Boolean
    ): Intent

    fun hasCallPhonePermission(): Boolean

    fun executeWebIntent(
        intent: CommandIntent,
        language: AssistantLanguage
    ): CommandExecutionResult

    fun answerIncomingCall(language: AssistantLanguage): CommandExecutionResult

    fun rejectIncomingCall(language: AssistantLanguage): CommandExecutionResult
}
