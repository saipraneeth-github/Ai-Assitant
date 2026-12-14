# Playback consent on conflicting speech

## Reproduction

The December 11 iQOO microphone test said to find a song in OpenTune Prototype without playing it. The captured final misheard the song, artist, and provider, retained “do not play it,” and appended “You can play it.” The optional English Moonshine decoder returned no text; Whisper Base supplied that final. No player action happened, but the tool classifier and then chat model ran, and chat falsely offered playback of a fabricated song.

A mock-microphone test replayed the exact saved synthetic final through the Orchestrator. Before the change it reached the tool and chat models rather than a deterministic clarification. Separate red tests showed a conflicting utterance could be passed to a pending action, and a locally proposed canonical media command could replace an unrelated request or a search-only request.

## Repair

- Inspect the original utterance for a playback denial and conflicting playback direction before pending actions, learned corrections, semantic matching, or either model pass. If conflicting, clear the pending approval and request a new utterance or transcript edit. Do not search, launch a player, or record the conflicting turn in the live model context.
- An explicit, unambiguous no-play request may pass only to the existing guarded media adapter as a deterministic search-only operation. If it does not independently match, do nothing and ask for the title and app again. Ordinary OpenTune search still offers a separate exact-track confirmation, and explicit pause/stop controls still work.
- Model-proposed media commands now require a matching interpretation of the original utterance. A rewritten intent cannot invent the title or player or turn results-only into playback. The Android intent also independently honors the no-play flag.

Run the focused cases from the project:

~~~powershell
.\.gradle\run-android-build.ps1 --offline --no-daemon :app:testDebugUnitTest --tests '*PlaybackConsentRoutingTest' --tests '*MediaParserTest' --tests '*OpenTunePlaybackFlowTest'
~~~

For the next phone session, submit a contradictory synthetic transcript both with and without an existing play prompt, repeat a normal typed search and a clear no-play search, and compare playback state and the route log. Repeat the acoustic test separately: this change does not improve the speech recognizer, detect words it omitted entirely, fix regular OpenTune's catalog, or establish that all hands-free playback is ready.
## Separate recognition check

Replaying the same fresh synthetic song file directly on the PC, Moonshine Base INT8 still changed the song title, although it kept the artist, player, and no-play wording. The alternate FP32 model preserved the names more closely on this clip but was slower (5.8 s versus 3.7 s including desktop setup) and has not been qualified on the phone. Neither direct replay establishes that the handset capture would be accurate. No recognizer or defaults were swapped for this safeguard.
Verification: existing focused tests and all 697 unit tests passed. Both debug targets built, lint finished with zero errors, and the new APK signature matches the previously installed debug signing certificate. APK SHA-256: A9D6B85271C8DEDAFBB2F6A33EE9D32115623F4EBFB934E60A6C3D3701F232E6. It was not installed or run on the iQOO while the phone was disconnected.

## iQOO on-device retest (December 11)

- Installed the signed debug APK in place and checked the installed APK matched the SHA-256 above. App data and preferences were not cleared or changed.
- Typed the exact prior synthetic final in a fresh chat. The UI returned the local conflicting-playback message, with no proposed action and no playback.
- Fresh typed search-only (Feeling Good by Nina Simone) returned results from OpenTune Prototype without a playback confirmation. Ordinary Teardrop by Massive Attack search and option 1 opened the exact-track confirmation. Entering "Do not play Teardrop. You can play it." dismissed that pending confirmation and returned the local guard message. Neither player entered PLAYING.
- Speaker-to-phone fresh contradictory test ("Find the song Dream a Little Dream of Me in Open Tune Prototype. Do not play it. You can play it.") misheard the title but retained both instructions; the guard asked for a repeat, and both players remained nonplaying.
- Replaying the earlier no-play WAV did not generate a contradiction this time. Moonshine reported a usable final but changed "Sinnerman" to "center man" and "in OpenTune Prototype" to "and open tune prototype." Jarvis selected regular OpenTune, whose external catalog again did not respond. Nothing played. This provider-selection case and acoustic name accuracy are separate from the safeguard and remain unverified/failing for release. No approved playback or online ASR was tested.
