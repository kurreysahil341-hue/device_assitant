package com.example.voiceassistant.data.repository

import com.example.voiceassistant.domain.model.VoiceHistoryItem
import com.example.voiceassistant.domain.repository.HistoryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class HistoryRepositoryImpl @Inject constructor() : HistoryRepository {

    private val _history = MutableStateFlow<List<VoiceHistoryItem>>(emptyList())
    override val history: StateFlow<List<VoiceHistoryItem>> = _history.asStateFlow()

    override fun addEntry(
        query: String,
        response: String,
        isOffline: Boolean,
        isError: Boolean
    ) {
        val item = VoiceHistoryItem(
            id = UUID.randomUUID().toString(),
            query = query,
            response = response,
            isOffline = isOffline,
            isError = isError
        )
        _history.update { current ->
            (listOf(item) + current).take(50)
        }
    }

    override fun clearHistory() {
        _history.value = emptyList()
    }
}
