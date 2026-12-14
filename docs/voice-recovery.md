# Voice recovery on iQOO

## Changes

- A microphone permission grant belongs to the turn that asked for it. It may resume that turn once within 45 seconds, including when the spoken permission prompt is still playing. Cancel, denial, expiry and a newer request invalidate the retry. A second denial immediately after a grant leaves the microphone off.
- The Android permission dialog tracks which permission it launched. An unrelated result cannot satisfy a different permission request. Recreating the screen while the system dialog is open should not show the rationale twice.
- Live Voice allows one retry for silence, an unrecognized utterance or a noise tag. A real utterance resets the retry count. Repeated noise stops capture. Short audio buffers used for an interruption are cleared after decoding or when discarded.

## Manual checks

Use a disposable test profile. For the first two checks start with microphone permission off.

1. Tap Talk, allow access while the prompt is speaking and say “What time is it?” after Listening appears. Expect one answer. Repeat with Live Voice and stop it manually.
2. Choose Not now. Wait for idle, type a question, then tap Talk again. The typed reply should remain visible. Wait over 45 seconds before granting access on this attempt. Expect no recording until the next explicit tap.
3. In Live Voice, wait through two empty recordings. Check that the microphone indicator turns off. Tap Talk and ask for the time to check recovery.
4. Stop listening from the notification. Verify the capture ends. Tap Talk again after the microphone releases. If the prior recognizer is still shutting down, wait for it to release and retry.
5. Send a synthetic local question, leave the app while the answer is generating, then return. Check that the answer appears once and that returning alone does not open the mic. A backgrounded process can be suspended by the phone. See the [measured foreground and resume runs](benchmarks.md).

## Test scope

The Android regression uses a simulated permission failure, a suspended speech prompt and a synthetic capture source. It verifies a single restart, duplicate grant handling and release on Stop. It does not operate a live microphone or the Android permission dialog. The separate offline fixture uses generated speech. The backend benchmark exercises text generation only.

## Files

Under `app/src/main/java/com/example/myassistant/`, see `core/Orchestrator.kt` and `ui/PermissionGate.kt`. Coverage lives in `app/src/test/java/com/example/myassistant/core/OrchestratorTest.kt` and `app/src/androidTest/java/com/example/myassistant/voice/VoiceTurnAndroidAcceptanceTest.kt`.
