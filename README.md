# Reddit Morphe attention — work in progress

**Not a working Reddit patch. Do not install or rely on this code for filtering or quotas.** This repository contains standalone code and synthetic probes, not the requested patch registrations, actual-content render gates, production `.mpp`, or patched Reddit APK. The private remote and local copies may differ.

## Components

- `limits/`: shared quota engine, JSON state codec, and Android `SharedPreferences` adapter. Not attached to Reddit visibility, settings or migration.
- `attention/`: adaptive mix planner, bounded scheduler, two-phase display admission, and loaded-row filtering primitive. The row primitive requires a proven complete Reddit content classifier and immutable identity; it cannot suppress content or spend quota by itself. Reservations do not count as displayed posts.
- `trigger/`: scanner, lexicon, probability parsing, media planning, provider client, bounded Android score store, and Android Keystore settings adapter. The score store hashes keys and persists raw probabilities, but its values are not encrypted and it is not wired into Reddit. No Reddit content/media adapter, consent UI or media transcoder is implemented. Media scores use payload-byte hashes to avoid clearing changed bytes at the same URL; cache checks require rereading the bytes. Video duration preflight must still be bound to an immutable revision by the missing media adapter.
- `android/`: isolated synthetic quota and Keystore probes, not Reddit tests.
- `tools/`: read-only DEX inspection tools for mapping the version-specific app.

Derived from GPLv3 Piko work; see `LICENSE` and `NOTICE`. Real post, comment, crosspost, gallery and inline-card extraction is incomplete. The page processor alone cannot prove safe suppression, re-insertion on scan completion, viewport accounting, or coverage of nested surfaces. Unknown or unsupported actual content must fail closed once integrated.

## Verification

- **84 standalone JVM tests passed in E2B**, with mocks and synthetic inputs, including duration preflight, changed image/video bytes at the same URL, asynchronous state, retry wakeups, and the bounded score store. No explicit material was fetched.
- An isolated Android 16 `SharedPreferences` fixture wrote two synthetic score entries and verified both from a separate Android process. This is not a Reddit integration test and does not test backup, concurrent multi-process writes, or real data.
- A separate Android 16 test used generated blue MP4s with a mock provider. Android measured 119,500 ms and 120,000 ms; the standalone scanner checked both short sections and start questions, reused scores, sent only text for the long native fixture, and blocked the long linked fixture. The fixture uses separately generated clips—not a production clipper, Reddit media adapter, or live provider.
- A **separate test-only** Morphe bundle and Reddit APK were compiled in E2B. A synthetic Android 16 ART invocation exercised the patched native page processor: Home returned retained synthetic rows and excluded pending rows; an all-pending Search page returned no rows. A mock asynchronous job emitted a wake and a **manually repeated** Home invocation restored cleared rows. This does not demonstrate native automatic recomposition. A preceding probe APK installed and opened Reddit's welcome activity. These probes only recognize invented IDs and are not real filter or quota patches; no authenticated feed was tested.
- Separate synthetic Android 16 instrumentation checked Keystore credential round-trip, preference ciphertext, threshold/consent, corruption and clearing. It did not test Reddit, backup/restore or real credentials. Another probe checked `SharedPreferences` reload through a new store instance and window boundaries, but not a process restart.
- Benign text-only provider smoke requests returned HTTP 200 for Gemini Decision 1, Cloudflare Clef and Clef Omni. A separate one-second computer-generated blue video sent to Clef Omni in E2B also returned HTTP 200 with a decision. This request may incur provider charges; no Reddit or explicit material was sent. It does not prove classifier accuracy, full production media handling or Android transport.

## Run the JVM tests

With Java 17+, set `JUNIT_JAR`, `HAMCREST_JAR`, `JSON_JAR` and `ANDROID_JAR`, then run `bash test-core.sh`. Credentials are not needed. The JVM suite does not exercise the Keystore adapter.

## Remaining work

Complete Reddit model extraction; establish fail-closed, no-placeholder suppression across feeds and comments; re-run selection after scans; implement actual visible-draw accounting, end-of-feed UI and paging control; prepare and verify video/media; implement secure settings and provider disclosure; register separately opt-in patches. Build each independently and together, test in E2B Android 16 with mock providers and synthetic media, and separately verify authenticated feeds. None of the current probes establishes end-to-end acceptance.
