# OpenTune voice search and playback approval

## Baseline reproduced on iQOO I2220

The installed app identifies as OpenTune 3.0.7 (`com.Arturo254.opentune`). Jarvis previously sent a named song request straight to a media play-from-search API or activity, without first presenting a match. That cannot satisfy search-before-play. The OpenTune APK manifest declares an exported Media3 library service; Android's generic SEARCH intent did not resolve. Temporary copies of the application binary used to check its media callback surface were removed. No account or library data was read.

## Candidate behavior

- Say **“Find [song] by [artist] in OpenTune”** or **“Play [song] on OpenTune”** to use that provider explicitly. A named song request using OpenTune as the configured music app uses the same confirmation flow.
- Query OpenTune's public library session only. If it provides more than one candidate, offer up to three; take the option number before asking for yes/no. A selection alone never plays. A single result asks for yes/no immediately.
- The confirm step has a short expiry. Only the chosen provider ID is sent in an atomic play-from-media-ID call after approval. No generic Play or play-from-search fallback after selection. A failed search or missing exact-track operation yields a friendly error without playback. Other players and general playback controls are unchanged.
- The lookup runs in OpenTune and may use its network connection. This adds no cloud speech upload to Jarvis. It does not fix the separate Whisper recognition bug or establish screen-off operation on Android 17.

## Verification

- Debug APK assembled and installed in place on the I2220 with the existing signer, without clearing data. SHA-256 `DE7BFD1B8DBDFF64D122538D75EC1D444B8ADC5216D9CDABFE198C8A0AE5C863`.
- Nine targeted JVM tests passed: seven MediaParser, two approval/selection (multiple matches, premature yes, exact selection and once-only approval, no match, no/expiry/unclear). The two read-only on-device capability checks passed: the installed app advertised search/results and the exact-track playback action. This is not evidence of a successful live catalog search or actual playback.
- Logs are in `.gradle/release-qa-20261210/opentune-*`. Use `OpenTuneSessionPhoneProbe` with `probeOpenTuneSession=true` for supported capabilities, or the opt-in `approvedOpenTuneTestQuery` for the user's agreed test song. The latter uses the real production router and checks that a selection or approval prompt was produced, but never submits a selection or yes. Do not confuse either probe with live speech and audible playback, which still require the actual user's requested query and explicit confirmation.


## Live catalog attempt on the I2220

The user authorized a brief test play, but no audio was started: the requested `Take On Me a-ha` search returned no selection or approval. A second comparison proved this was also reproducible when calling the OpenTune adapter directly, without Jarvis's command router. The lower-level probe saw a successful search acknowledgment, no result-changed callback, and an explicit page-zero fetch that returned success with **zero raw items**, before any Jarvis filtering. The title-only retry was also empty; an alternate title-plus-artist phrasing timed out at retrieval. Inspection confirmed this OpenTune version's search-acknowledgment callback returns success without notifying results. This does not yet explain why its separate retrieval returns no catalog entries; compare the same query inside OpenTune when the handset is unlocked. No production changes were made in this run. The prior read-only capability and fake-choice passes are still valid, but real search/confirmation, audible playback, and screen-off remain unverified. See logs `opentune-live-search*.log` under the December 10 QA directory.


## Unlocked native-screen comparison

With the iQOO unlocked, entering the identical query in OpenTune's own YouTube Music search showed **Take On Me — a-ha** and multiple other versions. The separate exported Media3 search was repeated with OpenTune in the foreground and those results already visible: search and retrieval both returned success codes, with no result callback and zero raw items. This isolates the failure for this query to the exported result path, not general catalog connectivity, the screen lock, speech recognition, or Jarvis metadata filtering. No result was selected, no playback was triggered, and temporary screenshots and copied app binaries were removed. Real hands-free online-catalog search in OpenTune 3.0.7 remains blocked without a way to get exact results back from the player. Do not work around this by silently issuing Play From Search or by giving a third-party app UI access.


## Isolated prototype on the I2220 — December 11, 2026

- Separate debug package com.Arturo254.opentune.jarvisprototype installed from the verified ARM64 APK. Regular OpenTune was not updated; its installed APK hash was unchanged.
- Jarvis and its runner built successfully; 662 host JVM tests passed across 87 suites. Both same-signer debug APKs were updated in place without a data-clear or uninstall.
- The on-device searchesPrototypeAndDeclinesBeforePlayback test passed in 6.583 seconds of total instrumentation time. It fed the public query Take On Me a-ha through the production Jarvis router on the phone, required a result choice or approval from OpenTune Prototype, then answered no and required the pending state to clear. It did not approve or issue a playback command.
- This is not an acoustic or speech-latency check. It does not verify the exact choice, an audible yes/play/pause cycle, microphone silence after the prompt, or screen-off operation. Those remain separate handset checks.

## Follow-up: live microphone report — December 11, 2026

The owner reported wrong transcriptions, a search error without playback, and an unrelated reminder reply. Privacy-filtered device logs showed Whisper Base decoding the affected turns; two reached the general local AI fallback and one reached Media. The shared error text on the prior build did not distinguish regular OpenTune from the prototype. The explicitly typed song-plus-artist request passed the on-device catalog/decline probe on both the prior and repaired builds.

Two targeted regressions failed before changes: a media-type search without an explicit player had no parser match, and an unrelated local answer opened reminder data and received previous reminder context. The media grammar now handles explicit find/search song requests without falling through, asks for a missing title, and cannot issue a play operation on an explicit search-only path. The fallback now reads upcoming reminders and reuses reminder turns only when the current request indicates reminder context. Catalog errors name the selected OpenTune app and emit only provider/stage counts, not the query.

Verified: Debug and AndroidTest APKs built, 664 host tests passed in 87 suites, lint has zero errors, the same-signer Jarvis update installed without clearing data, and the real typed prototype search+decline probe passed 1/1 in 2.291 seconds total instrumentation time. Both OpenTune APKs remained unchanged and no playback command was sent. Local logs: voice-music-routing-red-20261211.log, voice-music-routing-green-20261211.log and voice-music-routing-green-phone-20261211.log.

Whisper Base and microphone capture are unchanged. Acoustic accuracy, spoken decline and silence, confirmed playback, and screen-off operation still need physical validation. Do not infer a playback fix or change the recognizer based on the successful typed probe.
