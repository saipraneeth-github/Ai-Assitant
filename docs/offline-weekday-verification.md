# Offline weekday answers

## Reproduction and cause

In the December 11, 2026 17:06 phone chat, the saved transcript reads “In 2020, December 11th, what is the day?” The on-device model said Tuesday. When the user included the date and corrected it, the model answered both Tuesday and Friday night. December 11, 2020 was Friday. This is an answer-generation failure on a usable transcript. The saved chat does not establish the original audio for the separate suspected mishearing.

The previous TimeDateSkill handled the present date and time only, and excluded requests containing “in”. The supported route therefore missed the historical date and let the language model guess. A regression test confirmed the exact saved input reached model fallback before the change.

## Change and verification

TimeDateSkill now delegates narrow, explicit English weekday questions to CalendarWeekdayQuery. The matcher requires one complete date and a weekday question or correction, so reminders, events, holidays, and arbitrary dated questions stay on their existing routes. LocalDate validates the Gregorian date and computes its weekday offline. The route asks for the month by name if a numeric date has two possible interpretations, and reports invalid dates without calling the model. The original transcript and explicit correction are tested along with unrelated dates, leap years, different date orders, numeric ambiguity, and unrelated dated requests.

Run from the repository:

~~~powershell
.\.gradle\run-android-build.ps1 --offline --no-daemon :app:testDebugUnitTest --tests '*CalendarWeekdayRoutingTest'
.\.gradle\run-android-build.ps1 --offline --no-daemon :app:testDebugUnitTest :app:assembleDebug
~~~

After installing a fresh debug build, type the original question and another previously unseen date into a new chat with web lookups off. Repeat by microphone and compare the displayed transcript before judging the answer. The phone was disconnected for this patch. This fix does not change speech recognition, infer an omitted date from chat history, or add non-English date grammars.

The debug APK build passed, and the unit suite passed all 685 tests. The update has not been installed or verified on the phone.
