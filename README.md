# KAREN AI

[![Android build](https://github.com/Uchihashan/Karen-ai-/actions/workflows/android-ci.yml/badge.svg)](https://github.com/Uchihashan/Karen-ai-/actions/workflows/android-ci.yml)

KAREN is a native Android personal-assistant project. It is being developed for Tamil, Tanglish, and English voice commands, front-camera hand gestures, and user-approved phone controls.

## Implemented in the current source

- Native Android app foundation (Kotlin).
- CameraX front-camera pipeline with MediaPipe Hand Landmarker model downloaded on first use.
- Built-in hand-pose recognition: open palm, fist, victory, point, thumbs up/down, and pinch (center-screen tap).
- Editable gesture-to-action mappings stored locally on the phone, including scroll, Back, Home, volume, manual/automatic brightness, media, and center tap.
- User-taught custom static hand poses saved as normalized landmark templates and mapped to an action.
- Optional camera foreground service for phone-wide gestures across other apps, with an ongoing notification and a notification Stop action.
- One-shot voice command input using Android SpeechRecognizer.
- Optional foreground Hello Karen wake-listening service with a persistent microphone notification.
- Tamil/Tanglish/English command phrases for Back, Home, Recent Apps, scroll, volume, media play/pause, answer/end call, installed-app launching, and WhatsApp message drafting with a separate confirmation before sending.
- Android Accessibility service for user-enabled Back, Home, scrolling, and gesture dispatch.
- Background wake commands require a locally enrolled spoken passphrase; it is encrypted at rest with Android Keystore and required to replace/clear once enrolled. This is phrase matching, not speaker/voice biometric verification: someone who knows or replays the phrase may unlock commands.
- Text-to-speech responses.
- Conversational AI chat in Tamil, Tanglish, and English using a separate Render backend; Gemini is primary and OpenAI is fallback.
- A single scrollable dashboard includes AI chat, encrypted app-access-token settings, Gemini/OpenAI connection status, voice, camera, gestures, and screen-share controls.
- User-initiated Android MediaProjection screen sharing with a persistent notification. KAREN captures and uploads a frame only when the user explicitly taps Analyze; frames are not streamed continuously or saved.
- Unmatched one-shot spoken questions are sent to the AI chat when the private app token is configured.
- Recent conversation history is stored locally on the Android device; the backend does not save chat messages.
- The app access token is encrypted with Android Keystore. Provider API keys remain on the backend.
- Camera frames are processed in memory and are not saved by this app. Screen-share frames are compressed in memory and sent to the AI backend only on an explicit Analyze action; the backend does not persist them.

## Important platform and security limits

- The in-app camera preview runs only while KAREN is open. For phone-wide gestures, the user can explicitly start the separate camera foreground service while KAREN is visible; it keeps the front camera active across other apps and displays a persistent notification with a Stop action. Android 14+ requires the camera permission and foreground-service eligibility; force-stop, battery policies, device restrictions, or another app using the camera can interrupt it. Pinch triggers a center-screen tap by default. Custom pose training averages a short burst of frames; matching can still be sensitive to hand orientation, camera angle, and individual hand movement, so test and retrain on-device if needed.
- Hello Karen uses repeated Android SpeechRecognizer sessions in a foreground microphone service, not a dedicated low-power wake-word model. Android shows a persistent notification. Availability, battery use, offline support, language recognition, and background behavior depend on the device and speech provider. The provider may process audio online; do not assume all voice processing is on-device.
- Android may stop background work because of force-stop, battery restrictions, microphone restrictions, or manufacturer-specific power management.
- The saved voice passphrase is encrypted at rest with Android Keystore, but it is not biometric voice identification. It can be copied, replayed, or imitated by a cloned voice. Do not use it as the only protection for sensitive actions.
- Phone-wide Back, Home, and scrolling require the user to explicitly enable KAREN under Android Accessibility settings. Android may restrict actions in some apps and secure screens.
- Speech recognition for Tamil (Sri Lanka), Tamil (India), and Tanglish depends on the installed recognition provider and language packs.
- The AI backend uses a private app token and per-IP rate limit. The token is not a provider API key; Gemini/OpenAI provider credentials remain server-side and are never entered into or packaged with the Android app. A public Android APK can still be reverse-engineered, so the app token is a practical access gate rather than strong user identity authentication.
- This repository has not yet been validated on a physical device. A successful CI build is required before calling the APK release-ready.

## Build

A GitHub Actions workflow runs Gradle assembleDebug on pushes and pull requests and publishes the debug APK as a workflow artifact when the build succeeds.

- Local device commands continue to use Android SpeechRecognizer plus phrase matching. Conversational chat is handled by the KAREN AI Brain backend.

## Planned next work

1. Run CI and resolve compile/runtime issues.
2. Test on real Android devices, including the user's TECNO phone.
3. Improve custom-pose stability with multi-sample training, calibration, and dynamic gesture sequences.
4. Improve wake-word reliability, language fallback, and battery behavior.
5. Configure Gemini/OpenAI API keys and the private app token in the Render environment, then verify provider fallback.
6. Test AI chat and voice chat on the user's TECNO phone; add stronger account-level authentication before broad public distribution.
7. Test screen sharing and provider fallback on the user's TECNO phone; complete release signing.
