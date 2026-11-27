# KAREN AI

KAREN is an Android-first personal AI assistant focused on hands-free voice interaction, camera-based hand gestures, and accessibility-powered phone controls.

## Project status

This repository is being initialized. The first milestone is a native Android foundation with a clear permission flow and an accessibility service for user-approved device actions.

## Planned capabilities

- Tamil, Tanglish, and English voice commands
- User-controlled camera hand-gesture mode
- Custom gesture teaching and saved gesture mappings
- Accessibility-assisted navigation, scrolling, and taps where Android permits
- Foreground voice service with a persistent notification when enabled
- Wake phrase support, subject to Android background microphone restrictions
- Voice enrollment as an additional security layer; voice matching is not guaranteed to prevent replay or cloned-voice attacks
- Privacy-first defaults: no camera recording or upload by default

## Platform and safety notes

Android requires explicit user permissions for microphone, camera, notifications, and Accessibility. Some actions and background behaviors vary by Android version, device manufacturer, battery settings, and app lifecycle. KAREN will explain these limits rather than claiming unrestricted control.

## Development phases

1. Native Android app foundation and permission onboarding
2. Accessibility action layer and foreground service
3. Camera hand-tracking and configurable gestures
4. Tamil/English/Tanglish voice command pipeline
5. Wake phrase and optional voice verification
6. Testing, privacy review, and release preparation

No feature should be described as implemented until it has been built and tested.