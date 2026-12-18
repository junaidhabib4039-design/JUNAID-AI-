# JUNAID AI — Native Android Studio Project (Kotlin · Jetpack Compose · API 29+)

Target Device: **Realme 5s (Android 10 / API 29, 4GB RAM)**  
Design Language: **Stonic-inspired deep obsidian & emerald green mobile UI**

## 1. Build & APK Installation Instructions
1. Extract `JunaidAI-Android-Project.zip` and open the `JunaidAI-Android` folder in **Android Studio Ladybug (2024.2+)** or newer.
2. Let Gradle sync using the bundled version catalog (`gradle/libs.versions.toml`).
3. To build an installable **Debug APK**:
   ```bash
   ./gradlew assembleDebug
   ```
   Output APK: `app/build/outputs/apk/debug/app-debug.apk`
4. To build a minified **Release APK**:
   ```bash
   ./gradlew assembleRelease
   ```
   Output APK: `app/build/outputs/apk/release/app-release.apk`
   *(Configure your own release signing keystore in `app/build.gradle.kts` before distributing.)*
5. Install on Realme 5s via USB debugging:
   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

## 1B. Automatic APK Build via GitHub Actions (No PC Needed)
1. Push this repository to GitHub (or use the **GitHub** button in AI Studio).
2. Open your repository on GitHub -> **Actions** tab -> **Build JUNAID AI Android APK** -> wait ~2–3 minutes.
3. Scroll down to **Artifacts** and download **`JunaidAI-debug-apk`**, unzip it on your Android phone, and tap `app-debug.apk` to install.
4. To publish a public download link on GitHub, open **Releases -> Draft a new release**, attach `app-debug.apk` (or signed `app-release.apk`), and click **Publish release**.

## 2. First-Run Setup on Device
- **Gemini API Key**: Open the drawer menu (`☰`) -> **Settings & Privacy** -> enter your personal Gemini API key. It is stored in Android Keystore (`EncryptedSharedPreferences`) and is never overwritten unless you explicitly save a new key.
- **Accessibility Automation (Modules 11–16)**: In **Settings & Privacy**, tap **Accessibility** and enable *JUNAID AI Screen Automation*.
- **Secure Autofill (Module 17)**: Tap **Autofill** in Settings to integrate with the Keystore-backed vault without exposing passwords or OTPs to Gemini.

## 3. Android 10 & 4GB RAM Optimizations
- 220-point Compose `Canvas` particle orb runs smoothly without heavy WebGL overhead.
- Accessibility screen inspection runs on-demand (bounded tree depth 18, max 140 nodes) rather than polling continuously in the background.
- `isMinifyEnabled = true` and `isShrinkResources = true` configured on `release` builds.
- Foreground microphone service (`foregroundServiceType="microphone"`) displays a persistent notification with an instant **Stop** button.

## 4. Verification & Environment Note
- This project's Kotlin/Compose/Gradle source tree was generated and verified structurally; binary APK compilation (`./gradlew assembleDebug`) requires Android Studio / Android SDK + JDK 17 on your build machine because the cloud web preview container does not include Android SDK tools.
