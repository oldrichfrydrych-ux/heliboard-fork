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
#   tools/run-device-tests.sh --restore                         # reinstall the daily build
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
# use, because the tests read the app's own dictionaries and so must run as the app. So when the run
# finishes this builds and installs `optimized` -- the variant CLAUDE.md says belongs on the phone --
# and re-selects the IME. Pass --keep to skip that and leave the test build in place for repeated
# runs, then --restore when you are done.
#
# --expect-dicts=N guards a measurement. Any install that changes versionCode makes the app
# delete every extracted dictionary except *user.dict (AppUpgrade.kt, "clear extracted
# dictionaries"), and versionCode here is the commit count, so a run right after a commit sees
# fewer dictionaries than the phone normally has and measures the wrong thing. This says how many
# the run needs; the script warns when an install has just wiped them and fails the run if a
# report came back with fewer.

set -euo pipefail

# Git Bash rewrites anything that looks like a Unix path in an argument, so /sdcard/... becomes
# C:/Program Files/Git/sdcard/... and the call lands nowhere. It has to be off for the device paths
# and the local paths have to be Windows-shaped instead -- hence a prefix on the adb calls plus
# cygpath on anything local, rather than an export. Same reasoning as jni/host/run-tests.sh.
NOCONV=(env MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL=*)

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "$here/.." && pwd)"
out_dir="$repo_root/build/device-tests"

keep=0
restore_only=0
build=1
expect_dicts=0
filters=()
for arg in "$@"; do
    case "$arg" in
        --keep) keep=1 ;;
        --restore) restore_only=1 ;;
        --no-build) build=0 ;;
        --expect-dicts=*)
            expect_dicts="${arg#*=}"
            case "$expect_dicts" in
                ''|*[!0-9]*) echo "--expect-dicts wants a number, got: $expect_dicts" >&2; exit 2 ;;
            esac
            ;;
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

# Put the build that belongs on this phone back by building `optimized` at the current commit,
# rather than reinstalling the APK that was there before the run.
#
# The older APK cannot be put back at all. versionCode is derived from the commit count, so a build
# made now is numbered higher than anything installed earlier, and Android rejects the downgrade;
# `install -d` waives that only for a debuggable package, and no installable variant of this fork is
# debuggable. The first end-to-end run, on 2026-12-14, died exactly there --
# INSTALL_FAILED_VERSION_DOWNGRADE, 4303 against 4308 -- and left the unminified test build as the
# keyboard. Building `optimized` from the same commit sidesteps it, because both variants derive the
# same versionCode and an equal one is not a downgrade.
restore_daily_build() {
    echo "Building and installing the optimized build..."
    (cd "$repo_root" && ./gradlew :app:assembleOptimized) || return 1
    local apk
    apk="$(ls -t "$repo_root"/app/build/outputs/apk/optimized/*.apk 2>/dev/null | head -1)"
    [ -f "$apk" ] || { echo "No optimized APK built." >&2; return 1; }
    "${dev[@]}" install -r "$(cygpath -w "$apk" 2>/dev/null || echo "$apk")" >/dev/null || return 1
    # Installing over the IME can leave it deselected -- a restore from the Android backup set did
    # exactly that on 2026-12-14 -- so put it back explicitly and say what the phone ended up with.
    "${dev[@]}" shell ime enable "$ime" >/dev/null 2>&1 || true
    "${dev[@]}" shell ime set "$ime" >/dev/null 2>&1 || true
    echo "default_input_method is now: $("${dev[@]}" shell settings get secure default_input_method)"
}

if [ "$restore_only" = 1 ]; then
    restore_daily_build
    exit $?
fi

mkdir -p "$out_dir"

if [ "$build" = 1 ]; then
    echo "Building the instrumented app and test APKs..."
    (cd "$repo_root" && ./gradlew :app:assembleInstrumented :app:assembleInstrumentedAndroidTest)
fi

app_apk="$(ls -t "$repo_root"/app/build/outputs/apk/instrumented/*.apk 2>/dev/null | head -1)"
test_apk="$repo_root/app/build/outputs/apk/androidTest/instrumented/app-instrumented-androidTest.apk"
[ -f "$app_apk" ] || { echo "No instrumented APK built." >&2; exit 1; }
[ -f "$test_apk" ] || { echo "No androidTest APK at $test_apk." >&2; exit 1; }

# Read before and after, because a changed versionCode is exactly what triggers the app's own
# deletion of the extracted dictionaries, and that is invisible until a test reports too few.
installed_version() {
    "${dev[@]}" shell dumpsys package "$pkg" 2>/dev/null | tr -d '\r' \
        | sed -n 's/^ *versionCode=\([0-9]*\).*/\1/p' | head -1
}
version_before="$(installed_version || true)"

# Cleared BEFORE the installs, so the package-replaced wait below cannot match a line left in the
# buffer by an earlier run. The capture further down clears it again and starts from empty.
"${dev[@]}" logcat -c >/dev/null 2>&1 || true

# -r, never a plain install and never an uninstall first: that is the whole point of this script.
echo "Installing (keeping app data)..."
"${dev[@]}" install -r "$(cygpath -w "$app_apk" 2>/dev/null || echo "$app_apk")" >/dev/null
"${dev[@]}" install -r "$(cygpath -w "$test_apk" 2>/dev/null || echo "$test_apk")" >/dev/null
# Captured and matched line by line, NOT `| grep -qx`: grep exits at its first match, adb dies of
# SIGPIPE behind it, and `set -o pipefail` turns a SUCCESSFUL match into status 141 -- so this
# check could abort the run just after installing, claiming the test package is missing when it is
# there. Same trap that made measure-keyboard-show.sh see zero keyboard opens on 2026-12-20.
installed_packages="$("${dev[@]}" shell pm list packages | tr -d '\r')"
case $'\n'"$installed_packages"$'\n' in
    *$'\n'"package:$test_pkg"$'\n'*) : ;;
    *) echo "The test package $test_pkg is not installed after install -r." >&2; exit 1 ;;
