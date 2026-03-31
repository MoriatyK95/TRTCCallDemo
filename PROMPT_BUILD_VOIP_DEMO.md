# Prompt: Build an AtomicXCore VoIP Calling Demo App (iOS & Android)

> Copy everything below this line and paste it into Claude Code along with the file `AtomicXCore_VoIP_Integration_Guide_iOS_Android.docx.txt` attached to this repo.

---

## Task

Build a simple demo app that showcases **1-to-1 audio calling** using the **AtomicXCore SDK**. Build **both an Android (Kotlin/Jetpack Compose) version and an iOS (Swift/SwiftUI) version**. Each app should be a standalone project that can be opened in Android Studio or Xcode respectively.

Use the attached file `@AtomicXCore_VoIP_Integration_Guide_iOS_Android.docx.txt` as the primary API reference. The guide covers the full SDK surface, but **focus only on audio calling** for this demo.

---

## What the app should do

The app has 5 screens, driven by a simple state machine:

```
LOGIN → HOME → OUTGOING (caller) or INCOMING (callee) → IN_CALL → HOME
```

| Screen | Purpose |
|--------|---------|
| **Login** | Text field for User ID, Login button. Authenticates via `LoginStore` + initializes `TUICallEngine`. |
| **Home** | Shows logged-in user. Text field for callee ID, "Audio Call" button, Logout button. Listens for incoming calls. |
| **Outgoing** | Shows "Calling {callee}..." with a Cancel/Hangup button. |
| **Incoming** | Shows "{caller} is calling" with Accept and Reject buttons. |
| **In-Call** | Shows call timer, Mute toggle, Speaker toggle, and End Call button. |

---

## Credentials setup

Create a constants/config file where users paste their **SDKAppID** (Int) and **SDKSecretKey** (String) from `console.trtc.io`. Add clear comments explaining where to get them.

For **local testing only**, generate `UserSig` on the client using HMAC-SHA256 (the standard Tencent algorithm: HMAC the content string, put it in a JSON payload, zlib-compress, base64-encode with `+→* /→- =→_` substitution). Add a big warning that this must move to a backend server for production.

---

## Critical implementation details (lessons learned)

These are non-obvious issues discovered during real testing. **Do not skip any of them.**

### 1. Android: Correct import paths (the guide has errors)

The guide shows `import io.trtc.tuikit.atomicxcore.api.LoginStore` — this is **wrong**. The actual paths are:

| Class | Correct import |
|-------|---------------|
| `LoginStore` | `io.trtc.tuikit.atomicxcore.api.login.LoginStore` |
| `CallStore` | `io.trtc.tuikit.atomicxcore.api.call.CallStore` |
| `CallListener` | `io.trtc.tuikit.atomicxcore.api.call.CallListener` |
| `CallMediaType` | `io.trtc.tuikit.atomicxcore.api.call.CallMediaType` (enum values: `Audio`, `Video`) |
| `CallEndReason` | `io.trtc.tuikit.atomicxcore.api.call.CallEndReason` |
| `CallParams` | `io.trtc.tuikit.atomicxcore.api.call.CallParams` |
| `CompletionHandler` | `io.trtc.tuikit.atomicxcore.api.CompletionHandler` |
| `DeviceStore` | `io.trtc.tuikit.atomicxcore.api.device.DeviceStore` |
| `AudioRoute` | `io.trtc.tuikit.atomicxcore.api.device.AudioRoute` (enum values: `SPEAKERPHONE`, `EARPIECE`) |
| `TUICallEngine` | `com.tencent.cloud.tuikit.engine.call.TUICallEngine` |
| `TUICommonDefine.Callback` | `com.tencent.cloud.tuikit.engine.common.TUICommonDefine` |

### 2. Android: `accept()`, `reject()`, `hangup()`, `logout()` all take `CompletionHandler` — NOT lambdas

The guide shows `CallStore.shared.accept { code, msg -> }` — this is **wrong**. All these methods take a `CompletionHandler` object:

```kotlin
CallStore.shared.accept(object : CompletionHandler {
    override fun onSuccess() { /* ... */ }
    override fun onFailure(code: Int, desc: String) { /* ... */ }
})
```

Same for `reject()`, `hangup()`, and `LoginStore.shared.logout()`.

### 3. Android: `TUICallEngine.init()` must complete BEFORE registering `CallListener`

This is the **most critical** bug. If you register `CallStore.shared.addListener(callListener)` before `TUICallEngine.init()` completes, **incoming calls will silently fail** — `onCallReceived` will never fire on the callee device.

**Correct sequence:**
```
LoginStore.login() → onSuccess →
  TUICallEngine.init() → onSuccess →
    CallStore.shared.addListener(callListener)
    Navigate to Home screen
```

The `TUICallEngine.init()` callback is:
```kotlin
TUICallEngine.createInstance(context).init(
    sdkAppId, userId, userSig,
    object : TUICommonDefine.Callback {
        override fun onSuccess() { /* NOW register listener and navigate */ }
        override fun onError(code: Int, message: String?) { /* handle error */ }
    }
)
```

### 4. Android: `onCallStarted` fires immediately on the caller side

The guide says `onCallStarted` fires when the callee answers. In practice, **it fires immediately when the caller initiates the call**, before the callee has answered.

