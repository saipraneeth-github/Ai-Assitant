# Gate L multimodal probe & optional integrations (T-084)

Status: **feasibility / debug-only.** No camera, screenshot, receipt, or smart-home control feature
ships in v1. This note records the gate that must pass first and the safety preconditions for any
future integration.

## Gate L — does the installed bundle accept images?

The owner's model is `gemma-4-E2B-it.litertlm` on `litertlm-android:0.18.0`. Multimodal input in
LiteRT-LM is **not** automatic: it requires a vision-capable model **and** a configured
`visionBackend`, and image content is sent as `Content.ImageFile` / `Content.ImageBytes` inside
`Contents.of(...)`, not as a plain text `Message`. [1](https://github.com/google-ai-edge/LiteRT-LM/blob/main/docs/api/kotlin/getting_started.md)

### What ships now
- `llm/MultimodalGate.kt` — a **debug-only** probe (`BuildConfig.DEBUG`). It builds a tiny valid test
  PNG (Android-safe `Deflater` + `CRC32`, no `java.awt`), initializes an `Engine` with
  `visionBackend = Backend.CPU()`, and sends one image+text turn via
  `conversation.sendMessage(Contents.of(Content.ImageFile(...), Content.Text(...)))`. It classifies
  the result into `GateLOutcome` (ACCEPTED / REJECTED_UNSUPPORTED / MODEL_ERROR / RUNTIME_UNAVAILABLE
  / NO_MODEL) and deletes the temp image. Nothing is persisted or logged.
- `llm/GateL.kt` — the pure outcome→verdict mapping (unit-tested). **Only `ACCEPTED` sets
  `proceedWithVision = true`**; every other outcome keeps vision features disabled.
- A "Run Gate L (image input)" button on the Model tab, shown only in debug builds.

### Owner run script (iQOO 12, UNVERIFIED until run)
1. Install `gemma-4-E2B-it.litertlm` (adb push) and confirm "Installed" on the Model tab.
2. Tap **Run Gate L (image input)**. Record the headline + detail.
3. If **Image input works**: record end-to-end latency and RAM in `docs/benchmarks.md`; only then
   scope camera/screenshot Q&A or receipt capture as a new task.
4. If **Image input not supported**: the E2B bundle is text-only here; a vision-capable bundle
   (e.g. a Gemma 3n multimodal release) is required before any vision feature. Do not ship vision on
   this model.

**UNVERIFIED:** the exact `sendMessage(Contents)` overload, the E2B bundle's vision modality, and
GPU/NPU vision-backend behavior on the iQOO 12 must be confirmed on-device. The probe is a gate, not
a guarantee. Direct **audio** input is a separate Gate L check (not implemented) — do not enable it
until verified, per the interpreter non-goal.

## Smart-home (Home Assistant / MQTT) — gated, not integrated

No smart-home control ships in v1. The default remains **Android app handoffs** (open the vendor
app). If the owner later confirms a compatible local Home Assistant setup, the integration must be
gated by `data/SmartHomeGate.kt` (unit-tested):

- Requires an explicit **URL + long-lived access token**; rejects blank/short tokens and non-URLs.
- Classifies the host as local (loopback, RFC1918 `10/8`, `192.168/16`, `172.16–31`, `.local`/`.lan`,
  IPv6 ULA/link-local). A non-local host is flagged; **plain HTTP to a non-local host is rejected**
  (HTTPS required off-LAN).
- **Never** uses `AccessibilityService` — Google Play restricts autonomous accessibility use by
  general-purpose apps. [2](https://support.google.com/googleplay/android-developer/answer/10964491)

### Verified Home Assistant REST API (for a future, owner-approved slice)
- Base: `http://<host>:8123/api`. Auth: `Authorization: Bearer <long-lived token>` +
  `Content-Type: application/json`. [3](https://gist.github.com/oleander/0469f8c69e7434d49360693ee7225b9a)
- Read a state: `GET /api/states/<entity_id>`. Discover services: `GET /api/services`.
  Act: `POST /api/services/<domain>/<service>` with `{"entity_id": ...}`.
  [4](https://www.codewords.ai/blog/home-assistant-long-lived-access-token)
- **Token risk:** a long-lived token is valid ~10 years, has no scopes, and carries the full rights
  of the account that created it — "a key to the house." Store it only in Keystore-backed encrypted
  storage (see `STORAGE_SECURITY.md`), never in logs or the PII-free action history, and let the
  owner revoke it from the HA profile page. [4](https://www.codewords.ai/blog/home-assistant-long-lived-access-token)
- Any device action still goes through the normal confirmation gate; external content can never
  trigger or confirm an action.

MQTT is an alternative local interface but adds a broker dependency and a new library; evaluate only
after the owner confirms an existing broker. Out of scope for v1.

## Sources
[1] https://github.com/google-ai-edge/LiteRT-LM/blob/main/docs/api/kotlin/getting_started.md — multimodal Content/Contents, visionBackend/audioBackend, vision-capable model requirement.
[2] https://support.google.com/googleplay/android-developer/answer/10964491 — Play AccessibilityService policy.
[3] https://gist.github.com/oleander/0469f8c69e7434d49360693ee7225b9a — HA REST API OpenAPI: base /api, Bearer auth, 401 without token.
[4] https://www.codewords.ai/blog/home-assistant-long-lived-access-token — Bearer header, /api/services & /api/states, 10-year no-scope token risk.
