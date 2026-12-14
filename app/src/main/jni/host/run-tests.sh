#!/usr/bin/env bash
# Copyright (C) 2026 The Tactus keyboard contributors
#
# SPDX-License-Identifier: GPL-3.0-only
#
# Configure, build, push and run the gesture unit tests on the attached device.
# Any arguments are passed to the test binary, so --gtest_filter=... works:
#
#   app/src/main/jni/host/run-tests.sh
#   app/src/main/jni/host/run-tests.sh --gtest_filter=GestureAlignmentTest.*
#
# See CMakeLists.txt in this directory for why these tests run on the phone rather than on the PC.

set -euo pipefail

# Git Bash rewrites anything that looks like a Unix path in an argument, so /data/local/tmp becomes
# C:/Program Files/Git/data/local/tmp and adb push lands nowhere. It must be off for adb and ON for
# cmake, which is a Windows binary being handed Unix-style source paths -- so this is a prefix on the
# adb calls, not an export.
NOCONV=(env MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL=*)

ABI="${ABI:-arm64-v8a}"
API="${API:-29}"
DEVICE_DIR="/data/local/tmp/tactus-gesture-tests"

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "$here/../../../../.." && pwd)"
build_dir="$repo_root/build/gesture-host-tests/$ABI"

# The SDK location, from the environment or from local.properties, which is where Gradle reads it.
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$sdk" ] && [ -f "$repo_root/local.properties" ]; then
    sdk="$(sed -n 's/^sdk\.dir=//p' "$repo_root/local.properties" | sed 's/\\\\/\//g; s/\\//g')"
fi
[ -n "$sdk" ] || { echo "No SDK: set ANDROID_HOME or put sdk.dir in local.properties." >&2; exit 1; }

cmake_bin="$(ls -d "$sdk"/cmake/*/bin/cmake.exe "$sdk"/cmake/*/bin/cmake 2>/dev/null | tail -1 || true)"
[ -n "$cmake_bin" ] || { echo "No cmake under $sdk/cmake." >&2; exit 1; }
ninja_bin="$(dirname "$cmake_bin")/ninja.exe"
[ -f "$ninja_bin" ] || ninja_bin="$(dirname "$cmake_bin")/ninja"

# The NDK the project pins, not simply the newest installed: a test built against a different NDK
# than the shipping code is testing a different compiler and a different libc++.
ndk_version="$(sed -n 's/.*ndkVersion *= *"\([^"]*\)".*/\1/p' "$repo_root/app/build.gradle.kts" | head -1)"
if [ -n "$ndk_version" ] && [ -d "$sdk/ndk/$ndk_version" ]; then
    ndk="$sdk/ndk/$ndk_version"
else
    ndk="$(ls -d "$sdk"/ndk/* 2>/dev/null | sort -V | tail -1 || true)"
    [ -n "$ndk" ] && echo "warning: ndkVersion $ndk_version not installed; using $(basename "$ndk")" >&2
fi
[ -n "$ndk" ] || { echo "No NDK under $sdk/ndk." >&2; exit 1; }

adb="$sdk/platform-tools/adb.exe"
[ -f "$adb" ] || adb="$sdk/platform-tools/adb"

# One device, chosen explicitly: a phone on both USB and wifi shows up as two transports, and a
# bare adb call would refuse to pick.
serial="${ANDROID_SERIAL:-$("$adb" devices | awk '$2 == "device" { print $1; exit }')}"
[ -n "$serial" ] || { echo "No device attached. Plug the phone in or connect over wifi." >&2; exit 1; }

# A cache configured against another NDK keeps using it, silently, however the arguments change.
if [ -f "$build_dir/CMakeCache.txt" ] \
        && ! grep -qF "ANDROID_NDK:PATH=$ndk" "$build_dir/CMakeCache.txt" 2>/dev/null; then
    echo "NDK changed; reconfiguring from scratch." >&2
    rm -rf "$build_dir"
fi

"$cmake_bin" -S "$here" -B "$build_dir" -G Ninja \
    -DCMAKE_MAKE_PROGRAM="$ninja_bin" \
    -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$ABI" \
    -DANDROID_PLATFORM="android-$API" \
    >/dev/null

"$cmake_bin" --build "$build_dir"

"${NOCONV[@]}" "$adb" -s "$serial" shell "mkdir -p $DEVICE_DIR"
# The local path has to be Windows-shaped for adb.exe, the device path must stay untouched -- so one
# is converted by hand and conversion stays off for the argument that must not be.
binary_win="$(cygpath -w "$build_dir/gesture_host_tests" 2>/dev/null || echo "$build_dir/gesture_host_tests")"
"${NOCONV[@]}" "$adb" -s "$serial" push "$binary_win" "$DEVICE_DIR/" >/dev/null
"${NOCONV[@]}" "$adb" -s "$serial" shell "chmod 755 $DEVICE_DIR/gesture_host_tests"
"${NOCONV[@]}" "$adb" -s "$serial" shell "cd $DEVICE_DIR && ./gesture_host_tests $*"
