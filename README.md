# Reddit Morphe attention — work in progress

**Not a working Reddit patch. Do not install or rely on this code for filtering or quotas.** This repository holds partial, standalone Java code ported from the earlier Piko attention work; it has not been integrated into Reddit's Morphe extension, settings, or bytecode patches. There is no `.mpp` or patched Reddit APK here.

The inspected upstream Morphe base is `MorpheApp/morphe-patches` commit `49488bb3cdfca4b87a72edac553f19eec1c5bf82`. Its current Reddit feed hooks track list/grid contexts and feed visibility; actual per-post visibility, feed models, comment models, safe filtering, and pagination hooks still need to be mapped and validated on Reddit 2026.37.0. A feed context callback alone is not proof that a particular post was shown.

## Partial code

- `limits/DailyPostQuota.java`: shared 16-hour window, separate counts and typed-ID sets, behind a storage interface. No Reddit persistence adapter is included.
- `attention/AdaptiveMix.java`: bounded pre-filter/post-filter composition planner. It needs verified Reddit source observations, safety verdicts, viewport visibility and wake-up integration.
- `trigger/`: platform-independent scan graph, lexicon, probability parsing, media policies and video section planning. Network clients, encrypted settings, Reddit model extraction, safe media fetching/decoding, persistence, concurrency, and UI suppression are not wired up.
- `src/test`: ported mock/JVM tests plus a small Reddit benign-text fixture. Synthetic tests are not Reddit app tests.

These files are derived from the GPLv3 Piko source from the previous work; see `LICENSE` and `NOTICE`. They retain generic quote/repost terminology and still need Reddit-specific crosspost and comment adapters. Unknown or unsupported actual Reddit data must fail closed once integrated.

## Verification so far

In an E2B Android 16 sandbox (x86_64 with `libnb.so` native bridge and reported arm64-v8a support), the original Reddit 2026.37.0 ARM64 XAPK splits installed and the explicit launcher alias started the stock welcome activity. This was not a patched APK or an authenticated feed test. Three benign text-only smoke requests to the documented Gemini Decision 1, Cloudflare Clef and Clef Omni endpoints returned HTTP 200; this does not verify image/video handling, calibration or production credentials.

A separate E2B JVM run passed 39 tests over the standalone ported classes and mocked inputs, including the Reddit benign age/gender-tag fixture. This does not prove persistence on Android, real Reddit model mapping, actual UI behavior, real provider media support, or end-to-end patch functionality.

## Reproduce the JVM tests

Requires Java 17+, JUnit 4.13.2, Hamcrest and org.json jars; no credentials are needed.

```sh
mkdir -p /tmp/reddit-attention-test-classes
CP="$JUNIT_JAR:$HAMCREST_JAR:$JSON_JAR"
javac --release 17 -cp "$CP" -d /tmp/reddit-attention-test-classes $(find src -name '*.java')
java -cp "/tmp/reddit-attention-test-classes:$CP" org.junit.runner.JUnitCore \
  app.morphe.extension.reddit.limits.DailyPostQuotaTest \
  app.morphe.extension.reddit.attention.AdaptiveMixTest \
  app.morphe.extension.reddit.trigger.TriggerScannerTest \
  app.morphe.extension.reddit.trigger.DecisionProbabilityTest \
  app.morphe.extension.reddit.trigger.RedditBenignLexiconTest
```

## Next steps

Map Reddit 2026.37.0 post, crosspost, gallery, comment and grid/list rendering models; identify viewport-visible callbacks, safe filtering gates and pagination; implement encrypted provider settings and persistence; add Morphe patch registrations and thin bytecode hooks; run independent and combined patch builds and install/launch the resulting patched app; then run the requested Android and authenticated-feed tests. Do not label any of those steps complete without evidence. See the accompanying status report for remaining acceptance checks.
