#!/usr/bin/env bash
# Copyright (C) 2026 The Tactus keyboard contributors
#
# SPDX-License-Identifier: GPL-3.0-only
#
# Run the instrumented (androidTest) suite on the attached phone WITHOUT letting Gradle uninstall
# the app afterwards.
#
#   tools/run-device-tests.sh                                   # the whole androidTest suite
#   tools/run-device-tests.sh helium314.keyboard.swipe.GesturePolicyAbTest
#   tools/run-device-tests.sh --keep ...GesturePolicyAbTest     # leave the test build installed
#   tools/run-device-tests.sh --restore                         # put the backed-up APK back
#
# WHY THIS EXISTS, and why `./gradlew connectedInstrumentedAndroidTest` must not be used here:
# AGP's connected-test task uninstalls the app when it finishes. The uninstall takes the app's data
# with it -- /data/data and /sdcard/Android/data/<pkg> both -- and this phone is the daily driver,
# so that data is real: keyboard settings, every text-expander snippet, and any hand-added
# dictionary. It cost exactly that twice, on 2026-11-29 and again on 2026-12-14, and the second
# time it also destroyed the A/B report the run had just produced, because the report is written
# under getExternalFilesDir() and that is inside the directory the uninstall removes. The logcat
# copy was gone too, having rolled over before anyone thought to look.
#
# So this script installs with `adb install -r`, which keeps the data, runs the tests with
# `am instrument` directly, and never calls `adb uninstall` or any Gradle connected-test task.
# It also saves the artifacts off the phone BEFORE anything else can take them: logcat is captured
# to a local file for the whole run rather than read back afterwards.
#
# One thing it cannot avoid: the instrumented variant installs *over* the keyboard you actually
# use, because the tests read the app's own dictionaries and so must run as the app. By default the
# previously installed APK is pulled off the phone first and put back when the run finishes; pass
# --keep to skip that and leave the test build in place for repeated runs.

set -euo pipefail

# Git Bash rewrites anything that looks like a Unix path in an argument, so /sdcard/... becomes
# C:/Program Files/Git/sdcard/... and the call lands nowhere. It has to be off for the device paths
# and the local paths have to be Windows-shaped instead -- hence a prefix on the adb calls plus
# cygpath on anything local, rather than an export. Same reasoning as jni/host/run-tests.sh.
NOCONV=(env MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL=*)

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "$here/.." && pwd)"
out_dir="$repo_root/build/device-tests"
backup_dir="$out_dir/installed-apk-backup"

keep=0
restore_only=0
build=1
filters=()
for arg in "$@"; do
    case "$arg" in
        --keep) keep=1 ;;
        --restore) restore_only=1 ;;
        --no-build) build=0 ;;
        -*) echo "Unknown option: $arg" >&2; exit 2 ;;
        *) filters+=("$arg") ;;
    esac
done

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$sdk" ] && [ -f "$repo_root/local.properties" ]; then
    sdk="$(sed -n 's/^sdk\.dir=//p' "$repo_root/local.properties" | sed 's/\\\\/\//g; s/\\//g')"
fi
[ -n "$sdk" ] || { echo "No SDK: set ANDROID_HOME or put sdk.dir in local.properties." >&2; exit 1; }
adb="$sdk/platform-tools/adb.exe"
[ -f "$adb" ] || adb="$sdk/platform-tools/adb"

# One device, chosen explicitly: a phone on both USB and wifi shows up as two transports and a bare
# adb call would refuse to pick.
serial="${ANDROID_SERIAL:-$("$adb" devices | awk '$2 == "device" { print $1; exit }')}"
[ -n "$serial" ] || { echo "No device attached. Plug the phone in or connect over wifi." >&2; exit 1; }
dev=("${NOCONV[@]}" "$adb" -s "$serial")

