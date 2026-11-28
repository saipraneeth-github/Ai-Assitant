# REFERENCES: how the agent may use outside projects
⚠ Names, licenses, and APIs come from memory. Check the repo's LICENSE, last commit, and README before using.

| Need | Look at (search GitHub for the name) | Learn this | Allowed use |
|---|---|---|---|
| Assistant architecture | Stypox/dicio-android | How skills, intent matching, and offline STT are organized | Study only (believed GPL; do not copy) |
| On-device LLM (easy Kotlin) | google-ai-edge/gallery, google-ai-edge/mediapipe-samples, LiteRT-LM | Model download, chat session, inference options | Follow official docs; Apache-style code is OK with NOTICE |
| On-device LLM (widest models) | ggml-org/llama.cpp → examples/llama.android; shubham0204/SmolChat-Android | JNI wrapper shape, GGUF loading, GBNF grammars for JSON | Study; reuse permissive code with NOTICE |
| Speech toolkit | k2-fsa/sherpa-onnx (Android demos) | Streaming ASR, Whisper, Piper/Kokoro TTS, VAD, keyword spotting | Use as a dependency (v1.5) |
| Whisper alone | ggml-org/whisper.cpp → examples/whisper.android | Minimal Whisper integration | Optional |
| Small ASR | alphacep/vosk-api, moonshine-ai/moonshine | Lightweight offline ASR | Fallback |
| Wake word | dscripka/openWakeWord, Picovoice Porcupine | Keyword spotting; Porcupine needs an access key | v1.5 |
| Article extraction | dankito/Readability4J, Jsoup | HTML → clean text | Dependency |
| Model UX/benchmarks | a-ghorbani/pocketpal-ai, mlc-ai/mlc-llm | Download UX, quantization trade-offs, GPU inference | Reference only |
| Official docs | developer.android.com (SpeechRecognizer, TextToSpeech, AudioManager.setCommunicationDevice, AlarmClock, AlarmManager, Telecom, foreground service types), ai.google.dev (Gemini API, Search grounding), developers.google.com/ml-kit | Exact current API shapes | Primary source of truth |

## Agent rules for references
1. Prefer official docs over blog posts; prefer a repo's README and example app over third-party tutorials.
2. When studying a repo, record in docs/PROGRESS.md: repo, commit/date, license, the 3 lines of insight you took. Do not paste its code.
3. If a repo is unmaintained (> 12 months with open build issues), flag it and propose an alternative.
4. Search phrases for discovery: `android offline voice assistant kotlin`, `llama.cpp android kotlin`, `sherpa-onnx android`, `android wake word foreground service`, `readability android`.
