# KAREN AI — clean rebuild

This branch is a clean-tree Android rebuild. It does not carry forward the old application source tree.

## Architecture
- Kotlin + Jetpack Compose
- Separate destinations for all ten KAREN areas
- Home is reserved for the 3D avatar interaction surface
- Runtime permissions are requested only when a feature is enabled
- Camera, voice, memory, gesture, app-control and offline capabilities are isolated behind feature modules

## Current status
This is the new foundation, not a finished app. The exact previously supplied 3D avatar asset is intentionally not replaced with a different design. Add that original asset at `app/src/main/assets/karen_avatar.glb` when available, then connect the renderer in `AvatarSurface.kt`.

## Build
Open the project in Android Studio with JDK 17 and Android SDK 35.