# applicationId from the build file, with .debug appended because every installable variant here --
# instrumented included -- carries applicationIdSuffix = ".debug". Read rather than hardcoded so a
# rename of the application id does not leave this script instrumenting a package that is not there.
app_id="$(sed -n 's/^ *applicationId *= *"\([^"]*\)".*/\1/p' "$repo_root/app/build.gradle.kts" | head -1)"
[ -n "$app_id" ] || { echo "Could not read applicationId from app/build.gradle.kts." >&2; exit 1; }
pkg="$app_id.debug"
test_pkg="$pkg.test"
runner="androidx.test.runner.AndroidJUnitRunner"
ime="$pkg/helium314.keyboard.latin.LatinIME"

restore_backup() {
    local apks=("$backup_dir"/*.apk)
    [ -e "${apks[0]}" ] || { echo "No backed-up APK in $backup_dir -- nothing to restore." >&2; return 1; }
    echo "Restoring the APK that was installed before the run..."
    local win=()
    for a in "${apks[@]}"; do win+=("$(cygpath -w "$a" 2>/dev/null || echo "$a")"); done
    # install-multiple covers a split install; for the single universal APK this project builds it
    # behaves the same as install -r.
    "${dev[@]}" install-multiple -r "${win[@]}" >/dev/null
    # Installing over the IME can leave it deselected -- a restore from the Android backup set did
    # exactly that on 2026-12-14 -- so put it back explicitly and say what the phone ended up with.
    "${dev[@]}" shell ime enable "$ime" >/dev/null 2>&1 || true
    "${dev[@]}" shell ime set "$ime" >/dev/null 2>&1 || true
    echo "default_input_method is now: $("${dev[@]}" shell settings get secure default_input_method)"
}

if [ "$restore_only" = 1 ]; then
    restore_backup
    exit $?
fi

mkdir -p "$out_dir" "$backup_dir"

# Back the installed APK up before replacing it, so the daily-driver build can be put back without
# a download or a rebuild. pm path can list several paths for a split install; take them all.
if [ "$keep" = 0 ]; then
    paths="$("${dev[@]}" shell pm path "$pkg" 2>/dev/null | sed 's/^package://' | tr -d '\r' || true)"
    if [ -n "$paths" ]; then
        rm -f "$backup_dir"/*.apk
        backup_win="$(cygpath -w "$backup_dir" 2>/dev/null || echo "$backup_dir")"
        while read -r p; do
            [ -n "$p" ] || continue
            "${dev[@]}" pull "$p" "$backup_win" >/dev/null
        done <<< "$paths"
        echo "Backed up the installed APK to $backup_dir"
    else
        echo "warning: $pkg is not installed, so there is nothing to restore afterwards." >&2
        keep=1
    fi
fi

if [ "$build" = 1 ]; then
    echo "Building the instrumented app and test APKs..."
    (cd "$repo_root" && ./gradlew :app:assembleInstrumented :app:assembleInstrumentedAndroidTest)
fi

app_apk="$(ls -t "$repo_root"/app/build/outputs/apk/instrumented/*.apk 2>/dev/null | head -1)"
test_apk="$repo_root/app/build/outputs/apk/androidTest/instrumented/app-instrumented-androidTest.apk"
[ -f "$app_apk" ] || { echo "No instrumented APK built." >&2; exit 1; }
[ -f "$test_apk" ] || { echo "No androidTest APK at $test_apk." >&2; exit 1; }

# -r, never a plain install and never an uninstall first: that is the whole point of this script.
echo "Installing (keeping app data)..."
"${dev[@]}" install -r "$(cygpath -w "$app_apk" 2>/dev/null || echo "$app_apk")" >/dev/null
"${dev[@]}" install -r "$(cygpath -w "$test_apk" 2>/dev/null || echo "$test_apk")" >/dev/null
"${dev[@]}" shell pm list packages | tr -d '\r' | grep -qx "package:$test_pkg" \
    || { echo "The test package $test_pkg is not installed after install -r." >&2; exit 1; }

stamp="$(date +%Y-%m-%d-%H%M%S)"
run_dir="$out_dir/$stamp"
mkdir -p "$run_dir"

# Capture logcat for the whole run into a local file. Reading it back afterwards is what failed on
# 2026-12-14: the buffer had already rolled over by the time anyone asked for it.
"${dev[@]}" logcat -c >/dev/null 2>&1 || true
"${dev[@]}" logcat -v time > "$run_dir/logcat.txt" &
logcat_pid=$!
# shellcheck disable=SC2064
trap "kill $logcat_pid 2>/dev/null || true" EXIT

instrument_args=()
for f in "${filters[@]}"; do instrument_args+=(-e class "$f"); done

echo "Running the instrumented suite..."
set +e
"${dev[@]}" shell am instrument -w -r "${instrument_args[@]}" "$test_pkg/$runner" \
    | tr -d '\r' | tee "$run_dir/instrument.txt"
status=${PIPESTATUS[0]}
set -e

# am instrument exits 0 even when tests fail -- the verdict is only in its output -- so a run that
# went red would otherwise be reported as a pass. Read the verdict rather than the exit code, and
# treat "neither verdict present" as a failure too, since that means the suite did not finish.
if grep -q "^OK (" "$run_dir/instrument.txt"; then
    :
elif grep -qE "^(FAILURES!!!|INSTRUMENTATION_RESULT: shortMsg)" "$run_dir/instrument.txt"; then
    status=1
elif [ "$status" = 0 ]; then
    echo "warning: no OK or FAILURES line in the runner output; treating the run as failed." >&2
    status=1
fi

kill "$logcat_pid" 2>/dev/null || true

# Pull whatever the tests wrote under getExternalFilesDir() before anything can remove it.
reports="/sdcard/Android/data/$pkg/files"
if "${dev[@]}" shell "test -d $reports" 2>/dev/null; then
    "${dev[@]}" pull "$reports" "$(cygpath -w "$run_dir" 2>/dev/null || echo "$run_dir")" >/dev/null 2>&1 \
        && echo "Pulled the on-device reports into $run_dir/files"
fi

if [ "$keep" = 0 ]; then
    restore_backup || true
else
    echo
    echo "The instrumented build is still installed as your keyboard. To put the normal one back:"
    echo "  tools/run-device-tests.sh --restore"
fi

echo
echo "Outputs: $run_dir"
echo "  instrument.txt  the runner's own output"
echo "  logcat.txt      the full log for the run, reports included (tag TactusAb for the A/B test)"
exit "$status"