**Fix:** In `onCallStarted`, only transition to the In-Call screen if the current screen is `INCOMING` (callee side). For the caller, stay on the Outgoing screen until `onCallEnded` fires. Also add a transition to In-Call inside `accept().onSuccess` as a safety net for the callee:

```kotlin
// In CallListener:
override fun onCallStarted(callId: String, mediaType: CallMediaType) {
    if (currentScreen == INCOMING) {
        currentScreen = IN_CALL  // callee accepted
    }
    // Do NOT transition from OUTGOING — caller stays on "Calling..." screen
}

// In acceptCall():
CallStore.shared.accept(object : CompletionHandler {
    override fun onSuccess() {
        currentScreen = IN_CALL  // safety net for callee
    }
})
```

### 5. Android: Request RECORD_AUDIO permission immediately after login

If you wait until the user tries to accept an incoming call to request mic permission, the **system permission dialog will cover the call UI** and the call may time out. Request it right after login succeeds, before any calls happen.

### 6. Android: Pass `CallParams` with `userData` and `timeout`

Pass the caller's userId in `CallParams.userData` so the callee knows who is calling. Set `timeout = 30` for a reasonable ring duration:

```kotlin
val params = CallParams().apply {
    timeout = 30
    userData = currentUserId
}
CallStore.shared.calls(listOf(calleeId), CallMediaType.Audio, params, handler)
```

### 7. Android: Add Tencent Maven repository

The SDK artifacts are hosted on Tencent's Maven mirror. Add this to `settings.gradle.kts`:
```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://mirrors.tencent.com/nexus/repository/maven-public/") }
    }
}
```

### 8. Android: Required dependencies

```kotlin
// app/build.gradle.kts
implementation("io.trtc.uikit:atomicx-core:latest.release")
implementation("com.tencent.imsdk:imsdk-plus:8.9.+")
```

ProGuard rules:
```
-keep class com.tencent.** { *; }
-keep class tencent.** { *; }
-dontwarn com.tencent.**
```

### 9. Android: Required permissions in AndroidManifest.xml

```xml
<uses-permission android:name="android.permission.INTERNET" />
<uses-permission android:name="android.permission.RECORD_AUDIO" />
<uses-permission android:name="android.permission.MODIFY_AUDIO_SETTINGS" />
<uses-permission android:name="android.permission.BLUETOOTH" />
```

---

## iOS-specific notes

For the iOS version, follow the guide's Swift/SwiftUI patterns:

- Use **CocoaPods**: `pod 'AtomicXCore'` (skip `TUIVoIPExtension/CallKit` for the demo)
- Add `NSMicrophoneUsageDescription` to `Info.plist`
- Use `LoginStore.shared.login(sdkAppID:userID:userSig:)` for auth
- After login success, init call engine: `TUICallEngine.createInstance().init(sdkAppID, userId:, userSig:)`
- Use `CallStore.shared.callEventPublisher` (Combine) to subscribe to call events — `onCallReceived`, `onCallStarted`, `onCallEnded`
- Use `CallStore.shared.calls(participantIDs:callMediaType:params:)` to make calls
- Use `CallStore.shared.accept/reject/hangup` for call actions
- Use `DeviceStore.shared.closeLocalMicrophone()` / `openLocalMicrophone()` for mute
- Use `DeviceStore.shared.setAudioRoute(.speaker)` / `.earpiece` for speaker toggle
- Request microphone permission (`AVAudioSession`) early — ideally right after login
- Apply the same `TUICallEngine.init()` ordering fix: wait for init to complete before subscribing to call events
- Generate `UserSig` client-side using the same HMAC-SHA256 algorithm (CommonCrypto or CryptoKit)

---

## Testing instructions to include

Tell the user how to test the app:

1. **Get credentials**: Go to `console.trtc.io` → Create Application (Call product) → copy SDKAppID and SDKSecretKey
2. **Set credentials** in the constants file
3. **Run on two devices** (two emulators, two simulators, or emulator + physical device)
4. **Login** as different users on each device (e.g., `alice` and `bob`)
5. **Make a call** from one device to the other
6. **Accept** on the receiving device
7. **Test controls**: mute, speaker, hangup
8. Both users must have logged in at least once — calling a userId that has never logged in will fail with error `6017: get tinyid by userid failed`

---

## Project structure

### Android
```
app/
  src/main/
    java/com/example/trtccalldemo/
      Constants.kt              — SDKAppID + SDKSecretKey placeholders
      GenerateTestUserSig.kt    — Client-side HMAC-SHA256 UserSig (testing only)
      MainActivity.kt           — Single activity with all 5 Compose screens
    AndroidManifest.xml         — Permissions
  build.gradle.kts              — SDK dependencies
settings.gradle.kts             — Tencent Maven repo
```

### iOS
```
TRTCCallDemo/
  Constants.swift               — SDKAppID + SDKSecretKey placeholders
  GenerateTestUserSig.swift     — Client-side HMAC-SHA256 UserSig (testing only)
  TRTCCallDemoApp.swift         — App entry point
  ContentView.swift             — Main view with state-driven navigation
  CallManager.swift             — Login, call actions, event subscription
Podfile                         — AtomicXCore pod
```

---

## Do NOT include

- Push notifications (skip `timpush`, `fcm`, `TUIVoIPExtension`)
- Video calling (audio only)
- Call history UI
- AI features (noise cancellation, transcription)
- Group calling
- Any backend server — use client-side UserSig for testing only
