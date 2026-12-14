# Jarvis: routine preview, safe resume, and read-only Research

Scope: first vertical slice for the iQOO-first personal Android app. No phone update, voice/model change, GitHub push, or publication in this work.

| Flow | Typed example | Acceptance gate |
| --- | --- | --- |
| Preview | Run a saved fixture routine with two distinguishable steps. | Show the steps in order before dispatch. Decline or let the approval expire: zero calls. Accept: call only the approved step; retain any child approval and actual receipt. |
| Resume | Recreate the runner and journal against an isolated fixture store after step 1. | No automatic work at startup. A new resume request gets a new approval for the remaining command. Step 1 is not run twice. A write or handoff with an uncertain outcome must not be replayed. |
| Research | Enter `Research: Android offline transcription` with a configured search provider. | Preview the provider and outgoing query. No request if offline, denied, canceled, or disabled. With a fake provider, show only vetted public GitHub and Reddit links and identify index results as unverified. |

## Verification notes

- Exercise typed commands through the skill router. Use fake clocks, fake action sinks, scratch storage, and mock sources. Do not post or sign into any site.
- Verify a true process restart separately on the iQOO before claiming handset acceptance. Runner reconstruction against the same encrypted test store is useful automated evidence, not the same thing.
- Research is an index/links view; it does not open result pages, verify claims, or invent publication dates. Page retrieval and synthesis are out of scope for this slice.
- Inspect the existing approval and result UI instead of introducing a second approval flow. Normal Web Q&A and built-in routines should not change.

## Manual iQOO smoke after installing a test candidate

1. Type `create routine clock demo to what time is it then what day is it`. The routine changes no Android settings and its two actions are read-only.
2. Type `preview routine clock demo` for a read-only view. Type `run routine clock demo`, verify both steps and cancel. Run again and approve once; verify only step 1 responds.
3. With step 2 awaiting approval, stop the test app from Android Settings and relaunch. Type `resume routine clock demo`; verify a new approval asks for step 2 and does not rerun step 1. Check results before resuming any routine with effects. Only one saved routine can have an active checkpoint in this first version.
4. With Internet lookups Off, type `Research: Android offline transcription` and check there is no approval or send. With lookups enabled and an existing configured Brave Search or Google Programmable Search API, repeat and decline first. Repeat and approve only if comfortable sending the displayed public query. Confirm the sources are links, not verified page summaries. With no API configured, Research should say so rather than opening a browser.

`discard routine NAME` clears only the saved progress after approval; it won't undo earlier effects or delete the named routine. If Jarvis cannot verify an interrupted step, inspect the destination before discarding or starting again. Process restart is the intended scope; recovery after power or filesystem failure is not certified.

For a new setup, use [Brave Search](https://api-dashboard.search.brave.com/documentation/services/web-search); if both indexes are configured, Research prefers Brave. The existing Google adapter is for legacy customers: [Google says](https://developers.google.com/custom-search/v1/overview) the JSON API is closed to new customers and existing customers must migrate by January 1, 2027. Provider search operators are a relevance hint; the app's own allowlist is what bounds displayed links. Live relevance and query behavior still need a test.

## Desktop verification, December 12, 2026

- Full offline Debug and AndroidTest package build passed. All 743 JVM tests passed, including 9 new workflow tests and 8 new Research tests. Lint: 0 errors, 8 warnings, 5 hints.
- Final Debug APK was rebuilt after preferring Brave over the legacy Google index when both are configured. The final unit test rerun again passed all 743. The AndroidTest package compiled during the full run; the provider-order tweak doesn't change its fixtures. This pair has not been installed or run on the iQOO.
- Debug APK SHA-256: 255B944CDE006D14A55417AC1E0023D2636D17E9A3D0343C427E75FA0165B8DE
- AndroidTest APK SHA-256: 565DFE8669F3768155C85BA9B9247B73CEBBA44FE839D3CFCFC16A2C752EC480
- Both APK signatures verified against the project signer; artifacts stored locally on D: in the ignored QA folder. No live provider call and no GitHub push.
