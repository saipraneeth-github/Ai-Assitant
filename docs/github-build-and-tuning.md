# Build and tune Jarvis from source

This is a personal Android assistant, not a Play Store release. The primary test device is an iQOO 12 (I2220, tested on Android 16/API 36). The project supports installation on Android 12+ at the manifest level; that is not a promise that every device, model pack, or background feature works on it.

## Start without your own models or keys

1. Install a JDK 17 and the Android SDK Platform 37.1 used by the Gradle configuration. Install matching SDK tooling through Android Studio; use SDK Platform-Tools only if you are installing on a device.
2. Open the project in Android Studio and let it write your local SDK path. From the command line, set the Android SDK location or copy `local.properties.example` to the ignored `local.properties` and correct `sdk.dir`. Leave optional provider values blank for an initial build. Do not share a debug artifact built with private provider values.
3. From the root, run the checked-in Gradle wrapper. On Windows:

   ```powershell
   .\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
   ```

   On macOS/Linux, run `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug`. The first build may download dependencies, including the build-pinned speech activity model; use `--offline` only when the cache already has them. A fresh machine does not need any project-specific ignored build helper.
4. Start with typed commands, local notes, and reminders on a disposable test profile. Check permission denial and airplane mode separately. Installing/updating an existing Android package requires compatible signing; never uninstall your daily install just to make an unrelated debug build fit. Build locally with your own configuration, package ID/profile and signer.

## Tune for your phone

- **Separate the knobs.** Record the device, Android version, speech entry point, language/pack, and headset route before comparing results. Speech packs, Android's installed offline recognition/voice components, and the local Gemma model are separate. Gemma is not required for deterministic typed skills and does not make a weak microphone capture clearer.
- **Start with defaults.** Check typed commands before speech, and compare one input or setting at a time. Opt into experimental voice or wake modes only when you can test stop, cancellation and route changes. See the [voice acceptance checklist](voice-pipeline-acceptance.md) and the [main README](../README.md) for optional model/pack installation. Do not commit downloaded weights or temporary fixture recordings.
- **Test changes on fresh prompts.** For voice, vary ordinary wording, speaking level, and distance before promoting a local tuning choice. Score the details that matter, especially names, times and negation. Keep the prior settings available and don't use an ASR transcript alone to authorize playback or external actions. Source-specific tuning is a local choice, not an iQOO setting imposed on everyone.

## Check what you intend to share

- Review the exact Git index, not just the files visible in your editor. Run `pwsh -NoProfile -File scripts/Test-RepoReadiness.ps1` for a staged-snapshot scan, and add `-IncludeUntracked` for a working-tree preflight. Exit 3 means the check could not run; exit 2 means a possible blocking artifact or credential; exit 1 means manual review; exit 0 means this limited scanner did not flag a finding. It does not inspect Git history or certify the source is clean.
- Review history separately for prior secrets and personal data. Remove or rotate anything accidentally exposed before sharing; don't assume an ignore rule removes a file already in history. Review every intentionally retained media fixture for provenance and permission.
- The [NOTICE](../NOTICE) documents third-party attributions. Select and record the project source license before inviting others to reuse or modify it, and check third-party model and dependency terms separately. See [GitHub’s repository licensing guidance](https://docs.github.com/en/repositories/managing-your-repositorys-settings-and-features/customizing-your-repository/licensing-a-repository).
- Build the exact intended commit from a clean clone before sharing it. Record the commit, SDK/JDK, build and test results. Compare with the primary device separately and report what wasn’t tested. Don’t publish your APK, private signing files, logs or personal device exports for this source handoff.