esac

# ACTION_MY_PACKAGE_REPLACED kills the app's own process, and it can kill the test run with it.
# SystemBroadcastReceiver.java logs "Package has been replaced" and then, when this IME is NOT the
# current one, calls Process.killProcess on itself so it reloads. The system delivers that broadcast
# after `install -r`, starting the app process to do it -- and if the process it starts is the one
# `am instrument` is running in, the whole run dies with
# "INSTRUMENTATION_RESULT: shortMsg=Process crashed." before a single test reports.
#
# On the phone this never happens: Tactus IS the current IME there, so the receiver logs and returns
# without killing anything, which is why install-then-instrument has always worked and why the race
# stayed invisible. On a bare device or an emulator, where the keyboard is not selected, it is the
# default outcome -- measured on 2026-12-29, where the first run died exactly this way.
#
# So wait for the broadcast to be consumed before starting. A first-ever install sends none at all
# (see the class javadoc), and version_before is empty in exactly that case, so skip the wait there
# rather than sitting out the timeout for nothing.
package_replaced_seen() {
    # Never `| grep -q` here: grep exits at its first match, adb dies of SIGPIPE behind it, and
    # pipefail turns a SUCCESSFUL match into status 141. Same trap as the pm list check above.
    local dump
    dump="$("${dev[@]}" logcat -d -s SystemBroadcastReceiver:I 2>/dev/null | tr -d '\r')"
    case "$dump" in
        *"Package has been replaced"*) return 0 ;;
        *) return 1 ;;
    esac
}

if [ -n "$version_before" ]; then
    echo "Waiting for the package-replaced broadcast..."
    waited=0
    while [ "$waited" -lt 90 ] && ! package_replaced_seen; do
        sleep 3
        waited=$((waited + 3))
    done
    if [ "$waited" -ge 90 ]; then
        echo "  ...not seen in ${waited}s. Starting anyway; if the run dies with"
        echo "  \"Process crashed\" before any test reports, this is why."
    else
        # The receiver kills the process on the line after the one just matched. Let that land here
        # rather than inside the run.
        sleep 3
    fi
fi

version_after="$(installed_version || true)"
dicts_wiped=0
if [ -n "$version_after" ] && [ "$version_before" != "$version_after" ]; then
    dicts_wiped=1
    echo
    echo "Note: versionCode went ${version_before:-none} -> $version_after, so the app has just"
    echo "deleted every extracted dictionary except *user.dict. Bundled ones come back only when the"
    echo "keyboard itself runs and builds a dictionary group for that language."
    if [ "$expect_dicts" -gt 1 ]; then
        echo "This run wants $expect_dicts of them, so open any text field once before trusting it."
        echo "Re-running then costs nothing: the same APK installs without changing versionCode."
    fi
    echo
fi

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
    # A failed restore leaves the unminified test build installed as the keyboard in daily use, so it
    # is reported loudly and fails the run. Quietly swallowing it is how the first end-to-end run
    # managed to finish with exit 0 while the phone was left on the test build.
    if ! restore_daily_build; then
        echo "ERROR: the restore failed -- the instrumented test build is still your keyboard." >&2
        echo "       Retry with: tools/run-device-tests.sh --restore" >&2
        status=1
    fi
else
    echo
    echo "The instrumented build is still installed as your keyboard. To put the normal one back:"
    echo "  tools/run-device-tests.sh --restore"
fi

# A measurement against fewer dictionaries than the phone runs is not a slower or noisier
# measurement, it is a measurement of something else, so it fails the run rather than warning.
# After the restore, never before it: the first version of this check sat earlier and died on a
# grep that matched nothing, which under set -euo pipefail took the whole script down and left the
# test build installed as the keyboard. Hence `|| true` on every step that may legitimately find
# nothing, too.
if [ "$expect_dicts" -gt 0 ]; then
    report="$(ls "$run_dir"/files/*/*.txt 2>/dev/null | head -1 || true)"
    live_count=""
    live=""
    if [ -n "$report" ]; then
        # Two shapes, because the report's sections describe themselves differently: the latency
        # section says "dictionaries live: N", the accuracy one lists them after "dictionaries:".
        live_count="$(sed -n 's/.*dictionaries live: \([0-9][0-9]*\).*/\1/p' "$report" | head -1 || true)"
        if [ -z "$live_count" ]; then
            live="$(sed -n 's/^dictionaries: //p' "$report" | head -1 || true)"
            [ -n "$live" ] && live_count="$(printf '%s' "$live" | tr ',' '\n' | grep -c . || true)"
        fi
    fi
    if [ -z "$live_count" ]; then
        echo "ERROR: the run wanted $expect_dicts dictionaries and no report says how many were live." >&2
        status=1
    else
        echo "Dictionaries live: $live_count${live:+ ($live)}"
        if [ "$live_count" -lt "$expect_dicts" ]; then
            echo "ERROR: the run wanted $expect_dicts and measured against $live_count." >&2
            [ "$dicts_wiped" = 1 ] && echo "       This install wiped them; see the note above." >&2
            echo "       Open a text field so the keyboard extracts the rest, then run this again." >&2
            status=1
        fi
    fi
fi

echo
echo "Outputs: $run_dir"
echo "  instrument.txt  the runner's own output"
echo "  logcat.txt      the full log for the run, reports included (tag TactusAb for the A/B test)"
exit "$status"
