#!/bin/bash
# INTERNAL SYNTHETIC PROBE ONLY. Never ship as the requested Reddit patches.
set -euo pipefail
work=/tmp/attention-probe/rowtest
rm -rf "$work/classes" "$work/dexin" "$work/dexout" "$work/runner" "$work/runnerdex"
mkdir -p "$work/classes" "$work/dexin" "$work/dexout" "$work/runner" "$work/runnerdex"
javac -encoding UTF-8 --release 17 -d "$work/classes" /tmp/attention-probe/LoadedRowFilter.java /tmp/attention-probe/ScanScheduler.java /tmp/attention-probe/ScreeningCoordinator.java /tmp/attention-probe/TriggerScanner.java /tmp/attention-probe/AttentionProbe.java
python3 - <<'PY'
import zipfile
with zipfile.ZipFile('/tmp/morphe-release.mpp') as z:
 open('/tmp/attention-probe/rowtest/dexin/classes.dex','wb').write(z.read('extensions/reddit.mpe'))
PY
mapfile -t classes < <(find "$work/classes" -name '*.class')
java -Xmx1200m -cp /tmp/light-tools/r8.jar com.android.tools.r8.D8 --min-api 28 --lib /tmp/light-tools/android.jar --output "$work/dexout" "$work/dexin/classes.dex" "${classes[@]}" > "$work/d8.log" 2>&1
python3 - <<'PY'
import zipfile
old='/tmp/attention-probe/synthetic-filter-NOT-USER-PATCH.mpp'; new='/tmp/attention-probe/rowtest/rowtest-NOT-USER-PATCH.mpp'
with zipfile.ZipFile(old) as i, zipfile.ZipFile(new,'w') as o:
 for x in i.infolist():
  o.writestr(x,open('/tmp/attention-probe/rowtest/dexout/classes.dex','rb').read() if x.filename=='extensions/reddit.mpe' else i.read(x.filename))
PY
java -Xmx1800m -jar /tmp/morphe-cli.jar patch /tmp/reddit.xapk -p "$work/rowtest-NOT-USER-PATCH.mpp" --exclusive -e 'EXPERIMENTAL Reddit feed hook probe - NO FILTER OR QUOTA' -o "$work/rowtest-NOT-USER-PATCH.apk" > "$work/patch.log" 2>&1
javac -encoding UTF-8 --release 17 -d "$work/runner" /tmp/attention-probe/DownstreamRunner.java
java -cp /tmp/light-tools/r8.jar com.android.tools.r8.D8 --min-api 26 --output "$work/runnerdex" "$work/runner/DownstreamRunner.class" > "$work/runner-d8.log" 2>&1
adb -s emulator-5554 push "$work/runnerdex/classes.dex" /data/local/tmp/attention-row-runner.dex >/dev/null
adb -s emulator-5554 push "$work/rowtest-NOT-USER-PATCH.apk" /data/local/tmp/attention-row-test.apk >/dev/null
adb -s emulator-5554 logcat -c
adb -s emulator-5554 shell 'CLASSPATH=/data/local/tmp/attention-row-runner.dex:/data/local/tmp/attention-row-test.apk app_process /system/bin DownstreamRunner' > "$work/android.log" 2>&1 || { adb -s emulator-5554 logcat -d -t 1000 -s AndroidRuntime:E | head -45; exit 1; }
cat "$work/android.log"
