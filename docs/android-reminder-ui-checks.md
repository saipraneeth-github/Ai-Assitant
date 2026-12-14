# Reminder and Assistant checks

Use synthetic data in a disposable installation. Keep the personal installation and speech models intact.

## Reminder behavior

1. Create a reminder for today and one for tomorrow. Ask “Delete all reminders for tomorrow.” Verify that the preview includes only tomorrow's reminder. Say “No” and verify both remain.
2. Ask “Show my pending reminders.” Triggered reminders must stay out of the list. With exactly one result, ask “When is it due?” Change chats and repeat the question. It must not resolve against the previous chat.
3. With a single triggered reminder, ask “Show fired reminders”, then “When did it fire?” An older record can have only a scheduled time. A new record can also report when the receiver ran. Neither establishes that the notification was seen or speech was heard.
4. In Memory → Reminders, cancel a single deletion. Open Delete all and cancel again. Both operations should preserve the list.
5. Run the migration test with its disposable database. Check preservation of old rows, duplicate trigger rejection, stale deletion rejection and reset on postponement.

## Assistant and tools

1. Open Assistant. Check that the shortcut row fits, More expands it, and Less collapses it. Check that hiding quick actions leaves the microphone and text field available.
2. Open Memory. Check that Chats opens first, with Reminders, Activity and Saved facts in that order. Open Tools → Engine, return to Tools and open IR Lab. Verify navigation back to Assistant. Open Settings and return to the previous screen.
3. With recognition unavailable, verify that the latest local error shows Try again and Voice settings. Neither button should run a previous command. Editing or awaiting approval must hide retry.
4. Save two routines with different Telugu names. Edit one and verify that the other retains its steps. Use the fake IR hardware test for partial failures. No appliance transmission is required.

## Automated checks

Run the debug build, JVM tests, AndroidTest build and lint. For a dedicated preview installation, select the migration, DAO, production navigation and quick-action tests. The quick-action test restores the original preference.

## Phone verification, 12 December 2026

The iQOO ran an isolated debug copy labelled Jarvis Preview with application ID `com.example.myassistant.review089`. Its installed SHA-256 matched `4c1fafdcc322c31bf55865c6b87894416490409759e79cc8cb87a0e378aad162`. The original package's installed SHA-256 remained `569368bdfa172f9acbae8e56ae0ece273f570a8092f87eb3de215df98d037f27`. The preview has separate storage. No personal data or models were copied.

All seven tests passed across MigrationTest, DaoTest, LookupSettingsUiPhoneTest and QuickActionsUiPhoneTest. The migration runs the v1 → v2 → v3 sequence against seeded rows. The navigation check asserts Chats is selected before interacting with the Memory tabs. The selected tab can be non-clickable. Back returns from Engine to Tools. The ordering and expanded shortcuts were also checked visually.

The phone checks did not trigger personal reminders, use a live microphone, transmit IR signals or upgrade the owner's database. Room v3 adds nullable `triggeredAt` and `notificationRequested` fields. A notification request does not verify delivery or acknowledgement. Do not downgrade a migrated database with a v2 APK.

## Implementation map

Production files under `app/src/main/java/com/example/myassistant/`

- `AppContainer.kt`, `skills/ReminderStatusSkill.kt`, `data/ReminderEntity.kt`, `data/AppDatabase.kt`, `service/ReminderReceiver.kt`
- `data/CustomRoutineStore.kt`, `ir/IrMacroStore.kt`, `skills/IrSkill.kt`
- `ui/AssistantScreen.kt`, `ui/AssistantHistoryTab.kt`, `ui/AssistantTools.kt`, `ui/AssistantViewModel.kt`

The exported schema is in `app/schemas/com.example.myassistant.data.AppDatabase/3.json`. JVM tests and doubles under `app/src/test/java/com/example/myassistant/` cover CustomRoutineStore, IrMacroStore, IrSuite, ReminderDeleteSkill, VoiceIssue, SkillTestDoubles and BriefingAndRoutines. Device test updates under `app/src/androidTest/java/com/example/myassistant/` cover MigrationTest, PersonalSafetyBatchPhoneTest and LookupSettingsUiPhoneTest.
