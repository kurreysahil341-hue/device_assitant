package com.example.voiceassistant.data.network

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.example.voiceassistant.domain.model.NetworkState
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NetworkRepositoryImplTest {

    @Test
    fun `startMonitoring registers callback and updates StateFlow on network changes`() {
        val connectivityManager = mockk<ConnectivityManager>(relaxed = true)
        val callbackSlot = slot<ConnectivityManager.NetworkCallback>()
        val network = mockk<Network>()

        every { connectivityManager.activeNetwork } returns null
        every { connectivityManager.registerDefaultNetworkCallback(capture(callbackSlot)) } answers {}

        val repository = NetworkRepositoryImpl(connectivityManager)
        assertEquals(NetworkState(), repository.networkState.value)

        repository.startMonitoring()
        verify(exactly = 1) { connectivityManager.registerDefaultNetworkCallback(any()) }

        // Simulate Wi-Fi with validated internet
        val wifiCaps = mockk<NetworkCapabilities> {
            every { hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } returns true
            every { hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } returns true
            every { hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } returns true
            every { hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) } returns false
            every { hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) } returns false
        }
        callbackSlot.captured.onCapabilitiesChanged(network, wifiCaps)

        val wifiState = repository.networkState.value
        assertTrue(wifiState.isConnected)
        assertTrue(wifiState.hasInternet)
        assertTrue(wifiState.isWifi)
        assertFalse(wifiState.isMobileData)

        // Simulate network lost with no active fallback network
        every { connectivityManager.activeNetwork } returns null
        callbackSlot.captured.onLost(network)
        assertTrue(repository.networkState.value.isOffline)

        // Simulate mobile data reconnection
        val cellCaps = mockk<NetworkCapabilities> {
            every { hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) } returns true
            every { hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } returns true
            every { hasTransport(NetworkCapabilities.TRANSPORT_WIFI) } returns false
            every { hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) } returns true
            every { hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) } returns false
        }
        every { connectivityManager.getNetworkCapabilities(network) } returns cellCaps
        callbackSlot.captured.onAvailable(network)

        val cellState = repository.networkState.value
        assertTrue(cellState.hasInternet)
        assertTrue(cellState.isMobileData)
        assertFalse(cellState.isWifi)

        // Clean up
        repository.stopMonitoring()
        verify(exactly = 1) { connectivityManager.unregisterNetworkCallback(callbackSlot.captured) }
    }
}
