#!/usr/bin/env bash
# Copyright (C) 2026 The Tactus keyboard contributors
#
# SPDX-License-Identifier: GPL-3.0-only
#
# Measure what a per-app theme (F11) costs when the keyboard comes up, and check that switching
# between apps that resolve to the SAME theme costs nothing at all.
#
#   tools/measure-keyboard-show.sh <pkgA> <pkgB> [rounds]
#   tools/measure-keyboard-show.sh cz.seznam.idos:540,980 com.simplemobiletools.notes.pro 12
#
# MUST BE RUN FROM A MACHINE WITH THE PHONE ATTACHED. It drives `adb` and reads frame timings off
# the device; there is nothing it can measure in a container, and it is not part of any Gradle task.
#
# WHY A SCRIPT AND NOT AN INSTRUMENTED TEST: KeyboardSwitcher.onCreateInputView needs `latinIME`
# set through the private initInternal, which only a running IME service calls, so an androidTest
# cannot build the input view at all. Giving it a seam would mean another hunk in LatinIME.java or
# KeyboardSwitcher.kt, and the F11 plan forbids that for a measurement -- those two files are
# already the fork's worst merge risk (CLAUDE.md). So the measurement lives outside the app and
# looks at the keyboard process the way a person experiences it: the frames it actually drew.
#
# WHAT IT MEASURES
#   For each round it brings an app to the front, taps its text field, waits for the IME window,
#   and reads the KEYBOARD process's own frames from `dumpsys gfxinfo <keyboard pkg> framestats`.
#   Frame time is FrameCompleted - IntendedVsync, which is what the user waits through: a flash on
#   switching apps shows up as one long frame, not as a higher median. gfxinfo is reset before each
#   measured open so the ring buffer holds only that open's frames.
#
#   Then it runs the whole thing again with the two apps in the opposite order, as a control, and
#   prints both -- the shape CLAUDE.md uses for its debug/optimized rows. Two runs that disagree
#   mean the order mattered (cache warming, the launcher, whatever ran first), not that one theme
#   is slower.
#
#   It also counts the `ThemeResolver` "theme changed" lines in logcat over the whole run. That is
#   the anti-goal 1 check on the real device: the count must equal the number of THEME changes, not
#   the number of app switches. Two apps configured to the same theme, or two apps with nothing
#   configured, must produce ZERO lines however many times you switch between them -- the gate
#   compares resolved theme names, not packages, so there is nothing to rebuild.
#
# TAP COORDINATES: an app's text field is wherever that app puts it, so pass it as `pkg:x,y`.
# Without coordinates the tap lands in the middle of the screen, which is right for a note-taking
# app and wrong for most else; if the keyboard never comes up, that is the first thing to fix.

set -euo pipefail

usage() {
    sed -n '6,13p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
    exit 2
}

[ $# -ge 2 ] || usage
case "${1:-}" in -h|--help|'') usage ;; esac

spec_a="$1"
spec_b="$2"
rounds="${3:-12}"
case "$rounds" in ''|*[!0-9]*) echo "rounds wants a number, got: $rounds" >&2; exit 2 ;; esac
[ "$rounds" -ge 1 ] || { echo "rounds must be at least 1." >&2; exit 2; }

# Git Bash rewrites anything that looks like a Unix path in an argument, so device paths land
# nowhere. Same prefix, and the same reasoning, as tools/run-device-tests.sh.
NOCONV=(env MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL=*)

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "$here/.." && pwd)"

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$sdk" ] && [ -f "$repo_root/local.properties" ]; then
    sdk="$(sed -n 's/^sdk\.dir=//p' "$repo_root/local.properties" | sed 's/\\\\/\//g; s/\\//g')"
fi
[ -n "$sdk" ] || { echo "No SDK: set ANDROID_HOME or put sdk.dir in local.properties." >&2; exit 1; }
adb="$sdk/platform-tools/adb.exe"
[ -f "$adb" ] || adb="$sdk/platform-tools/adb"
[ -f "$adb" ] || { echo "No adb at $adb." >&2; exit 1; }

# One device, chosen explicitly: a phone on both USB and wifi shows up as two transports and a bare
# adb call would refuse to pick.
serial="${ANDROID_SERIAL:-$("$adb" devices | awk '$2 == "device" { print $1; exit }')}"
[ -n "$serial" ] || { echo "No device attached. Plug the phone in or connect over wifi." >&2; exit 1; }
dev=("${NOCONV[@]}" "$adb" -s "$serial")

