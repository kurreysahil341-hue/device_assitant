# Aether Voice — Offline-First Bilingual AI Voice Assistant

This repository contains:

1. **Android App (`/VoiceAssistant`)** — Native Kotlin + Jetpack Compose + Material 3 + Hilt + MVVM offline-first voice assistant (`minSdk 26`, `targetSdk 35`), with GitHub Actions CI/CD in `/.github/workflows/android.yml`.
2. **Web Preview (`/src`)** — React + TypeScript + Vite web port running on port `3000` for browser preview in AI Studio.

## GitHub Actions Android Build Setup

- Push to `main`, `master`, or `develop` (or run **Actions → Android CI → Run workflow** manually) to build `app-debug.apk` and `app-release-unsigned.apk` from `/VoiceAssistant`.
- Optional GitHub Repository Secrets:
  - `AI_BACKEND_URL`: Default HTTPS backend endpoint for Online AI queries.
  - `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (with `KEYSTORE_FILE` if signing release APKs).

## Web Preview Development

```bash
npm install
npm run dev
```
