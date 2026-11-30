# Naruto Mini Pet (Android)

An interactive 2D floating desktop pet, dance studio, and AI companion Android application built with Kotlin and custom Canvas rendering.

## Key Features

### 1. Floating Overlay Pet & Adaptive Controls
- **System Overlay Pet:** Renders an interactive 2D sprite companion over any Android screen with smooth physics, roaming, climbing, falling, and sitting behaviors.
- **Adaptive Radial Wheel:** Single-tap opens a circular radial action wheel around the pet with tap and swipe selection.
- **Smart Edge Capsules:** Automatically adapts into a slim vertical or horizontal edge menu when the pet is positioned near screen borders so controls never clip off-screen.
- **Gesture Support:** Smooth dragging, double-tap quick AI input, and haptic feedback.

### 2. Dance Studio Home Screen
- **Interactive 2D Stage:** Grounded dance stage featuring up to 4 synchronized characters performing music-reactive choreography.
- **15 Playable Skins + Custom ZIP Importer:** Switch characters directly from the Home screen or import custom sprite packs from `.zip` archives.
- **Music-Reactive Animations:** Automatically detects active media playback (YouTube Music, YouTube, Amazon Music, local players) and syncs character dance routines.

### 3. Multi-Provider AI Companion
- **ChatGPT-Style Interface:** Full-screen chat with collapsible conversation sidebar, search, rename/delete history, message retry, copy, and streaming responses.
- **Multi-Provider Support:** Supports NVIDIA NIM, Groq, OpenAI, Google Gemini, and custom OpenAI-compatible endpoints with automatic key-prefix mismatch detection and dynamic model fetching.
- **Floating Quick-Ask:** Double-tap the floating pet to type a question; the pet turns toward the box, performs a thinking animation, and displays the reply in a compact scrollable bubble.
- **Secure Storage:** API keys are stored locally using Android Keystore encryption and are never logged or hardcoded.

### 4. Quick System Controls
- Inline media volume slider and screen brightness control
- Camera flashlight (torch) toggle
- Live CPU & system monitor overlay
- Media playback transport controls

---

## Tech Stack
- **Language:** Kotlin 2.2
- **Target SDK:** Android 16 (API 36), Min SDK 26 (Android 8.0+)
- **Rendering:** Custom Android `Canvas` 2D sprite sheet engine & `WindowManager` overlay service
- **Storage:** Encrypted Android Keystore preferences + local JSON conversation persistence
- **Build System:** Gradle 9.2 (Kotlin DSL)

---

## Download & Installation

### Pre-built APK
Download the latest signed release APK directly from GitHub Releases:
- **[Download app-release.apk (v1.0.0)](https://github.com/naresh728481/Naruto-Mini-Project/releases/download/v1.0.0/app-release.apk)**

> **Note on Assets:** To respect copyright and redistribution rights, third-party character sprite sheets and backgrounds are excluded from this public repository. The public release includes original procedural 2D companion avatars and stage backdrops out of the box, and you can import your own custom sprite packs via **Settings / Skin Gallery -> Add from ZIP**.

### Build from Source

#### Prerequisites
- JDK 17
- Android SDK (API 36)

#### Build Commands
```bash
# Run unit tests (39 tests)
./gradlew testDebugUnitTest

# Build Debug APK
./gradlew assembleDebug

# Build Release APK
./gradlew assembleRelease
```

### Install via ADB
```bash
adb install -r app/build/outputs/apk/release/app-release.apk
```

---

## Permissions Used
- `SYSTEM_ALERT_WINDOW` — Display the floating pet and quick-control menus over other apps.
- `WRITE_SETTINGS` — Adjust screen brightness from the quick controller.
- `FOREGROUND_SERVICE` — Keep the floating pet and music listener active smoothly.
- `INTERNET` — Communicate with user-configured AI provider APIs.
- `CAMERA` — Toggle device flashlight/torch.

---

## License & Disclaimer
The original source code in this repository is licensed under the **MIT License** (see [LICENSE](LICENSE)).

### Intellectual Property Disclaimer
This is an unofficial, non-commercial fan project created for educational and personal software demonstration purposes. All third-party character names, likenesses, and visual assets belong to their respective copyright and trademark owners. No affiliation with or endorsement by any copyright holder is implied.
