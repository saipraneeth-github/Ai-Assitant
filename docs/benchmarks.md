# BENCHMARKS

Owner device (reported): **vivo I2220, Android 16, GPU**, Gallery **1.0.23**.
(Earlier kit note said Snapdragon 8 Gen 3 / 16 GB — confirm SoC/RAM if it matters.)

## LLM
Run conditions (owner, **provisional**): 800 prefill tokens / 200 decode tokens, **5 runs**, GPU.
Benchmark date: **not provided** — replace `<date>` below.

| Date | Runtime | Model + quant | File size | Load s | Prefill tok/s | Gen tok/s | Peak RAM | Temp after 5 runs | Quality notes |
|---|---|---|---|---|---|---|---|---|---|
| `<date>` | Gallery 1.0.23 / LiteRT-LM, GPU | Gemma3-1B-IT int4 | 0.58 GB | 6.0 (warm) | 1323 | 37.3 | ~1.6–1.9 GB footprint | +1.4 °C | ~6.0 s per summary; quality scores pending |
| `<date>` | Gallery 1.0.23 / LiteRT-LM, GPU | Gemma-4-E4B-it (quant not reported) | 3.66 GB | 18.9 warm / 31.5 cold | 621 | 16.4 | ~2.2–3.6 GB footprint; free RAM fell to ~1.3 GB | +3.7 °C | ~13.5 s per summary; quality scores pending |

**D10 default:** Gemma-4-E2B-it passed the MyAssistant phone smoke test. The Gallery GPU benchmarks
above are separate from the CPU measurements below.

### MyAssistant on iQOO 12, 2026-11-30

| Runtime | Load | First output after load | Stream speed |
|---|---:|---:|---:|
| LiteRT-LM Android 0.18.0, CPU | 4.76 s | 0.97 s | ~22 text chunks/sec |

Measured on one short summary using Gemma-4-E2B-it revision `6e5c4f1`. The app reports emitted text
chunks. A warm run loaded in 28 ms and first output arrived in 0.71 s. Cancellation returned the
screen to idle and the next prompt returned “pear.” Release model reduced app PSS from 1,566,256 KiB
to 295,175 KiB. System MemAvailable increased from 7,089,476 KiB to 7,327,436 KiB.

### Snapdragon 8 Gen 3 accelerator compatibility

