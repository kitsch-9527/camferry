#!/usr/bin/env bash
# Install only same-build Debug APKs on a disposable API 26 emulator.
set -euo pipefail
serial=${1:?Pass an emulator serial}
[[ "$serial" == emulator-* ]]
device() { adb -s "$serial" "$@"; }
[[ $(device shell getprop ro.build.version.sdk | tr -d '\r') == 26 ]]
for apk in app/build/outputs/apk/debug/*.apk plugins/gx85/build/outputs/apk/debug/*.apk \
    plugins/transfer/build/outputs/apk/*/debug/*.apk plugins/sonycam/build/outputs/apk/debug/*.apk app/build/outputs/apk/androidTest/debug/*.apk; do
    device install -r "$apk"
done
for permission in READ_EXTERNAL_STORAGE WRITE_EXTERNAL_STORAGE; do
    device shell pm grant com.kitsch.gx85sync "android.permission.$permission"
done
for attempt in {1..45}; do
    if device shell ip route | grep -q wlan0; then break; fi
    sleep 1
done
result=$(device shell am instrument -w -e class com.kitsch.gx85sync.TransferTest com.kitsch.gx85sync.test/androidx.test.runner.AndroidJUnitRunner)
printf '%s\n' "$result"
grep -Eq 'OK \([1-9][0-9]* tests\)' <<<"$result"
