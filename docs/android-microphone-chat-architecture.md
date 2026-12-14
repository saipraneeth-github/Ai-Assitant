# Android microphone chat: one recording, explicit speech routing

## Why change it

On the iQOO 12, Whisper Base returned usable-looking text from several mixed Telugu-English turns, but the deterministic parser did not match and the local conversation model gave a generic reply. The exact spoken text was not logged. A text-only reproduction separately found that Telugu-English app opening and song search fell outside the English grammar. Neither finding measures how well an alternate engine recognizes the user's speech.

Before this change, the opt-in single-capture preview excluded non-English locales, and the generic offline model list could fall from an unavailable or blank Indic result to Whisper. Legacy retry branches can start another recording after a failure. Interpreter and other callers use a separate unified path. Production has no configured cloud recognizer. Don't treat an Internet Lookup preference as permission to transmit speech.

## Compatibility decision

| Candidate | Role in Jarvis | Decision |
| --- | --- | --- |
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) and the existing ONNX Runtime | Android-native local recognition and Silero VAD | Keep the current local runtime and 16 kHz mono PCM contract. Do not introduce a competing microphone owner. |
| [AI4Bharat IndicConformer](https://github.com/AI4Bharat/IndicConformerASR) | Selected Indic language, offline | Use the existing Telugu pack for the first comparison. It is a locale-specific route, not a blanket guarantee of mixed-script titles or accents. Confirm the chosen model on-device. |
| [Qwen3-ASR](https://huggingface.co/Qwen/Qwen3-ASR-0.6B#released-models-description-and-download) | Candidate for some other languages | English and Hindi are listed; Telugu and Odia are not. Don't download it for this Telugu-first repair. |
| [Android SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer) | Isolated device-only fallback | Use the explicit on-device recognizer where a language is supported. Never assume the system default is offline; this API is not a continuous-chat engine. A fallback that needs the mic must ask for a fresh utterance, not pretend to replay the old one. |
| [Sarvam Saaras streaming](https://docs.sarvam.ai/api/api-guides-tutorials/speech-to-text/realtime-streaming) | Optional online mixed-language adapter | Its separate realtime endpoint supports manual turn boundaries and mono 16 kHz linear16 PCM, which fits the app's transport boundary. Keep the real provider disconnected until per-turn consent, failure behavior and no-egress tests pass. Do not send user PCM, contacts, context, or keyterms as part of this phase. |

## Pipeline

1. Choose the language and permitted decoder before opening the mic. One owner starts capture, applies VAD and owns one bounded 16 kHz PCM buffer. Off-device recognition is never inferred from internet access.
2. Local preview: one utterance, one owned buffer, deterministic decoder selection. For an explicitly selected Indic preview, use the installed native pack for that language. No silent fallback to an English-biased or generic decoder after recording. Missing pack is handled before capture.
3. Treat partials as display only; publish one final from the active turn. Bound decoding, discard cancelled/late results and zero owned PCM. A blocking native call can't be forcibly interrupted safely; keep ownership until it exits rather than letting a stale result dispatch.
4. Route the transcript separately from recognition. Mixed app-open/music intent must preserve the named app/title; lookup is search-only unless a separate exact confirmation succeeds. Distinguish no usable transcript from no valid command. An ambiguous or unsafe action must never rely on guesswork.
5. Next online phase: bind the existing fake-tested online session to a real provider adapter with a turn-bound consent grant. The provider must get only current post-wake speech, no pre-wake or approval audio; consent revocation stops future sends. A failed opted-in transport must decode the same already-captured PCM locally, not restart the mic. Legacy is still the default until live acceptance.

## What must be measured on the iQOO

- Same mixed Telugu-English input across Whisper Base and the Telugu offline pack. Separate exact English title/artist preservation, Telugu content, command routing, and false dispatch. Include an opening command, a song lookup, non-command chatter, negation and silence. [CoSTA](https://github.com/csalt-research/CoSTA) points to public mixed-speech examples; those are a supplementary corpus, not a mobile model.
- Tap / Live foreground first; log only locale, backend, outcome, and timing. Then explicit spoken no/silence/yes, followed by speaker/TTS overlap and a connected headset. Background/screen-off is separate: [Android restricts starting microphone foreground services from the background](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start).
- No model default changes or online rollout from a synthetic or parser-only pass. Report which phone path, audio source, and speech engine were measured. Do not equate library compatibility to real Telugu-English recognition quality.


## First implementation and verification — December 11, 2026

- Telugu-English typed reproduction: app opening and song search failed before the parser change, in native and Romanized script. After the change, both command categories passed while retaining app/song slots, keeping lookup search-only, and rejecting negative/control phrases. A live turn separately reached the general offline conversation model after Whisper Base reported usable text; exact spoken text was not available.
- The pre-change preview accepted a synthetic final at 16 seconds; the new test fails that candidate and passes the 15-second cooperative deadline. A timeout permits a subsequent turn and wipes the old PCM. The controller still does not forcibly interrupt a blocking native inference call.
- The opt-in selected Indic path requires a compatible installed pack, uses that language on the existing single-capture recorder, and no longer silently substitutes a generic model after a miss. Legacy default, Interpreter, dictation, wake, and confirmation routes were not changed. The existing online adapter remains disabled in the production container.
- Debug and AndroidTest built; the full rerun passed 671 tests in 89 suites and lint reported zero errors (8 warnings, 5 hints). The first run had one unrelated real-clock document-lens timing flake; the rerun passed without changing lens code. On the iQOO the same-signer Debug update preserved app data and both OpenTune packages. Six Android instrumentation checks passed using fake audio frames and read-only settings; the saved preview flag was still false.
- To try the actual local route: Settings > Voice & AI > Voice and language. Select Telugu, Command, and On-device preview. With the phone offline, speak “Settings ఓపెన్ చెయ్యి” and independently note the transcript and whether Settings opens. Compare with an identical Legacy trial under the same conditions. Do not yet claim live mixed Telugu-English accuracy, speaker/headset behavior, or screen-off support.

## Conversation and Stop-to-Talk follow-up

| Reproduce with fake speech results | Before the fix | Intended result |
| --- | --- | --- |
| Ask "Why does ice float?", then "What if the water is salty?" | The question led into the normal dialogue path. The follow-up went through the tool classifier even though it had no tool or personal-device signal. | The follow-up reaches ordinary local dialogue with the previous answer, no reminder content, and no device dispatch. Real tool cues still take precedence. |
| Tap Talk, hold the decoder beyond the deadline, then tap Stop and immediately Talk | The visible state returned to idle; the second Talk silently waited for the stopped job and could start recording later without another tap. | Show a retry message without starting or queueing a recording. Discard the old transcript; allow an explicit new Talk after cleanup. |

The classifier now treats general hypothetical questions as informational when no device or tool cue is present. The Talk and Live Voice controls do not replace a cancelled turn still cleaning up. This does not interrupt native inference or change the on-device speech model.

Run on the project computer: from the repository root, use the existing Windows build environment on D: and run .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug (or its existing local build launcher). The two regressions are in OfflineAnswerTest and PreviewVoiceSttEngineTest. They verify app routing and recovery with synthetic results, not microphone accuracy or Gemma's real answer quality.

On the phone: test both generated Telugu settings clips through the speaker into the phone mic. Separately, play two fresh general questions in sequence and compare the displayed transcripts, spoken replies, and whether the second reply uses the first turn. At least one clear control must pass before interpreting a mixed-language miss. Try Stop and Talk during a slow decode; a stopped attempt must never send a transcript or reopen the mic. Leave genuine mixed-language speech, headset interruption, and screen-off behavior open until measured.

## Unscripted handset test - December 11, 2026

The Windows speaker played freshly synthesized questions into the iQOO I2220 microphone. No text or PCM was fed to the phone as input; older Settings and ice fixtures were not used. These results use a synthetic speaker, not an accent benchmark or an online ASR test.

- English (India), Legacy, Whisper Base: "Why do pine cones close when they get wet?" and "Would that still happen if the water was warm?" appeared word for word in the chat. The follow-up repeated the first Gemma answer verbatim without addressing warm water. The second turn spent about 9.7 seconds between the no-rule match and the local-answer stage. The app sent this no-tool follow-up through its local tool-classification model first, and the dialogue prompt placed earlier assistant text after the current user question.
- Telugu, Command, On-device preview: use **Save changes** before leaving Voice & language; backing out only discards the draft selections. The app captured once using local_voice_preview and decoded with IndicConformer, with no Whisper fallback. Most of the new question about hearing the ocean in sea shells came through, but the English-derived subject was replaced. A separate dry decode of the generated file also dropped that subject. This isolates a mixed-language/TTS-ASR weakness independently of the physical tap and capture path. The single synthetic case does not distinguish imperfect synthesis from recognition sensitivity or estimate real-speaker accuracy.
- Restored English (India), Command, Legacy, and Automatic voice when the acoustic test ended. No build was installed for this test, and no user audio was transmitted.
- Follow-up changes skip unnecessary classification for general conditional reference questions without tool cues and put the current question last in the dialogue input. A fresh two-turn physical retest is still required to validate the on-device model response. Do not mark mixed-language release readiness from the English transcript pass.

## Fresh follow-up retest on the updated handset build

- The held-out autumn-leaves question reached on-device dialogue despite a minor transcript substitution. The voice follow-up misheard "nights stayed warm" as "night state war"; the reply addressed that incorrect transcript. This is not a successful voice acceptance.
- Typing the correct follow-up sent it directly to local dialogue in about 0.12 seconds after the routing miss. Leaving the screen immediately afterward produced a completed-response event in logs, but the answer was absent on reopening the chat. Track this separately as a background reply-display or persistence defect; the cause is not yet verified.
- With Jarvis left in the foreground, the typed control about warm nights and those leaves bypassed tool classification and addressed the new condition. This verifies the corrected-input route, not speech recognition or general factual accuracy.

## Saving a reply when the screen closes

- Reproduction on the iQOO: submit a typed question, press Back so the Assistant activity closes before generation completes, then reopen Jarvis. Status logs show that local generation finished, but the chat contains the question without its answer.
- Cause: the orchestrator outlives the activity, but the only subscriber that saved chat events lived inside the activity ViewModel. Its non-replaying event stream cannot deliver a completed reply to a screen that no longer exists. UI-owned write jobs could also be cancelled on close.
- Change: a single app-owned timeline subscribes before any turn can run, holds the current transcript across activity destruction, and queues its writes to the existing encrypted store. Display-only actions and permission prompts still use the existing screen handlers. User-initiated chat switches still cancel the previous turn.
- Verify by starting a fresh typed question, leaving while it thinks, and reopening the same chat after generation finishes. The answer must appear exactly once. Separately ensure that creating a new chat during a response does not bring the old answer into the new chat. If Android kills the whole app process before a turn finishes, the turn itself is not resumed by this change.

## Offline recognizer comparison without the phone

- A matching Sherpa desktop runtime reproduced "Night State War" from the clean English clip. Whisper Base also misread a different held-out phrase ("fog up") as profanity. Both failures remained with shorter native decoder padding. The same app-compatible Moonshine English pack kept the intended meaning on both clips and preserved the timing, number, and negation cues on the other held-out clips. Both engines misrecognized the exact artist/title example. This is model evidence independent of the phone microphone; synthetic voices do not establish accent accuracy.
- Prefer the existing English specialist when installed for short, explicitly English conversational turns. All other locales, long turns, explicit translation, confirmation, and fallback stay on their previous routes. Time and routing still need to be measured on the phone.
- A prior forced Whisper Tiny run on the handset found that added padding turned a correct raw short music query into a different usable-looking transcript. Short ordinary English Tiny now tries the original PCM first and uses the existing bounded short-tail retry only for unusable output. A new desktop Tiny set still misheard one of five short phrases, so this is not an accuracy guarantee.
- Music lookup now separates an explicit do-not-play clause from the title and keeps the request search-only. An English follow-up without an actual tool cue no longer needs an extra classifier pass just because recognition dropped the word "if".
- IndicConformer recovered the core subject on three new Telugu test clips, but dropped the subject on the original sea-shell recording. Wider prefix search did not recover it over the same acoustic predictions. The general code-switch case remains a release gate; the candidate now recovers the reproduced dropped-prefix case offline.

### Dropped beginning in Telugu preview

- The original clip has 320 ms of distinct voiced energy before the first emitted wordpiece, spread across a roughly 600 ms delay after speech onset. Three unseen questions and a short control had no comparable voiced prefix on the same 40 ms frame grid.
- On the same waveform, trimming only leading quiet audio (keeping 100 ms of context) produced a prefix that restores "sea shells". The dedicated preview now tries this once only for a long voiced gap. It keeps the new decode only if the old recognized text still matches its suffix; otherwise the utterance is considered unrecognized. The same sample buffer is reused and the microphone does not reopen.
- Direct verification of the patched Kotlin recognizer and current Indic model recovered the missing subject from the failing synthetic clip. Short Telugu settings and the held-out examples stayed on their original text. The alternate quantized Whisper Small model repeated fragments across these Telugu clips under both Telugu and automatic language selection, so it is not used here.
- This checks the reproduced omission, not all code-switching or the live phone's alternate wrong-word transcript. The physical retest must include new mixed questions and names, which may fail without a reliable voiced-gap signal.

## Combined debug handset retest

- Installed the verified same-signed build in place on the iQOO, without clearing data. A new typed question finished while Jarvis was on the launcher; the answer appeared once after reopening. Both forced Tiny synthetic diagnostics matched their expected routes (music and Settings) without executing either.
- New English shadow-and-hill conversation used the measured Moonshine model. The main question was verbatim; "Would" was misheard as "With" on the follow-up, which still answered the hill condition after an extra tool-classification delay. This is a conversation pass, not a verbatim or factual-accuracy pass.
- Fresh mixed Telugu Bluetooth-earphones question kept its subject and got a Telugu answer. The original sea-shell stimulus still produced a wrong subject over the physical mic despite the recovered direct-file result. A leading-silence retry cannot correct every wrong word emitted acoustically. Restored the existing English (India), Legacy, Automatic voice and Command preferences after the test.
- A new spoken search for Take Five corrupted the artist and app names and did not get a result. The exact typed OpenTune Prototype control returned three matches; cancelling confirmed no playback. Nothing published. Background reply and tested Tiny routes passed; names and mixed live speech remain release blockers.
