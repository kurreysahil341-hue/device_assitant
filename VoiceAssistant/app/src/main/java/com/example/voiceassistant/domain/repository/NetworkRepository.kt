package com.example.voiceassistant.domain.repository

import com.example.voiceassistant.domain.model.NetworkState
import kotlinx.coroutines.flow.StateFlow

interface NetworkRepository {
    val networkState: StateFlow<NetworkState>
    fun startMonitoring()
    fun stopMonitoring()
    fun refreshNetworkState()
}
