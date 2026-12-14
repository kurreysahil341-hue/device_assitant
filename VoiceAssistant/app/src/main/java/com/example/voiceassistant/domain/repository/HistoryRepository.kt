package com.example.voiceassistant.domain.repository

import com.example.voiceassistant.domain.model.VoiceHistoryItem
import kotlinx.coroutines.flow.StateFlow

interface HistoryRepository {
    val history: StateFlow<List<VoiceHistoryItem>>
    fun addEntry(
        query: String,
        response: String,
        isOffline: Boolean,
        isError: Boolean = false
    )
    fun clearHistory()
}