# The keyboard's own package, read from the build file rather than hardcoded, with .debug appended
# because every installable variant of this fork carries applicationIdSuffix = ".debug".
app_id="$(sed -n 's/^ *applicationId *= *"\([^"]*\)".*/\1/p' "$repo_root/app/build.gradle.kts" | head -1)"
[ -n "$app_id" ] || { echo "Could not read applicationId from app/build.gradle.kts." >&2; exit 1; }
pkg="$app_id.debug"

"${dev[@]}" shell pm path "$pkg" >/dev/null 2>&1 \
    || { echo "$pkg is not installed on $serial." >&2; exit 1; }

ime="$("${dev[@]}" shell settings get secure default_input_method | tr -d '\r')"
case "$ime" in
    "$pkg"/*) : ;;
    *) echo "WARNING: the selected IME is '$ime', not $pkg -- you would be measuring another keyboard." >&2 ;;
esac

# Screen centre, for a tap with no coordinates of its own.
size="$("${dev[@]}" shell wm size | tr -d '\r' | sed -n 's/.*: *\([0-9]*\)x\([0-9]*\).*/\1 \2/p' | tail -1)"
mid_x="$(( ${size% *} / 2 ))"
mid_y="$(( ${size#* } / 2 ))"

pkg_of()  { printf '%s' "${1%%:*}"; }
tap_x_of() { local c="${1#*:}"; [ "$c" = "$1" ] && { printf '%s' "$mid_x"; return; }; printf '%s' "${c%%,*}"; }
tap_y_of() { local c="${1#*:}"; [ "$c" = "$1" ] && { printf '%s' "$mid_y"; return; }; printf '%s' "${c#*,}"; }

for spec in "$spec_a" "$spec_b"; do
    p="$(pkg_of "$spec")"
    "${dev[@]}" shell pm path "$p" >/dev/null 2>&1 || { echo "$p is not installed on $serial." >&2; exit 1; }
done

ime_shown() {
    "${dev[@]}" shell dumpsys input_method 2>/dev/null | tr -d '\r' | grep -q 'mInputShown=true'
}

hide_keyboard() {
    # Back dismisses the IME window first, so this leaves the app in front without a keyboard. Poll
    # rather than sleep a fixed time: a round that starts with the keyboard still up measures the
    # second half of the previous open.
    local i
    "${dev[@]}" shell input keyevent 4 >/dev/null 2>&1 || true
    for i in $(seq 1 20); do ime_shown || return 0; sleep 0.2; done
    return 0
}

# One measured open: app to the front, field tapped, keyboard waited for, frames read back.
# Prints one frame time in milliseconds per line.
open_once() {
    local spec="$1" p x y i
    p="$(pkg_of "$spec")"; x="$(tap_x_of "$spec")"; y="$(tap_y_of "$spec")"

    "${dev[@]}" shell monkey -p "$p" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 \
        || { echo "Could not start $p." >&2; return 1; }
    sleep 1
    hide_keyboard

    # Reset AFTER the app is up and before the tap, so the ring buffer holds this open's frames and
    # not the app launch's.
    "${dev[@]}" shell dumpsys gfxinfo "$pkg" reset >/dev/null 2>&1 || true
    "${dev[@]}" shell input tap "$x" "$y" >/dev/null 2>&1 || true

    for i in $(seq 1 25); do ime_shown && break; sleep 0.2; done
    if ! ime_shown; then
        echo "  (keyboard did not come up in $p -- wrong tap coordinates? pass $p:x,y)" >&2
        return 1
    fi
    sleep 0.3  # let the last frames of the show animation land in the buffer

    # framestats is CSV: Flags,IntendedVsync,...,FrameCompleted (14 columns, nanoseconds). Flags
    # non-zero marks a frame HWUI itself says not to judge (first draw after a reset, window
    # layout), so those rows are dropped rather than counted as jank.
    "${dev[@]}" shell dumpsys gfxinfo "$pkg" framestats 2>/dev/null | tr -d '\r' \
        | awk -F, 'NF >= 14 && $1 == 0 && $14 > $2 { printf "%.2f\n", ($14 - $2) / 1000000 }'
}

stats() {
    sort -g | awk '
        { v[NR] = $1 }
        END {
            if (NR == 0) { print "no frames"; exit }
            m = (NR % 2) ? v[(NR + 1) / 2] : (v[NR / 2] + v[NR / 2 + 1]) / 2
            printf "median %6.2f ms   worst %6.2f ms   (%d frames)\n", m, v[NR], NR
        }'
}

# One run: `rounds` alternations between the two apps, in the order given.
run_pair() {
    local first="$1" second="$2" label="$3" i out_first out_second
    out_first="$(mktemp)"; out_second="$(mktemp)"
    echo
    echo "$label"
    for i in $(seq 1 "$rounds"); do
        printf '  round %d/%d\r' "$i" "$rounds"
        open_once "$first"  >> "$out_first"  || true
        open_once "$second" >> "$out_second" || true
    done
    printf '                    \r'
    printf '  %-40s %s' "$(pkg_of "$first")" "$(stats < "$out_first")"
    printf '  %-40s %s' "$(pkg_of "$second")" "$(stats < "$out_second")"
    rm -f "$out_first" "$out_second"
}

echo "device:    $serial"
echo "keyboard:  $pkg"
echo "rounds:    $rounds per app per run"

"${dev[@]}" logcat -c >/dev/null 2>&1 || true

run_pair "$spec_a" "$spec_b" "Run 1: $(pkg_of "$spec_a") then $(pkg_of "$spec_b")"
run_pair "$spec_b" "$spec_a" "Run 2 (control, reversed order): $(pkg_of "$spec_b") then $(pkg_of "$spec_a")"

# The anti-goal 1 check. ThemeResolver logs one line per rebuild-worthy change of the resolved
# theme name, and nothing at all when the name stays put.
changes="$("${dev[@]}" logcat -d -s ThemeResolver:I 2>/dev/null | tr -d '\r' | grep -c 'theme changed' || true)"
switches=$(( rounds * 4 ))
echo
echo "app switches:   $switches"
echo "theme changes:  $changes   (ThemeResolver \"theme changed\" lines)"
echo
if [ "$changes" -eq 0 ]; then
    echo "No theme change at all: right when the two apps resolve to the same theme, or when neither"
    echo "has one configured. Wrong if you configured different themes -- then the hook is not firing."
else
    echo "Expect one line per THEME change, not per app switch. More than $switches, or a count that"
    echo "tracks the switches when both apps share a theme, means the gate is rebuilding needlessly."
fi
