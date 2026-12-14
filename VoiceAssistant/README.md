# Aether Voice — Offline-First Android AI Voice Assistant

A native Android Voice Assistant built with **Kotlin**, **Jetpack Compose**, **Material 3**, **MVVM**, **Hilt**, **Coroutines/StateFlow**, and **GitHub Actions CI/CD**.

## Architecture

- **Presentation (`presentation/`)**: Jetpack Compose Material 3 blue-themed UI (`MainScreen`, `SettingsScreen`), animated microphone button, live `rmsDb` voice waveform, real-time network status banner, permission rationale & settings flow, contact disambiguation sheet, call confirmation dialog, `VoiceAssistantViewModel`, `PermissionViewModel`, and `SettingsViewModel`.
- **Domain (`domain/`)**: Bilingual (English & Hindi) `CommandProcessor`, `ExecuteCommandUseCase`, `NetworkState`, `CommandIntent`, `ContactMatch`, and clean repository interfaces.
- **Data (`data/`)**:
  - `NetworkRepositoryImpl`: Dynamic `ConnectivityManager.registerDefaultNetworkCallback` monitoring (`Wi-Fi`, `Mobile Data`, `NET_CAPABILITY_VALIDATED`, disconnect/reconnect).
  - `OfflineCommandRepositoryImpl` & `SystemAppResolver`: Dynamic `PackageManager` resolution for Phone, Contacts, Messages, Camera, Gallery, Google Maps, YouTube, WhatsApp, Settings, Files, Calculator, Clock, and Browser; `ACTION_CALL` / `ACTION_DIAL` calling; `ACTION_VIEW` & `ACTION_WEB_SEARCH` web intents.
  - `ContactRepositoryImpl`: Local `ContactsContract` search with multi-number and duplicate-name handling (never uploaded to external AI).
  - `OnlineAIRepositoryImpl`: Independent HTTPS backend proxy client with timeouts and error handling (no hardcoded API keys).
  - `SpeechRecognitionManager` & `TextToSpeechManager`: Android `SpeechRecognizer` (`en-IN` / `hi-IN`, `EXTRA_PREFER_OFFLINE` when offline) and `TextToSpeech`.

## Security Hardening

- **R8 / ProGuard Obfuscation & Log Stripping**: Release builds enable `isMinifyEnabled = true`, `isShrinkResources = true`, `isDebuggable = false`, `-repackageclasses 'o'`, and `-assumenosideeffects` to strip `android.util.Log` calls.
- **Root & Tamper Awareness**: `DeviceSecurityCheckerImpl` inspects `FLAG_DEBUGGABLE`, `Debug.isDebuggerConnected()`, APK signing certificates, and common root indicators; tamper suspicion blocks transmitting stored tokens to the AI backend.
- **Encrypted Storage**: `SecureStorageRepositoryImpl` uses `EncryptedSharedPreferences` backed by an Android Keystore `AES256_GCM` `MasterKey` (`androidx.security:security-crypto:1.1.0`) for the AI backend URL and optional Bearer token; `android:allowBackup="false"` prevents backup extraction.
- **Network Security**: `network_security_config.xml` and `android:usesCleartextTraffic="false"` enforce HTTPS-only traffic; `OkHttpClient` uses `ConnectionSpec.MODERN_TLS`, disabled redirects, and strict timeouts.
- **Input & Intent Sanitization**: `InputSanitizer` strips control characters, enforces `https://` URLs, validates `tel:` numbers, strips `FLAG_GRANT_*` URI permissions, and verifies exported targets before launching intents.

## Build & CI/CD

GitHub Actions workflow at `.github/workflows/android.yml` runs on `push` and `pull_request`:
- `./gradlew clean`
- `./gradlew lintDebug`
- `./gradlew testDebugUnitTest`
- `./gradlew assembleDebug`
- `./gradlew assembleRelease` (verifies R8 shrinking and obfuscation)
- Uploads the Debug APK and unit test reports as workflow artifacts.

### Release Signing & Online AI Backend

- Release signing reads `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` from environment variables / GitHub Secrets.
- Configure your secure AI backend proxy URL via the `AI_BACKEND_URL` environment variable at build time or inside the in-app **Settings** screen.
