# Encrypted storage evaluation (T-083)

Status: **evaluation only — no migration ships in v1.** Personal memory (`files/memory.md`),
notes, reminders and lists already live in app-private storage with `allowBackup=false`, so they
are not readable by other apps on a non-rooted phone. This note records the recommended path
*before* any sensitive personal notes are moved to encrypted storage, per the master prompt.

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

## v1 decision
Keep plaintext app-private storage for v1 (already private, no backup). Ship the **memory manager**
(view/edit/delete/clear) now; revisit encryption only when the owner wants to store genuinely
sensitive secrets, and then via Keystore AES-GCM (file) or DataStore + Tink (structured), behind an
explicit dependency approval. **UNVERIFIED:** on-device Keystore behavior (StrongBox availability,
biometric invalidation) must be checked on the iQOO 12 before any migration.

## Sources
[1] https://capgo.app/blog/secure-token-storage-best-practices-for-mobile-developers/ — security-crypto deprecated; Keystore + DataStore + Tink recommended.
[2] https://medium.com/@mahesh31.ambekar/the-modern-android-storage-stack-datastore-and-keystore-29f54572aa08 — EncryptedSharedPreferences deprecated since 1.1.0-alpha06; DataStore + Keystore.
[3] https://fidelisuwem.com/blog/encrypted-sharedprefs-token-store-hilt/ — 2025 deprecation; blocking I/O + Keystore IPC cost.
