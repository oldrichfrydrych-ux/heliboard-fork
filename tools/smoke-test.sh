#!/usr/bin/env bash
# Copyright (C) 2026 The Tactus keyboard contributors
#
# SPDX-License-Identifier: GPL-3.0-only
#
# Does this APK start? Run it on the file that is about to be released, in an emulator:
#
#   tools/smoke-test.sh app/build/outputs/apk/optimized/TactusKeyboard_....apk
#
# The unit suite runs unshrunk classes on a computer, and lint reads the sources. Neither ever starts
# what is installed, so an APK that dies at its first line passes both. This installs it, opens the
# settings, opens the keyboard over a text field, opens it once more in a process of its own, and
# fails if the app crashed, hung or is not on the screen.
#
# Only on an emulator, ever: it selects the keyboard and stops it by force. The emulator needs an APK
# with its own ABI, which for x86_64 means building with -PallAbis.

set -euo pipefail

apk="${1:-}"
[ -f "$apk" ] || { echo "Usage: tools/smoke-test.sh <apk>" >&2; exit 2; }

# Git Bash turns /sdcard/... into C:/Program Files/Git/sdcard/..., see run-device-tests.sh.
if command -v cygpath >/dev/null; then apk="$(cygpath -m "$apk")"; fi
export MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL='*'

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$sdk" ] && [ -f "$repo_root/local.properties" ]; then
    sdk="$(sed -n 's/^sdk\.dir=//p' "$repo_root/local.properties" | tr -d '\r' | sed 's/\\\\/\//g; s/\\//g')"
fi
[ -n "$sdk" ] || { echo "No SDK: set ANDROID_HOME or put sdk.dir in local.properties." >&2; exit 1; }
adb="$sdk/platform-tools/adb.exe"
[ -f "$adb" ] || adb="$sdk/platform-tools/adb"

serial="${ANDROID_SERIAL:-$("$adb" devices | tr -d '\r' | awk '$2 == "device" && $1 ~ /^emulator-/ { print $1; exit }')}"
case "$serial" in
    emulator-*) ;;
    '') echo "No emulator is running." >&2; exit 1 ;;
    *) echo "$serial is not an emulator, and this would take over its keyboard." >&2; exit 1 ;;
esac
dev() { "$adb" -s "$serial" "$@"; }

package="$(sed -n 's/^ *applicationId = "\(.*\)".*/\1/p' "$repo_root/app/build.gradle.kts" | head -1).debug"
ime="$package/helium314.keyboard.latin.LatinIME"

fail() {
    echo "FAILED: $*" >&2
    echo "The selected keyboard: $(dev shell settings get secure default_input_method)" >&2 || true
    dev logcat -b crash -d >&2 || true
    exit 1
}

# The crash buffer also holds what other apps did, so only this package counts.
crashed() {
    dev logcat -b crash -d | tr -d '\r' | grep -qE "Process: $package|>>> $package" && return 0
    dev logcat -b events -d | tr -d '\r' | grep "am_anr" | grep -qF "$package"
}

wait_for() { # what, seconds, command...
    local what="$1" seconds="$2"; shift 2
    local until=$((SECONDS + seconds))
    while [ "$SECONDS" -lt "$until" ]; do
        crashed && fail "it crashed or hung before: $what"
        "$@" && { echo "ok: $what"; return 0; }
        sleep 1
    done
    fail "not within $seconds s: $what"
}

alive() { [ -n "$(dev shell pidof "$package" | tr -d '\r')" ]; }
# Drawn, not only asked for: the input method window belongs to this package and is visible.
keyboard_shown() {
    alive && dev shell dumpsys input_method | grep -q "mInputShown=true" && return 0
    # the form puts the cursor in a field by itself, but not on every version of Android
    local where
    where="$(dev shell 'uiautomator dump /sdcard/smoke.xml >/dev/null 2>&1; cat /sdcard/smoke.xml' | tr '>' '\n' |
        grep 'android.widget.EditText' | head -1 | sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p')" || true
    # shellcheck disable=SC2086 # four numbers
    set -- $where
    [ $# -eq 4 ] && dev shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2))
    return 1
}
# Fails while Android has not yet noticed what was installed, which on a busy machine takes a moment.
keyboard_enabled() { dev shell ime enable "$ime" >/dev/null 2>&1; }
keyboard_selected() { dev shell settings get secure default_input_method | grep -qF "$package/"; }
settings_shown() {
    dev shell dumpsys activity activities | grep -E "ResumedActivity" | grep -qF "$package/"
}
open_field() {
    dev shell am start -W --activity-clear-task -a android.intent.action.INSERT -t vnd.android.cursor.dir/contact >/dev/null
}

dev wait-for-device
dev install -r "$apk" || fail "it does not install"
dev logcat -b all -c || true
# An emulator has a hardware keyboard, and Android then keeps the one on the screen away.
dev shell settings put secure show_ime_with_hard_keyboard 1
# A slow emulator says "System UI isn't responding" over everything. What this app does is in the logs.
dev shell settings put global hide_error_dialogs 1
wait_for "Android knows the keyboard" 60 keyboard_enabled
dev shell ime set "$ime" >/dev/null

dev shell am start -W -n "$package/helium314.keyboard.settings.SettingsActivity" >/dev/null
wait_for "the settings are open" 30 settings_shown
open_field
wait_for "the keyboard is open" 60 keyboard_shown

# Android starts it like this after a restart: the keyboard first, with nothing having been opened.
dev shell am force-stop "$package"
# Android puts another keyboard in the place of one that was stopped by force, on a busy machine only
# after a moment. Selected before that, this one would be replaced again.
for _ in $(seq 20); do keyboard_selected || break; sleep 1; done
dev shell ime enable "$ime" >/dev/null
dev shell ime set "$ime" >/dev/null
open_field
wait_for "the keyboard is open in a new process" 60 keyboard_shown

sleep 5 # what is loaded in the background has its chance to fail as well
crashed && fail "it crashed or hung after it was shown"
alive || fail "it is no longer running"
echo "It starts: $(basename "$apk")"