ADB identifies the iQOO 12 as I2220 / SM8650. Qualcomm's [sample](https://github.com/qualcomm/qidk/blob/master/docs/source/blogs/litert_llm.rst)
lists SM8750 and SM8850 for precompiled Gemma 4 E2B. Google's [LiteRT guide](https://developers.google.com/edge/litert/next/litert_lm_npu)
lists an official SM8650 NPU build of Gemma 3 1B. A [community Gemma 4 E2B build](https://huggingface.co/mortenfc/gemma-4-litert-npu)
targets SM8650, and a [separate integration report](https://github.com/google-ai-edge/LiteRT-LM/issues/4183)
shows a working SM8650 configuration on a Xiaomi 14 Ultra. Both model packaging and the Qualcomm
dispatch/QAIRT libraries must match the LiteRT-LM runtime. MyAssistant keeps its pinned CPU runtime
for everyday use. The benchmark instrumentation alone selects Adreno or CPU explicitly.

### Same-model CPU and Adreno test on iQOO 12, 2026-12-01

LiteRT-LM Android 0.18.0 and the same installed Gemma 4 E2B model. Each backend ran in a separate
Android test process with its own cache. Each process used one engine and three fresh conversations.
Each conversation prefills 662 tokens of synthetic text and generates 128 output tokens. GPU is
explicitly selected using the optional OpenCL driver in the debug manifest.

| Backend | Engine load | Time to first token, runs 1–3 | Decode tokens/s, runs 1–3 |
|---|---:|---|---|
| CPU | 4.93 s | 5.24 / 4.06 / 4.08 s | 2.18 / 19.13 / 18.80 |
| Adreno GPU | 9.95 s | 43.86 / 0.50 / 0.51 s | 21.97 / 33.29 / 32.38 |

The time to first token excludes engine load. The first pass includes the work done on first use
inside the loaded backend. A separate Adreno process reusing its cache loaded in 4.61 s. Its first
turn reached the first token in 0.50 s and decoded at 31.91 tokens/s. Its second turn did not
complete within the 90-second cap. The successful warm rates therefore do not establish backend
reliability. There was no long-running thermal test.
To reproduce with both APKs installed, run the instrumentation command with `cpu` then `gpu`.

```text
adb shell am instrument -w -e class com.example.myassistant.llm.BackendBenchmarkTest -e backend cpu com.example.myassistant.test/androidx.test.runner.AndroidJUnitRunner
adb logcat -d -s MyAssistantBench:I
```

## Speech
| Date | Engine | Offline? | Latency end-of-speech→text | Accuracy notes |
|---|---|---|---|---|

## End to end
| Scenario | Target | Measured |
|---|---|---|
| "set a timer" turn (speech → confirmation spoken) | < 3 s | |
| Online web answer (Gemini grounded) | < 8 s | |
| Private: summarize shared article | < 20 s | |
| Idle battery per hour (app open, not listening) | < 2% | |
| Bluetooth headset routing success (5 tries) | 5/5 | |

---

## How to run the T-050 benchmarks (owner, on the phone)

Goal: fill the **LLM** table above for **one ~1B and one ~3B model**, then pick the runtime + model
and record it as decision **D10** in `plan.md §3`. Target device: Snapdragon 8 Gen 3, 16 GB.

### What the columns mean
- **Model + quant** — the model name and its compression, e.g. `Gemma3-1B-IT q4` (q4/int4 = 4-bit, smaller RAM).
- **File size** — download size of the model file.
- **Load s** — seconds to load the model into memory (initialization time).
- **Prefill tok/s** — speed reading your prompt (input tokens/sec).
- **Gen tok/s** — speed writing the answer (decode/output tokens/sec). A token ≈ a word-piece.
- **Peak RAM** — highest memory the app uses while the model runs.
- **Temp after 5 runs** — device temperature after repeating the run 5 times (thermal throttling check).

### Option A — Google AI Edge Gallery (recommended: no build needed)
Verified 2026-11-29 against app **1.0.23** (latest release, 2026-11-04) and its allowlist
`model_allowlists/1_0_23.json`: the app has a built-in **Benchmark** feature that reports prefill
speed, decode speed, time-to-first-token, and init/load time (from its `benchmark.proto`). Android 12+.
Models now run on **LiteRT-LM** (`.litertlm` files).

**Current chat models in Gallery 1.0.23** (all offered on a 16 GB device; sizes are downloads):

| Model | Params (class) | File size | Min device RAM | Notes |
|---|---|---|---|---|
| Gemma3-1B-IT | 1B, int4 | 0.58 GB | 6 GB | `gemma3-1b-it-int4.litertlm` |
| Qwen2.5-1.5B-Instruct | 1.5B, q8 | 1.6 GB | 6 GB | |
| DeepSeek-R1-Distill-Qwen-1.5B | 1.5B | 1.83 GB | 6 GB | reasoning-style |
| Gemma-4-E2B-it | ~2B effective | 2.59 GB | 8 GB | new Gemma 4, image+audio, 32K ctx |
| Gemma-4-E4B-it | ~4B effective | 3.66 GB | 12 GB | new Gemma 4, image+audio |
| Gemma-3n-E2B-it | 2B effective | 3.66 GB | 8 GB | image+audio |
| Gemma-3n-E4B-it | 4B effective | 4.92 GB | 12 GB | |

(Phi-4-mini-instruct was removed from the latest allowlist — don't expect it in 1.0.23.)

1. **Install / update** "Google AI Edge Gallery" from Google Play (`com.google.ai.edge.gallery`), or
   sideload the 1.0.23 APK from https://github.com/google-ai-edge/gallery/releases/latest .
2. **Download two models** in the app's model list (sign in to Hugging Face in-app if prompted and
   accept the model license):
   - **~1B:** `Gemma3-1B-IT` (int4, 0.58 GB).
   - **~3B-class:** `Gemma-4-E4B-it` (3.66 GB, needs 12 GB RAM — your 16 GB phone qualifies). There is
     no exact 3.0B model in the current list; E4B is the closest larger comparison. Note this
     substitution in D10. (`Gemma-4-E2B-it`, 2.59 GB, is a lighter alternative; for an exact 3.0B use
     Option B with Llama 3.2 3B.)
3. **Run the Benchmark** for each model. Record the **average** values it shows:
   - init/load time (ms) ÷ 1000 → **Load s**
   - **Prefill speed** → Prefill tok/s
   - **Decode speed** → Gen tok/s
   Run it **5 times** (or use a 5-iteration benchmark) so the device warms up for the temperature reading.
4. **Peak RAM** via adb while the model is loaded/running:
   `adb shell dumpsys meminfo com.google.ai.edge.gallery | grep TOTAL` → use the TOTAL PSS value.
5. **Temperature after 5 runs** via adb (battery temp, tenths of °C):
   `adb shell dumpsys battery | grep temperature` → divide by 10 (e.g. `350` = 35.0 °C).
6. **Quality notes:** in AI Chat / Prompt Lab, give both models the same summarization prompt
   (e.g. "Summarize this in 3 bullets: <paste a short article>") and note coherence / formatting.

### If the app only shows Gemma3-1B-IT (troubleshooting)
Verified in the 1.0.23 source (`ModelManagerViewModel.kt`): the model list is **fetched from GitHub at
runtime** — `https://raw.githubusercontent.com/google-ai-edge/gallery/refs/heads/main/model_allowlists/<version>.json`
— and the app falls back to the last cached copy if that fetch fails. No chat model in 1_0_23 is
disabled or device-gated, so a 16 GB phone should see all of them. Try, in order:

1. **Update the app to 1.0.23** (Play Store, or the releases APK). Older versions fetch older lists.
2. **Fix the list fetch**: `raw.githubusercontent.com` is often blocked/flaky on Indian mobile networks.
   Switch to a different Wi-Fi/network, then force-stop and reopen the app so it re-fetches the list.
3. **Sign in to Hugging Face in the app** and accept the Gemma license — the Gemma-4 / Gemma-3n models
   are gated repos and need this before downloading.
4. **Fallback — push the full list via adb** (the app explicitly supports a test override at
   `/data/local/tmp/model_allowlist_test.json`, checked before the network):
   ```
   adb push docs/t050/gallery_allowlist_1_0_23.json /data/local/tmp/model_allowlist_test.json
   ```
   Then force-stop and reopen the app (it shows a "local test allowlist" warning — expected).
   Delete the file afterwards to go back to the normal list:
   `adb shell rm /data/local/tmp/model_allowlist_test.json`
   (The saved file is the exact 1_0_23 allowlist from the Gallery repo, Apache-2.0, with trailing
   commas removed so it is strict JSON.)

### Option B — llama.cpp Android sample (exact 3B; needs a build)
Verified: `ggml-org/llama.cpp → examples/llama.android` is a Gradle project (app/ + lib/).
1. Open `examples/llama.android` in Android Studio, build & run on the phone.
2. Push two GGUF models to the device (e.g. `Llama-3.2-1B-Instruct-Q4_K_M.gguf` and
   `Llama-3.2-3B-Instruct-Q4_K_M.gguf` from Hugging Face) and load them in the sample.
3. The sample logs load time, **prompt eval** (prefill) and **eval** (decode) tokens/sec. RAM/temp via adb as above.

### adb setup (if you don't have it)
Install Android Studio (or just `platform-tools`), enable **Developer options → USB debugging** on the
phone, connect over USB, and confirm with `adb devices`.

### Measurement hygiene (so the numbers are comparable)
- Start cool; let the phone rest between the two models. Note ambient room temperature.
- Screen on, fixed brightness, close other apps, same prompt + settings (temperature, top-k) for both.
- Models run fully offline once downloaded — airplane mode is fine and reduces interference.
- Record the date, runtime, and exact model + quant in each row.

### Finish the task
- Fill one row per model in the **LLM** table above.
- Pick the runtime + model (speed vs. quality vs. RAM) and add **D10** to `plan.md §3`, e.g.
  `| D10 | <runtime> + <model+quant> for private mode | <reason from the numbers> |`.
- Tick T-050 in `docs/TASKS.md` and note the result in `docs/PROGRESS.md`.
