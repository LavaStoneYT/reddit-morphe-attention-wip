#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${JUNIT_JAR:?}" "${HAMCREST_JAR:?}" "${JSON_JAR:?}" "${ANDROID_JAR:?}"
cp="$JUNIT_JAR:$HAMCREST_JAR:$JSON_JAR:$ANDROID_JAR"
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
javac -encoding UTF-8 --release 17 -cp "$cp" -d "$tmp" $(find src -name '*.java')
java -cp "$tmp:$cp" org.junit.runner.JUnitCore \
  app.morphe.extension.reddit.limits.DailyPostQuotaTest \
  app.morphe.extension.reddit.limits.AndroidQuotaStoreTest \
  app.morphe.extension.reddit.attention.AdaptiveMixTest \
  app.morphe.extension.reddit.attention.DisplayGateTest \
  app.morphe.extension.reddit.attention.LoadedRowFilterTest \
  app.morphe.extension.reddit.attention.ScanSchedulerTest \
  app.morphe.extension.reddit.attention.ScreeningCoordinatorTest \
  app.morphe.extension.reddit.trigger.TriggerScannerTest \
  app.morphe.extension.reddit.trigger.DecisionProbabilityTest \
  app.morphe.extension.reddit.trigger.AndroidScoreStoreTest \
  app.morphe.extension.reddit.trigger.DecisionClientTest \
  app.morphe.extension.reddit.trigger.RedditBenignLexiconTest
