# Reddit Morphe attention — work in progress

**Not a working Reddit patch. Do not install or rely on this code for filtering or quotas.** This is standalone Java source, not Reddit patch registrations, rendering hooks, an `.mpp`, or a patched Reddit APK. The private remote repository and local copies may be at different revisions.

## Components

- `limits/`: quota engine, strict JSON state codec, and Android `SharedPreferences` adapter. They are not attached to Reddit visibility events, settings or migration.
- `attention/`: adaptive mix planner, bounded screening scheduler, and a standalone two-phase display-admission primitive. Reservations coordinate a shared controller but do not spend quota; the draw callback accounts for displays. These need verified Reddit observations, actual viewport callbacks, synchronized settings changes, release of cancelled tickets, and safe UI integration.
- `trigger/`: scanner, lexicon, probability parsing, media planning, provider client and an Android Keystore credential-settings adapter. The adapter passed a separate Android synthetic-fixture probe; it is not connected to consent or settings UI. Provider requests and response handling have mock coverage, not end-to-end media verification.
- `android/`: isolated quota instrumentation probe and settings instrumentation/checks. Neither is a Reddit test.
- `tools/`: read-only DEX inspection utilities. A version-specific APK survey found a post-title element and a `PostPreviewFeedElement` composite containing a title element and a Reddit `Link`. These are leads, not proof of coverage, complete safe screening data, a pre-draw gate, pagination control, or visible-post accounting. Obfuscated class identifiers are version-specific.

The code derives from the prior GPLv3 Piko work; see `LICENSE` and `NOTICE`. Actual Reddit models, parent/crosspost semantics, safe suppression, media preparation, probability persistence and migration still need implementation and validation. Unknown or unsupported actual Reddit content must fail closed once integrated.

## Verification

- **63 JVM tests passed in E2B** on the standalone core, using mock/synthetic inputs, including admission reservations, cancellation, screen states and quota-window changes. These are not Reddit integration tests.
- The core now notifies owners of discarded scheduled jobs and performs a graph-wide duration preflight before provider or media requests. It rejects invalid durations and long linked videos, handles long native video graphs as text-only, and rejects a clip if its opened duration disagrees with preflight. This is not an end-to-end guarantee: `MediaSource.duration()` must verify an immutable media revision bound to the later opened content, but no such Reddit adapter exists. Mutable or incorrectly verified media could still invalidate the assumption, so do not rely on it.
- A separate Android 16 instrumentation app passed synthetic Android Keystore credential round-trip, preference ciphertext, threshold/consent, corruption and clearing checks. It was not Reddit and did not test persistence across process restart, backup/restore, real credentials or UI integration.
- A **separate** Android 16 instrumentation app tested real `SharedPreferences` quota reload via a new store instance, shared window boundary, persisted reset and rejection of a corrupt record. It did **not** test a process restart or Reddit. An older probe log uses the word “restart” for new-store reload.
- The unpatched Reddit 2026.37.0 ARM64 XAPK installed and reached its welcome activity in the E2B Android 16 sandbox via a native bridge. No patched APK or authenticated feed was tested.
- Earlier benign text-only provider smoke requests returned HTTP 200 for Gemini Decision 1, Cloudflare Clef and Clef Omni. They do not establish media support, classifier accuracy or production reliability.

## Run the JVM tests

With Java 17+, set `JUNIT_JAR`, `HAMCREST_JAR`, `JSON_JAR` and `ANDROID_JAR`, then run `bash test-core.sh`. No credentials are needed. This JVM suite does not exercise the Keystore adapter; that requires Android instrumentation.

## Next steps

Map Reddit post/comment/crosspost/gallery rendering and paging; implement and validate fail-closed suppression, real draw accounting, media handling, settings and consent, and Morphe patch registrations. Build each patch independently and together; test the resulting APK and mock/synthetic media in E2B Android 16, then separately verify authenticated feeds with appropriately rotated credentials. No end-to-end acceptance criterion is established by the standalone tests.
