# SA-08 / SA-10 Phone Verification Bug Note

**Date:** 2026-12-18<br>
**Device:** iQOO I2220 (Android 16, API 36)<br>
**Package:** `com.example.myassistant.englishqa` (Jarvis Preview `0.1.0`, `versionCode=1`)<br>
**Build ID (SHA-256 prefix):** `2DC92286` (`2dc922864963bb0b7d3804bf85ee4ba411f60f452e028ab4a5566e7f9003c41b`)<br>
**Tester:** Automated ADB / UIAutomator verification session

---

## Summary

- **Passed:** 26 cases (`J001`, `J002`, `J007`, `J009`, `J010`, `J015`, `J016`, `J059` [denied path], `J073`, `J084`, `J086`, `J088`, `J089` [creation/cancel], `J092` [cancel], `J093` [list], `J094`, `J096` [denied path], `J115` [denied path], `J122`, `J128` [offline path], `J132`, `J142`, `J158`, `J160`, `J161`, `J162`, `J163`, `J165`, `J166`, `J167`, `J178`) — *exact per-case status recorded in `Jarvis-Phone-Tests.xlsx`.*
- **Failed:** 4 cases (`J008`, `J106`, `J133`, `J164`) — see Bugs below.
- **Blocked:** Remaining cases requiring a `litertlm-android:0.18.0`-compatible `.litertlm` model file, live physical voice/mic/headset/IR-TV/second-phone hardware, TalkBack swipe, or 60-minute soak (`J072`–`J083` blocked by model compatibility; physical/peripheral/soak cases marked `Blocked` with exact reason).

---

## Bugs Found (Release Blockers / Action Items)

### BUG-01 · P1 · `J008` — Back button from `Memory` or `Tools` exits app instead of returning to `Assistant`
- **Area:** App navigation (`Memory`, `Tools`)
- **Observed:** Starting on `Assistant`, tapping `Memory` or `Tools` and pressing system Back (`KEYCODE_BACK`) exits Jarvis Preview to the Android launcher (`com.android.launcher3/com.bbk.launcher2.Launcher`) instead of returning to `Assistant`. Pressing Back from `Settings` stays inside `MainActivity`.
- **Expected:** Each route returns to the previous screen (`Assistant`).

### BUG-02 · P1 · `J164` — `"what can you do"` falls through to missing-model error when no LLM is loaded
- **Area:** Everyday tools / Help
- **Observed:** With no local model loaded, typing `"what can you do"` returned `"The local model is unavailable right now. You can still use device commands."` instead of listing available tools/capabilities. (`"hello"` worked and returned `"Hello! Jarvis Preview is ready. What can I help with?"`.)
- **Expected:** Help reflects available tools offline even without a loaded local LLM.

### BUG-03 · P0 · `J106` — Compound list add (`"Add milk and rice to shopping list"`) stores a single combined item
- **Area:** Notes and routines / Lists
- **Observed:** Typing `"Add milk and rice to shopping list"` replied `"Added milk and rice."` and stored `"milk and rice"` as a single item. Subsequent `"Remove milk from shopping list"` failed with `"I couldn't find milk on your shopping list."` Adding `"milk"` and `"rice"` separately worked and allowed `"Remove milk from shopping list"` to succeed.
- **Expected:** `"Add milk and rice..."` adds two separate items (`milk`, `rice`) so individual removal works.

### BUG-04 · P1 · `J133` — `"Summarize clipboard"` reports foreground prompt while app is on screen (and uses `"MyAssistant"` branding)
- **Area:** Writing and Lens / Clipboard
- **Observed:** With Jarvis Preview in the foreground and on screen, typing `"Summarize clipboard"` returned `"Open MyAssistant and keep it on screen to summarize the clipboard."` (instead of an empty-clipboard message or reading the clipboard, and still refers to `"MyAssistant"` instead of `"Jarvis Preview"`).
- **Expected:** Empty clipboard gives a clear empty-clipboard response when the app is in the foreground.

---

## Environment / Blocker Notes (Non-Code)

1. **Local LLM model compatibility (`J072`–`J083`):**<br>
   `/sdcard/Download/gemma-4-E2B-it.litertlm` (2,588,147,712 bytes, dated `2026-11-30`) was staged into app-private `files/models/gemma-4-E2B-it.litertlm` with app UID ownership (`u0_a524`). `LiteRtLlmEngine` (`litertlm-android:0.18.0`) failed to initialize it with:<br>
   `"I couldn't load the model. Check that the file matches the runtime."`<br>
   A `litertlm-android:0.18.0`-compatible `gemma-4-E2B-it.litertlm` bundle is required to run `J072` and `J074`–`J083` (CPU/GPU benchmarks, thermal/memory tests, and LLM-dependent memory/writing tests).
2. **Engine -> Device minor UI label (`J084`):**<br>
   In `Engine -> Device`, the IR emitter status row displays `READY (30-30kHz, 33-33kHz, 36-36kHz, 38-38kHz, 40-40kHz, 56-56kHz)` without a visible row title above/beside it in the accessibility tree.
