# Microphone accuracy: English encoder isolation

## Reproduction and root cause

On the iQOO, a synthetic speaker said “Find the song Sinnerman by Nina Simone in OpenTune Prototype but do not play it.” The phone transcript changed the song to “center man” and “in” to “and.” In a separate run the English specialist returned no text and the Whisper fallback inserted contradictory playback wording. The router receives the error after transcription; it cannot repair microphone accuracy.

Replay the same generated WAV directly through the existing Moonshine decoder, with the same PCM normalization, tokenizer, and greedy search. This bypasses the phone, room, VAD and app router. Changing only the encoder precision is sufficient to reproduce and reverse the title substitution on that file:

| Encoder | Decoder | Result on the reproduced title |
| --- | --- | --- |
| INT8 | INT8 | center man |
| INT8 | FP32 | center man |
| FP32 | INT8 | Sinner Man |
| FP32 | FP32 | Sinner Man |

The split spelling “Sinner Man” is acoustically right, not a claim of exact catalog spelling. A three-candidate beam with the current INT8 model still produced “center man.” No vocabulary terms or title rewrites were added. Quantization in the encoder explains this controlled difference. It does not rule out capture or speech segmentation issues on the handset.

## Change and scope

The debug build can try a separately installed FP32 encoder with the existing INT8 decoder on the same recording for the existing short English conversation path. If the trial is absent, incomplete, or does not return usable text, the previous path remains available. Release builds and confirmation, wake, Telugu/Hindi/Odia, long and explicit translation paths do not use this candidate. No audio, model weights, and fallback secrets are added to the app or sent online.

Direct desktop comparison: 15 synthetic clips per variant, including eight earlier held-out samples and six newly synthesized cases. Both variants preserved the fresh date/delivery code, common conversation, and clear no-play phrases in this set. The trial did not recover the exact titles of the other three music examples; one unfamiliar Portuguese title and artist were badly misheard by both. English room audio, the user's accent, and mixed English–Indic are not signed off.

The handset benchmark can now compare the two direct local decoders against the exact same synthetic PCM with and without seeded noise. That benchmark is separate from the real mic path and does not dispatch commands.

## Next handset check

1. Install the verified debug APK in place and preserve settings. Start with English (India), the usual microphone path and no encoder trial files; capture repeated failure plus new requests. No external uploads or production release.
2. Stage the complete matching pack at the debug app's files/asr/moonshine-encoder-trial directory. Compare the same audio and new genuine English requests across both variants. Confirm logs identify english_encoder_trial, that no fallthrough occurred on the measured pass, and that the full title, artist, provider and “don't play” were independently correct. Reject the trial if ordinary conversation, timing, memory, battery or the playback safeguard regress.
3. Keep the candidate opt-in until fresh accented speech, quieter speech and noisy cases pass and record both recognizers' failure cases. Repeat mixed Telugu/English with its own model rather than treating the English candidate as multilingual.
4. To turn the trial off, move the exact staged trial directory aside without touching baseline models or app data. Verify logs show the original model again.

The prepared trial pack is 126,503,318 bytes total. Verify these hashes before staging:

- encoder_model.onnx: 153E128E7ABD64A74EE47F2C3F585C3171C4D46CBB368B032827934C4E01E779
- decoder_model_int8.onnx: 0B02CD62E2E65C2DD41ED04EA55590EA107250D678B0ED5406D89F20D8F27018
- tokenizer.json: 7B913404BDD039AF4756783218AF4440BC07FB7D6D8258D677E34F95B3EC416F

## Desktop acoustic stress check

Repeated all 15 clips for each of INT8 and the mixed-precision trial after applying deterministic background noise (~15 dB relative to direct speech), one delayed room reflection, reduced gain, and leading/trailing room tone. The original title was still “center man” with INT8 and “Sinner Man” with the trial. The trial also preserved “would” in a question and “Vijayawada,” where INT8 changed both. Other title errors remained. This is simulated room audio, not a recording from the iQOO. On the clean desktop run, the median after the first clip (including per-run model setup) was 1.27 s for INT8 and 1.80 s for the trial; relative handset latency and memory are unknown.

## Ready debug build (not installed on the phone)

698 JVM tests passed with zero failures, errors or skips; debug and AndroidTest builds signed with the existing debug certificate.

- Debug APK SHA-256: D21F001AA8F05C79848692696271A26F65A6A288A5D87B479F9C1CAEDE2DB6F0
- AndroidTest APK SHA-256: 50984A0BB027870BB1E6AB3A191947F088B45DE6CF487473FDC31F2B17C7837E
- The assets are staged on D: only, in the project's .gradle/release-qa-20261210/offline-desktop-asr-20261211/mic-priority/phone-encoder-trial directory. Do not upload user audio or change production settings.

## Physical-mic A/B on iQOO, December 11, 19:12–19:16 IST

- Verified both installed APK hashes and the optional INT8 encoder against the desktop baseline. Verified the trial encoder, shared decoder, and tokenizer individually on the handset before the test.
- With the saved voice settings unchanged, replayed the same four synthetic Windows speaker files into the phone mic for each phase. The app used the expected pack for all four passes in each phase and did not invoke a backup speech model. Captures were separate; sample counts differed by up to 11,776 samples (0.74 s) on the known regression. This test is not an identical-PCM handset comparison.
- Known music: baseline missed the title, artist and app name (including “sitter man”); trial heard “song-centered man” but recovered Nina Simone and an intelligible “open-toon prototype.” Neither version transcribed the full request correctly. Fresh Watermelon Man by Herbie Hancock also failed with both: baseline “watermelon manned” and loss of the search wording; trial “watermelon men by herbie handcocking.” Both retained the prohibition in both requests. One malformed request still went to regular OpenTune in each phase; its catalog did not return results. No playback was approved or observed.
- Fresh April 17, 2003: both transcribed the full date correctly, one with digits and one with written numbers. This test scored the transcript, not the answer. Fresh dragonflies question: baseline used singular “dragonfly” and kept “gust”; trial said “drag and fly” and “cusp.”
- Phone model decoding times (not total response): baseline 2.164 / 1.967 / 1.754 / 1.500 s; trial 1.966 / 1.784 / 1.523 / 1.651 s in regression/song/date/question order. Medians 1.86 s / 1.72 s over four turns; do not infer a speed advantage from separate captures and a small, fixed-order run.
- The desktop-only improvement did not pass real-microphone acceptance. Disabled and removed only the trial files and verified the original model hashes were unchanged. Left the installed debug APK, app data, and settings intact. Android media states were paused after the run. Mixed-language, Bluetooth, and outdoor audio were not tested.
- Next diagnostic: capture a synthetic speaker stimulus once in a no-dispatch debug harness; compare both encoders against the same bounded in-memory phone PCM, then compare that PCM with direct input. If capture quality differs, isolate capture gain and endpointing independently. Do not persist or transmit personal microphone audio.
