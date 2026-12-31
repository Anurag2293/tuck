#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
serial=${1:?Pass an emulator serial}
[[ "$serial" =~ ^emulator-[0-9]+$ ]] || exit 2
device() { adb -s "$serial" "$@"; }
[[ "$(device shell getprop ro.kernel.qemu)" == 1 ]] || exit 2
./build.sh test
device install -r build/test/tuck.apk
device shell pm clear dev.anurag.tuck.test
device logcat -c
run=$(uuidgen)
device shell am start -W -n dev.anurag.tuck.test/dev.anurag.tuck.Tests --es run "$run"
for i in {1..240}; do
    result=$(device logcat -d -s TuckTests | tail -1)
    if device logcat -d -s TuckTests | grep -q "$run FAIL"; then break; fi
    if [[ "$result" == *"$run PASS"* ]]; then echo "$result"; exec python3 -u tests/capture.py "$serial" ${2:+"$2"}; fi
    sleep 0.25
done
device logcat -d -s TuckTests AndroidRuntime | tail -40
exit 1
