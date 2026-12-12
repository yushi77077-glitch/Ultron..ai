# Ultron AI — Native Android Always-On Voice Assistant

A native Android (Kotlin) app engineered to run continuously in the background and listen even when the screen is locked, using:
- **Android 14+ Foreground Service (`FOREGROUND_SERVICE_TYPE_MICROPHONE`)**
- **Partial WakeLock (`PARTIAL_WAKE_LOCK`)** to keep the listening loop alive when the screen turns off
- **Gemini 2.5 Flash Brain** with built-in Long-Term Memory
- **ElevenLabs Voice** + deep-pitched Android TTS fallback routed over `USAGE_ASSISTANT`

## Option 1: Build the APK for Free on Your Phone (No PC Required)
1. Create a free account on **github.com** and tap **New Repository** (name it `ultron-ai`).
2. Extract this ZIP file (using ZArchiver) and upload all files & folders (including `.github/workflows/build-apk.yml`) to your GitHub repo.
3. Open the **Actions** tab in your GitHub repo — the **Build Ultron Android APK** workflow will automatically compile `app-debug.apk` in ~2 minutes.
4. Click the finished workflow run -> scroll down to **Artifacts** -> tap **UltronAI-APK** to download the APK, then install it on your phone.

## Option 2: Build in Android Studio (PC)
1. Extract this ZIP and open the folder in **Android Studio**.
2. Wait for Gradle sync to finish, then click **Build -> Build Bundle(s) / APK(s) -> Build APK(s)**.
3. Transfer `app/build/outputs/apk/debug/app-debug.apk` to your phone and install.

## First-Time Setup on Phone
1. Open **Ultron AI**, paste your free **Gemini API Key** (from `aistudio.google.com`), and tap **SAVE CONFIG**.
2. Tap **LOCK-SCREEN FIX** and allow Ultron to ignore battery optimization (prevents Android from killing the service when locked).
3. Tap **START DAEMON** and allow Microphone + Notification permissions.
4. Lock your screen and talk to Ultron — he will listen and reply aloud.
