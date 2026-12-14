# Today, voice and reminder follow-ups

## What changed

- The Talk banner and Live Voice show microphone preparation, listening and recognition separately. The cue is scoped to the current speech coroutine. A real, ungated audio frame or an Android recognition event makes the microphone ready. The UI does not infer readiness from an arbitrary delay.
- The dedicated Telugu command path uses the existing checked local decoder. A retry on the same recording must restore the missing prefix while preserving the recognized suffix. Unresolved prefixes return a no-match result. No new model or provider is required.
- The Today card uses local reminder times for the device's current day. It excludes triggered and out-of-day records and does not expose reminder titles. Briefing and weather use their existing routes. Opening the dashboard does not request a forecast.
- Reminders, routines, media controls and weather responses can attach an optional panel type. Encrypted history preserves the type and tolerates missing or unknown types. Buttons use fixed commands through the normal router. Only the latest answer offers actions while idle with no approval or draft.
- A reminder list can supply up to eight references for the next direct turn. An ordinal follows the visible order. A single match supports “it”. A time without a day keeps the original date. Moving or deleting a referenced reminder requires a separate approval. Changed or missing rows cannot be moved with an old approval. A model proposal cannot introduce a follow-up edit.
- Saving a message returns the committed session list without a second file read, decryption or parse. The encrypted store still rewrites its bounded file on each save. This change does not migrate chat history to a different database.

## Manual checks

Use a disposable profile and synthetic examples.

1. Start a new chat. Check today's date, the number of upcoming reminders and the next time. Check again with one overdue reminder and a triggered reminder. The pending counts exclude the latter.
2. With two pending reminders for tomorrow, type “show pending reminders”, then “move the second one to 6 PM”. Check the original title, date and proposed time. Decline and confirm both rows stayed unchanged. Repeat and approve, then verify the second row only.
3. Ask for the list again and say “cancel it” with two results. Expect clarification. Changing chats must invalidate the previous references.
4. Open Memory. Confirm the order is Chats, Reminders, Activity, Saved facts. Open a saved conversation and verify that a previous result still has its panel label. Type a draft and verify the action buttons disappear.
5. For a separate live speech check with the appropriate language pack, wait until Listening before speaking. Compare ordinary English, short English, Telugu and mixed-language names. Use consented samples and record pass counts without logging speech content.

## Phone verification on 2026-12-12

The isolated Jarvis Preview package on the iQOO passed two consecutive runs of the same 12 tests. These covered Room migration and queries, lookup settings, quick actions, voice turn handling and synthetic transcript correction. The transcript test now waits for its own editor and refreshes the Android accessibility node before comparing text. This keeps both text entry steps and checks that cancel and send preserve the original typed draft.

The new-chat screen showed the local date, greeting, empty reminder summary and all three shortcuts. The personal installation was left intact. These checks do not measure recognition accuracy with a live microphone or exercise external weather, media devices or appliance control.

## Code map

Paths below are relative to `app/src/main/java/com/example/myassistant/`.

- Capture and status use `core/Voice.kt`, `core/Orchestrator.kt`, `voice/AudioCaptureManager.kt`, `voice/SpeechSession.kt`, `voice/AndroidSttEngine.kt`, `voice/IndicSpeechRecognizer.kt`, `ui/LiveVoiceAndLensUi.kt` and `ui/AssistantViewModel.kt`.
- Reminder actions use `AppContainer.kt`, `data/ReminderEntity.kt`, `skills/ReminderStatusSkill.kt`, `skills/PhoneSkillDelegation.kt` and `skills/PolicyEnforcedSkill.kt`.
- Cards and storage use `core/Models.kt`, `ui/TodayCard.kt`, `ui/AssistantScreen.kt`, `ui/ChatTimeline.kt`, `data/ChatHistoryStore.kt` and the reminder, routine, media and weather skills.
