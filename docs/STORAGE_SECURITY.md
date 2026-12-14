# Encrypted storage (T-083)

Status: **file-level AES-256-GCM at rest implemented via [`LocalFileCrypto`](../app/src/main/java/com/example/myassistant/data/LocalFileCrypto.kt); Room/DataStore remain unencrypted with `allowBackup=false`.**

## What ships now
- **`LocalFileCrypto` (`AES/GCM/NoPadding`, 256-bit `AndroidKeyStore` key `myassistant_local_data_v1`)** encrypts sensitive file-backed stores with a `MYA1` header and a random 12-byte IV per write using atomic temp-file replacement (`atomicMoveWithFallback`):
  - `PersonalMemoryStore` (`memory.md`)
  - `ChatHistoryStore` (`chat_history.json`)
  - `CustomRoutineStore` (`custom_routines.json`)
- **Fail-closed encryption and migration:** The file cipher reads both authenticated `MYA1` ciphertext and legacy UTF-8. Legacy data migrates only after a successful encrypted write. A missing/locked key, invalid ciphertext, or I/O error keeps existing bytes intact; opening existing ciphertext never creates a replacement key. A malformed routine file is retained in place rather than treated as an empty list. JVM fixtures explicitly inject a test AES key, not a production plaintext fallback.
- **No extra crypto dependency added:** implemented directly on standard `javax.crypto` + `android.security.keystore` without deprecated `security-crypto`, Tink, or SQLCipher.

## What we will NOT use
- **`EncryptedSharedPreferences` / `MasterKey` (`androidx.security:security-crypto`) are deprecated.**
  Google deprecated the Jetpack Security Crypto helpers (since `1.1.0-alpha06`, reaffirmed 2025) and
  no longer maintains them; new code should not start there. [1](https://capgo.app/blog/secure-token-storage-best-practices-for-mobile-developers/) [2](https://medium.com/@mahesh31.ambekar/the-modern-android-storage-stack-datastore-and-keystore-29f54572aa08)
  They also do blocking I/O and a 50–200 ms Keystore IPC on first use. [3](https://fidelisuwem.com/blog/encrypted-sharedprefs-token-store-hilt/)
- **No new dependency without owner sign-off.** `security-crypto`, Tink, and SQLCipher are all
  currently absent from `gradle/libs.versions.toml`; adding any of them requires the name/version/
  license/rationale/alternative proposal the rules demand.

## Recommended path (when the owner approves encryption)
1. **Key material in the Android Keystore.** Generate an AES-256 key with `KeyGenerator` using the
   `AndroidKeyStore` provider (hardware-backed TEE/StrongBox where available). The key never leaves
   the Keystore; only ciphertext is written to disk. This is Google's documented replacement for the
   deprecated helpers. [1](https://capgo.app/blog/secure-token-storage-best-practices-for-mobile-developers/)
2. **Encrypt the file, not the prefs API.** For `memory.md`, wrap reads/writes with AES-GCM using the
   Keystore key (a fresh random IV per write, stored alongside the ciphertext). This keeps the
   existing atomic temp-file-move write pattern and the pure, testable store API; only the byte
   codec changes. A `MemoryCodec` interface (plaintext now, AES-GCM later) keeps the swap isolated
   and unit-testable.
3. **For structured secrets (e.g. a future Home Assistant token), prefer DataStore + a Keystore-backed
   Tink `Aead`/`AeadSerializer`** rather than rolling our own prefs encryption. [1](https://capgo.app/blog/secure-token-storage-best-practices-for-mobile-developers/)
   This is a separate, owner-approved dependency decision.
4. **Room (notes/reminders/lists):** if these ever need encryption at rest, evaluate SQLCipher
   (BSD-style license) as a separate proposal — it is a heavier change (native lib, key management,
   migration) and is **out of scope for v1**.

## Threat model & limits (be honest with the owner)
- Keystore-backed encryption protects data **at rest** against file extraction (rooted device,
  forensic image, a future backup). It does **not** protect against malware running as the same app
  uid while the device is unlocked, nor against a compromised unlocked device.
- `allowBackup=false` already excludes app data from cloud backup; keep it.
- Biometric-gated keys (`setUserAuthenticationRequired`) are an option for the most sensitive
  entries, but add friction and a recovery story (key invalidated on biometric enrollment change).
  Defer unless the owner asks.

## Remaining scope / limits (be honest with the owner)
- Keystore-backed encryption protects `memory.md`, `chat_history.json`, and `custom_routines.json` **at rest** against file extraction (rooted device, forensic image, external backup). It does **not** protect against malware running as the same app UID while unlocked, nor against a compromised unlocked device.
- `allowBackup=false` (`data_extraction_rules.xml`) excludes app data from cloud/device-transfer backups; keep it enabled.
- **Room (`AppDatabase`) & `DataStore`** remain unencrypted in app-private storage; SQLCipher or DataStore+Tink `Aead` are deferred unless explicitly requested later.
- Biometric-gated keys (`setUserAuthenticationRequired`) remain deferred to avoid biometric invalidation / recovery friction.
- **UNVERIFIED:** hardware TEE/StrongBox backing characteristics on the physical device must be checked explicitly if stronger threat guarantees are needed.

## Sources
[1] https://capgo.app/blog/secure-token-storage-best-practices-for-mobile-developers/ — security-crypto deprecated; Keystore + DataStore + Tink recommended.
[2] https://medium.com/@mahesh31.ambekar/the-modern-android-storage-stack-datastore-and-keystore-29f54572aa08 — EncryptedSharedPreferences deprecated since 1.1.0-alpha06; DataStore + Keystore.
[3] https://fidelisuwem.com/blog/encrypted-sharedprefs-token-store-hilt/ — 2025 deprecation; blocking I/O + Keystore IPC cost.
