#!/usr/bin/env bash
# Run after scripts/test-protocols.sh on a disposable API 26 emulator.
# The test imports two samples per theme, changes the theme and disables automatic checks.
set -euo pipefail
serial=${1:?Pass a disposable emulator serial}
[[ "$serial" == emulator-* ]]
device() { adb -s "$serial" "$@"; }
[[ $(device shell getprop ro.build.version.sdk | tr -d '\r') == 26 ]]
device install -r examples/provider/build/outputs/apk/debug/demo-provider-debug.apk
for theme in light dark; do
    dark=false
    if [[ "$theme" == dark ]]; then dark=true; fi
    dest="build/visual-review/$theme"
    mkdir -p "$dest"
    result=$(device shell am instrument -w -e dark "$dark" -e class com.kitsch.gx85sync.VisualFlowTest \
        com.kitsch.gx85sync.test/androidx.test.runner.AndroidJUnitRunner)
    printf '%s\n' "$result" | tee "$dest/result.txt"
    device exec-out run-as com.kitsch.gx85sync tar -cf - -C cache visual | tar -C "$dest" -xf -
    grep -q 'OK (2 tests)' <<<"$result"
done
