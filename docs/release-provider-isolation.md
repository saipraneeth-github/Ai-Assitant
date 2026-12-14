# Release provider credentials

Private debug builds can use developer configuration from the git-ignored local.properties. Release and any other non-debug build type deliberately generate empty GEMINI_API_KEY, SEARCH_API_KEY, SEARCH_ENGINE_ID and BRAVE_API_KEY. Signing does not protect an embedded secret from an APK recipient. Do not distribute a debug APK built with private provider configuration.

**What works without these values:** deterministic device actions, installed on-device speech and local model features do not require these provider keys. When internet lookups are explicitly enabled, the app can use its keyless web search and Wikipedia fallbacks; Open-Meteo weather and permitted public-page reading are independent of these keys. These are online features, not offline inference; connectivity, existing consent settings and provider availability still apply.

**What is unavailable:** developer-funded Gemini grounded search, Google Programmable Search and Brave Search. No replacement key, cloud proxy or runtime user-credential onboarding is added by this change.

**Verification from the Windows checkout:**
1. Run `powershell -File scripts/Test-ProviderBuildIsolation.ps1`. It makes a fresh ignored scratch project, supplies four fake values, generates real debug/release BuildConfig and asserts only debug contains the markers. It never reads or replaces the checkout's local.properties. KND's previously bootstrapped .gradle/run-android-build.ps1 is required for this offline check.
2. Run `.\.gradle\run-android-build.ps1 -Tasks @('--offline',':app:testReleaseUnitTest','--tests','com.example.myassistant.ReleaseProviderCredentialsTest')` to assert the actual release constants are empty. Failures identify fields only, never values.
3. Assemble/package release separately, report its signing status, and verify its manifest/package/version and certificate before any distribution or attempt to install over existing data. A separately signed QA copy is not a production release signature.
