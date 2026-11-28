# KAREN AI v2 — clean rebuild

A fresh Android application tree on branch `karen-v2-clean`. The previous app source and service implementations are not reused.

## Foundation
- Kotlin + Jetpack Compose, Android SDK 35, JDK 17
- Separate navigation destinations for all ten KAREN areas
- Home screen reserved for the original 3D avatar surface
- Dedicated chat screen with local chat history
- Local saved-memory storage with delete controls
- Tap-to-listen Tamil speech recognition and Android text-to-speech replies
- On-device ML Kit face landmarks, smile estimate and eye-openness estimates
- MediaPipe hand landmark pipeline with one-time app-private model download and basic gesture labels
- Permission requests are feature-scoped; app-control actions use Android system intents
- Local keyword replies for basic offline operation
- GitHub Actions Android debug-build workflow

## Not yet complete
- The exact original KAREN 3D model asset has not been located in this repository. The app deliberately does not replace it with a different avatar.
- The 3D renderer, avatar-driven eye/gaze animation, and direct face/hand landmark binding to the avatar remain to be integrated.
- Always-on wake-word detection, cloud AI brain connection, and expanded offline language models remain to be integrated.
- App-control actions are currently limited to safe Android intents; broader controls require explicit Android APIs and user-granted access.

## Build
Open in Android Studio with JDK 17 and Android SDK 35. The GitHub Actions workflow runs `gradle assembleDebug`.
