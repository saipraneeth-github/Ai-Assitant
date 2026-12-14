# Android speech recognition comparison

This guide compares transcription of identical synthetic audio by the app’s local decoders. It separately records what Android reports about its own on-device recognizer. Neither check opens the microphone, sends audio to a network service, downloads a language pack, or executes a command in a fixture.

## Scope

- **Direct local decode.** [OfflineAsrBenchmarkPhoneTest.kt](../app/src/androidTest/java/com/example/myassistant/voice/OfflineAsrBenchmarkPhoneTest.kt) directly calls installed Moonshine command INT8, Whisper Base INT8, and Whisper Tiny INT8 decoders. It requires at least two; check `meta.engines` for the packs actually tested. Whisper receives an `en-IN` offline request; Moonshine uses its English command model. Model setup, audio copying, preprocessing, and decoding are inside the reported timing.
- **Android capability only.** [SystemRecognitionCapabilitiesPhoneTest.kt](../app/src/androidTest/java/com/example/myassistant/voice/SystemRecognitionCapabilitiesPhoneTest.kt) is an Android API 33+ passive `createOnDeviceSpeechRecognizer` and `checkRecognitionSupport` probe for `en-IN`, `en-US`, and `en-GB`. It emits fixed `SYSTEM_ASR_CAPABILITY` statuses for exact locale installed, downloadable/pending, reported online-only, no exact report, or query failure. Generic English is not proof of regional support. The on-device service is expected to report an empty online list; the test does not probe a remote service.
- **Not measured.** The benchmark bypasses the production microphone/VAD, wake word, model selection, fallbacks, app and device-wide assistant routes, Live Interpreter, voice interruptions, routing, and TTS. The Android probe measures neither accuracy nor latency. Android documents that a recognizer can ignore optional [audio-source injection](https://developer.android.com/reference/android/speech/RecognizerIntent#EXTRA_AUDIO_SOURCE) and open the microphone instead. The probe does not call `startListening` or inject audio.

## Audio and run design

[New-OfflineAsrBenchmarkFixtures.ps1](../scripts/New-OfflineAsrBenchmarkFixtures.ps1) uses a locally installed Windows desktop SAPI voice, preferring `en-IN` if available. It produces 16 kHz mono signed 16-bit little-endian PCM, trimming outer silence with a small pad. `fixtures.json` records the actual voice, locale, references, sample counts and SHA-256 hashes. The audio locale and the decoder request locale are separate.

| Synthetic fixture | Reference | Key phrases |
|---|---|---|
| `call_amma.pcm` | Call Amma. | call; amma |
| `open_settings.pcm` | Open Settings. | open; settings |
| `timer_five.pcm` | Set a timer for five minutes. | timer; five; minutes |
| `weather_hyderabad.pcm` | What is the weather in Hyderabad tomorrow? | weather; hyderabad; tomorrow |
| `science_blue_sky.pcm` | Why does the sky look blue on a clear day? | sky; blue; clear day |

Each engine receives the same clean and noisy audio. Noise is seeded AR(1), scaled to 12 dB utterance RMS SNR before rounding and clipping. Pass two reverses fixture, condition, and engine order with identical PCM. This limits simple ordering bias but does not eliminate device thermal/memory effects. These five phrases from one synthetic voice do not establish general accuracy for other people, accents, conversation, code-switching, rooms, or headsets.

## Reproduce on a debug handset

Use Windows PowerShell from the repository root, an authorized ADB handset, both matching debuggable APKs, and existing speech packs. [APK build and install paths](android-repair-verification.md#build-and-run-on-windows). Do not uninstall an existing app or clear its data to work around a signing mismatch. Record model identities, app build, and fixture hashes for repeat comparisons. Use `@('-s','<authorized-serial>')` instead of `@('-d')` if needed; do not publish the serial.

```powershell
$app = 'com.example.myassistant'
$runner = 'com.example.myassistant.test/androidx.test.runner.AndroidJUnitRunner'
$target = @('-d')
$tmp = '/data/local/tmp/asr-comparison-v1'
$cache = 'cache/asr-benchmark-v1'
$out = Join-Path (Resolve-Path .gradle).Path ("speech-comparison-" + (Get-Date -Format yyyyMMdd-HHmmss))

# Optional: add -VoiceName '<the same installed SAPI voice>'.
.\scripts\New-OfflineAsrBenchmarkFixtures.ps1 -OutputDirectory $out
$manifest = Get-Content -LiteralPath (Join-Path $out 'fixtures.json') -Raw | ConvertFrom-Json
adb @target shell mkdir $tmp
if ($LASTEXITCODE -ne 0) { throw "Phone staging directory must be new" }
adb @target shell run-as $app mkdir $cache
if ($LASTEXITCODE -ne 0) { throw "App benchmark cache must be new" }
foreach ($f in $manifest.fixtures) {
    $file = $f.file
    adb @target push (Join-Path $out $file) "$tmp/$file"
    if ($LASTEXITCODE -ne 0) { throw "Push failed: $file" }
    adb @target shell run-as $app cp "$tmp/$file" "$cache/$file"
    if ($LASTEXITCODE -ne 0) { throw "App cache copy failed: $file" }
    $hash = adb @target shell run-as $app sha256sum "$cache/$file"
    if ($LASTEXITCODE -ne 0 -or ($hash -split '\s+')[0] -ne $f.sha256) {
        throw "On-device hash mismatch: $file"
    }
}

adb @target shell am instrument -w -r -e class "$app.voice.SystemRecognitionCapabilitiesPhoneTest" $runner
adb @target shell am instrument -w -r -e class "$app.voice.OfflineAsrBenchmarkPhoneTest" -e runOfflineAsrBenchmark true $runner
```

Check the instrumentation summaries. A passing capability test means it reported a status, not that any language is available. The benchmark writes `meta`, `case`, and `summary` JSON lines to the benchmark cache and emits them during instrumentation. A complete run has a case for each engine, fixture, condition, and pass. Report skips, missing packs, and incomplete runs separately.

Copy the synthetic report with binary-safe redirection. For example, from **cmd.exe** in the generated host directory (or use a full output path and the same device selector):

```bat
adb -d exec-out run-as com.example.myassistant cat cache/asr-benchmark-v1/results.jsonl > results.jsonl
```

Keep `results.jsonl` and `fixtures.json` together on the host. Retain the exact PCM files in the ignored run directory if repeatability matters; regenerating with the same voice name may still yield different bytes. After validating the report, remove only the five staged fixtures and report from the dedicated phone directories, and remove those directories only if empty:

```powershell
foreach ($f in $manifest.fixtures) {
    adb @target shell rm "$tmp/$($f.file)"
    adb @target shell run-as $app rm "$cache/$($f.file)"
}
adb @target shell run-as $app rm "$cache/results.jsonl"
adb @target shell rmdir $tmp
adb @target shell run-as $app rmdir $cache
```

If staging is denied, do not change app-data permissions or read anything outside the fixture paths. No phone identifiers, model weights, personal audio, or raw device logs belong in a comparison report.

## Recompute aggregates on the host

The harness lowercases and extracts Unicode letter/mark/number tokens and maps integer tokens 0–20 to English words. Each case records Levenshtein edits, reference word count, exact match, and hits for contiguous key phrases. Weighted word error rate (WER) is total edits divided by total reference words; it can exceed 100% with insertions. Blank outputs and failures are reported separately, but both count as empty hypotheses in WER. Elapsed time is summarized with median and total. This PowerShell snippet derives the same aggregates from the case records, without trusting the emitted summary rows:

```powershell
$rows = Get-Content -LiteralPath .\results.jsonl -Encoding UTF8 |
    ForEach-Object { $_ | ConvertFrom-Json } | Where-Object { $_.type -eq 'case' }
if (-not $rows) { throw 'No measured cases' }
$rows | Group-Object engine, condition | ForEach-Object {
    $g = $_.Group
    $times = @($g.elapsed_ms | Sort-Object)
    $lo = [int][math]::Floor(($times.Count - 1) / 2)
    $hi = [int][math]::Floor($times.Count / 2)
    $edits = ($g.edits | Measure-Object -Sum).Sum
    $words = ($g.reference_words | Measure-Object -Sum).Sum
    [pscustomobject]@{
        Engine = $g[0].engine
        Condition = $g[0].condition
        Runs = $g.Count
        WER = $edits / $words
        Exact = @($g | Where-Object { $_.exact }).Count
        KeyHits = ($g.keyword_hits | Measure-Object -Sum).Sum
        KeyPhrases = ($g | ForEach-Object { $_.keywords.Count } | Measure-Object -Sum).Sum
        Blank = @($g | Where-Object {
            $null -eq $_.error -and [string]::IsNullOrWhiteSpace($_.hypothesis)
        }).Count
        Errors = @($g | Where-Object { $null -ne $_.error }).Count
        MedianMs = ($times[$lo] + $times[$hi]) / 2
        TotalMs = ($times | Measure-Object -Sum).Sum
    }
}
```

## Results

I2220, 2026-12-10. Installed production debug APK SHA-256 `3DD77CB2932D04A94D719E0FB3D6A8804CA6B07EB91AA0A69E8C53FD2B231169`. The system recognizer reported **en-US installed**, while **en-IN and en-GB were not installed** and available to download. No packs were downloaded, and no system recognition session was opened. None of the accuracy numbers below measure the Android system recognizer.

| Direct local engine | Clean WER | Noisy WER | Clean/noisy keyword hits (each /26) | Clean/noisy exact (each /10) | Clean/noisy median |
|---|---:|---:|---:|---:|---:|
| Moonshine command | 7.4% | 25.9% | 22 / 18 | 6 / 4 | 0.80 / 0.88 s |
| Whisper Base | 3.7% | 3.7% | 24 / 24 | 8 / 8 | 1.35 / 1.47 s |
| Whisper Tiny | 3.7% | 14.8% | 24 / 24 | 8 / 6 | 0.86 / 0.90 s |

[Raw measurements](android-speech-comparison-results.jsonl) include the exact references, hypotheses, timing and scores for all 60 decodes. All completed; no blank or exception. Each condition used five distinct prompts twice (54 reference words total), one synthesized U.S. English voice and deterministic +12 dB noise. Repeats are not distinct speakers. All three missed the name in "Call Amma"; all five source digests were verified on the handset. Whisper Base had the lowest noisy word error but was slower; this small corpus does not establish a better default, accuracy for anyone's own voice, or a better Android locale. No default/routing change was made. All benchmark audio, results and staging folders created for this run were removed from the phone after exporting the synthetic measurements.

### Build and correction UI verification

The installed app passed all 622 JVM tests (zero skipped or failed); integrated Gradle completed in 16m 36s. Debug lint: zero errors, seven warnings, five hints. On the I2220, 17 safe transaction/adapter/storage cases and four local-model/intent cases passed. The passive locale test and the complete 60-observation benchmark passed separately. These do not retest the older strict two-clip Whisper fallback regression.

Transcript correction is intended to keep the original turn visible, open its words in a separate draft and require an explicit new send; editing does not undo an action already performed. When idle: **Edit last transcript ? change the text ? Send corrected transcript**. **Cancel edit** restores the pre-existing typed draft. While live, **End Live and edit transcript** ends listening first. The correction UI test used synthetic inputs and fake action sinks; twice the handset accessibility harness stopped before the edit flow because it could not set the initial typed draft. Its second attempt specifically could not locate an enabled editable field exposing ACTION_SET_TEXT for "Type a command". This result alone does not prove that ordinary tapping/typing is broken or working. A manual production-screen correction is not included in these automated pass counts.
