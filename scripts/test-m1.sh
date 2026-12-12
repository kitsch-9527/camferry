#!/usr/bin/env bash
set -euo pipefail
serial=${1:?Use a fresh Android emulator}
[[ "$serial" == emulator-* ]]
device() { adb -s "$serial" "$@"; }
host=com.kitsch.gx85sync.qa
if device shell pm list packages | grep -E 'package:(dev.camferry.plugin.|com.kitsch.gx85sync.qa$)'; then
    echo "Use a clean emulator to keep existing installations intact"; exit 1
fi
phase() {
    echo "Running $1"
    local result
    result=$(device shell am instrument -w -e class "com.kitsch.gx85sync.UpgradeTest#$1" "$host.test/androidx.test.runner.AndroidJUnitRunner")
    printf '%s\n' "$result"
    grep -Fq "OK (1 test)" <<<"$result"
}
install() { device install -r "release/$1.apk"; }
install host-9
device install -r m1-tests.apk
if [[ $(device shell getprop ro.build.version.sdk | tr -d '\r') -lt 29 ]]; then
    for permission in READ_EXTERNAL_STORAGE WRITE_EXTERNAL_STORAGE; do
        device shell pm grant "$host" "android.permission.$permission"
    done
fi
for name in demo gx85 sony ezshare; do install "$name-1"; done
phase seed
install host-10
phase upgradedHost
for name in demo gx85 sony ezshare; do install "$name-2"; done
phase upgraded
device uninstall dev.camferry.plugin.ezshare
phase removed
install ezshare-2
phase reinstalled
