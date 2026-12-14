package com.example.voiceassistant.data.network

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.example.voiceassistant.domain.model.NetworkState
import com.example.voiceassistant.domain.repository.NetworkRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class NetworkRepositoryImpl @Inject constructor(
    private val connectivityManager: ConnectivityManager
) : NetworkRepository {

    private val _networkState = MutableStateFlow(computeCurrentNetworkState())
    override val networkState: StateFlow<NetworkState> = _networkState.asStateFlow()

    @Volatile
    private var isRegistered = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            updateFromNetwork(network)
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            _networkState.value = mapCapabilities(networkCapabilities)
        }

        override fun onLost(network: Network) {
            _networkState.value = computeCurrentNetworkState()
        }

        override fun onUnavailable() {
            _networkState.value = NetworkState()
        }
    }

    override fun startMonitoring() {
        if (isRegistered) return
        synchronized(this) {
            if (isRegistered) return
            try {
                _networkState.value = computeCurrentNetworkState()
                connectivityManager.registerDefaultNetworkCallback(networkCallback)
                isRegistered = true
            } catch (_: SecurityException) {
                _networkState.value = NetworkState()
            } catch (_: RuntimeException) {
                _networkState.value = NetworkState()
            }
        }
    }

    override fun stopMonitoring() {
        if (!isRegistered) return
        synchronized(this) {
            if (!isRegistered) return
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback)
            } catch (_: IllegalArgumentException) {
                // Callback was already unregistered
            } finally {
                isRegistered = false
            }
        }
    }

    override fun refreshNetworkState() {
        _networkState.value = computeCurrentNetworkState()
    }

    private fun updateFromNetwork(network: Network) {
        val capabilities = connectivityManager.getNetworkCapabilities(network)
        _networkState.value = if (capabilities != null) {
            mapCapabilities(capabilities)
        } else {
            computeCurrentNetworkState()
        }
    }

    private fun computeCurrentNetworkState(): NetworkState {
        return try {
            val activeNetwork = connectivityManager.activeNetwork ?: return NetworkState()
            val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork)
                ?: return NetworkState()
            mapCapabilities(capabilities)
        } catch (_: SecurityException) {
            NetworkState()
        }
    }

    internal fun mapCapabilities(capabilities: NetworkCapabilities): NetworkState {
        val hasInternetCapability =
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val isValidated =
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val isWifi = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val isMobileData = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val isConnected = isWifi || isMobileData ||
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
            hasInternetCapability

        return NetworkState(
            isConnected = isConnected,
            hasInternet = hasInternetCapability && isValidated,
            isWifi = isWifi,
            isMobileData = isMobileData
        )
    }
}
