# BENCHMARKS (fill from the phone: Snapdragon 8 Gen 3, 16 GB)

## LLM
| Date | Runtime | Model + quant | File size | Load s | Prefill tok/s | Gen tok/s | Peak RAM | Temp after 5 runs | Quality notes |
|---|---|---|---|---|---|---|---|---|---|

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
Verified 2026-11-28: the app has a built-in **Benchmark** feature that reports prefill speed, decode
speed, time-to-first-token, and init/load time (from its `benchmark.proto`). Android 12+.

1. **Install** "Google AI Edge Gallery" from Google Play (`com.google.ai.edge.gallery`), or sideload the
   APK from https://github.com/google-ai-edge/gallery/releases/latest .
2. **Download two models** in the app's model list (sign in to Hugging Face in-app if prompted and
   accept the model license):
   - **~1B:** `Gemma3-1B-IT` (q4, ~0.58 GB).
   - **~3B-class:** `Phi-4-mini-instruct` (~3.8B, ~3.9 GB) — the closest 3B-class model in Gallery.
     (For an exact 3.0B, use Option B with Llama 3.2 3B.)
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
