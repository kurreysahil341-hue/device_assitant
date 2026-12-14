package com.example.voiceassistant.di

import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import com.example.voiceassistant.data.contacts.ContactRepositoryImpl
import com.example.voiceassistant.data.network.NetworkRepositoryImpl
import com.example.voiceassistant.data.repository.HistoryRepositoryImpl
import com.example.voiceassistant.data.repository.OfflineCommandRepositoryImpl
import com.example.voiceassistant.data.repository.OnlineAIRepositoryImpl
import com.example.voiceassistant.data.repository.SettingsRepositoryImpl
import com.example.voiceassistant.data.security.DeviceSecurityCheckerImpl
import com.example.voiceassistant.data.security.SecureStorageRepositoryImpl
import com.example.voiceassistant.domain.repository.ContactRepository
import com.example.voiceassistant.domain.repository.DeviceSecurityChecker
import com.example.voiceassistant.domain.repository.HistoryRepository
import com.example.voiceassistant.domain.repository.NetworkRepository
import com.example.voiceassistant.domain.repository.OfflineCommandRepository
import com.example.voiceassistant.domain.repository.OnlineAIRepository
import com.example.voiceassistant.domain.repository.SecureStorageRepository
import com.example.voiceassistant.domain.repository.SettingsRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryBindingsModule {

    @Binds
    @Singleton
    abstract fun bindNetworkRepository(impl: NetworkRepositoryImpl): NetworkRepository

    @Binds
    @Singleton
    abstract fun bindContactRepository(impl: ContactRepositoryImpl): ContactRepository

    @Binds
    @Singleton
    abstract fun bindOfflineCommandRepository(
        impl: OfflineCommandRepositoryImpl
    ): OfflineCommandRepository

    @Binds
    @Singleton
    abstract fun bindOnlineAIRepository(impl: OnlineAIRepositoryImpl): OnlineAIRepository

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository

    @Binds
    @Singleton
    abstract fun bindHistoryRepository(impl: HistoryRepositoryImpl): HistoryRepository

    @Binds
    @Singleton
    abstract fun bindSecureStorageRepository(
        impl: SecureStorageRepositoryImpl
    ): SecureStorageRepository

    @Binds
    @Singleton
    abstract fun bindDeviceSecurityChecker(
        impl: DeviceSecurityCheckerImpl
    ): DeviceSecurityChecker
}

@Module
@InstallIn(SingletonComponent::class)
object SystemProvidersModule {

    @Provides
    @Singleton
    fun provideConnectivityManager(@ApplicationContext context: Context): ConnectivityManager {
        return context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    }

    @Provides
    @Singleton
    fun providePackageManager(@ApplicationContext context: Context): PackageManager {
        return context.packageManager
    }

    @Provides
    @Singleton
    fun provideContentResolver(@ApplicationContext context: Context): ContentResolver {
        return context.contentResolver
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        return OkHttpClient.Builder()
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    @Provides
    @Singleton
    fun provideJson(): Json {
        return Json {
            ignoreUnknownKeys = true
            isLenient = true
        }
    }
}
