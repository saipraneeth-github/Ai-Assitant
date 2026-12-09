# Everyday commands and iQOO 12 checks

Speak naturally and substitute your own names, apps, times, and destinations. Rules handle
recognized device actions, and the installed Gemma model can interpret other phrasing for
supported actions. Say or type one task at a time.

| Task | Example | Phone behavior |
|---|---|---|
| Play music | “Could you play some music?” or “Play some music on Spotify” | Resumes a supported active player or lets a compatible music app choose. Use Settings to set a preferred music app. Streaming is handled by the music app. |
| Control playback | “Pause the music” or “Skip to the next song” | Uses a compatible active player. Grant Notification access for playback controls. |
| Call | “Call [contact]” | Reads back the resolved contact before dialing. If voice gets the name wrong, type it or select the correct contact when prompted. |
| Send carrier SMS | “Send an SMS to [contact] saying I'm outside.” | Reviews the recipient, number ending, and text. Confirm and grant SMS permission. Set a default SMS SIM if prompted. |
| Draft a text | “Text [contact] saying I'm outside.” | Opens Messages with the draft ready. |
| Send a WhatsApp reply | “Reply to [contact] on WhatsApp saying I'm outside.” | Requires an active notification with Reply and Notification access. Nova previews the reply before submitting it. A new message opens the compose field in WhatsApp. |
| Timers and alarms | “Set a three-minute timer” or “Wake me at 7 a.m.” | Opens or schedules through the phone's clock features. |
| Reminders | “Remind me to call the clinic in twenty minutes.” | Saves a reminder using Android scheduling. |
| Shopping | “Add apples to my shopping list” or “What's on my shopping list?” | Changes or reads Nova's on-device list. |
| Navigation | “Navigate home” or “Take me to the nearest pharmacy.” | Hands the destination to a compatible maps app. Live navigation depends on that app. |
| Device controls | “Could you turn on the flashlight?” or “Turn the volume down.” | Controls the phone when Android and the hardware support it. |
| Weather | “What's the weather in Hyderabad?” | Requires an enabled lookup and a network connection. |

Examples informed by [Google's everyday Assistant commands](https://support.google.com/googlehome/answer/7172842?hl=en).

## Verify on the phone

Try “Send a WhatsApp message in practice group saying Meet at seven.” After approving the
draft, select the chat in WhatsApp and review before sending. “Open WhatsApp. Search for
Alex.” uses a matching phone contact or offers to open WhatsApp for a manual search.

Say or type “When I say break time, I mean set a timer for five minutes.” Approve the
correction, then try “break time.” Use “list command corrections” to inspect the saved
phrases and “forget command phrase break time” to remove one. “Show my activity
patterns” summarizes repeated note and reminder activity.

1. Open Settings → Voice settings and check the requested language. Compare the typed and spoken
   form of one contact name. Cancel at the call confirmation. Open **Translate** from the top bar, select the two
   speakers' languages and alternate five turns in airplane mode with Wi-Fi off.
2. In Android Settings choose MyAssistant as the digital assistant. Set the power-button hold
   action to Power menu. Add MyAssistant's **Assistant** tile in Quick Settings or add its
   home-screen widget.
   With the phone unlocked and a headset paired, press the headset voice assistant button and
   check whether Nova opens, greets you, and takes a command through the headset. Repeat with
   the screen locked and test play/pause separately.
3. Open the **Engine** tab → storage section on this phone. Compare Android's total with the app's file breakdown.
   Identical model names in Private and External can each occupy space. Verify copies before
   removing one. A cache-heavy reading calls for checking Android's Clear cache option.
   Clear storage also erases local app data and app-private packs.
   For a debug install with the seven existing local voice packs, rerunning the cached voice
   installer for all seven shares one verified vocoder across languages. The checked bundles
   have six redundant 54.15 MB copies, so this can recover about 325 MB.
4. Use a test recipient for carrier SMS. Deny the first confirmation and check that nothing is
   sent. Retry, approve, and verify receipt. Start “play some music” with no active player and
   verify that a supported app starts playing.

Android's cache and data accounting is documented under [StorageStats](https://developer.android.com/reference/android/app/usage/StorageStats).
WhatsApp documents what its links do under [Click to chat](https://faq.whatsapp.com/5913398998672934/).

## Build for the iQOO 12

On Windows, build the ARM64 APK with `.\gradlew.bat :app:assembleDebug -Parm64Only=true`.
It removes native libraries for the other processor architectures from the APK. For an
existing debug install with cached voice packs, run
`scripts\install-indic-voices.ps1 -Language or,bn,hi,te,ta,kn,en -Cached` with the phone
connected. Sharing the vocoder preserves each language's separate voice settings and models.
