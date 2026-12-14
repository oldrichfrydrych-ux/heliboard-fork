# Copyright (C) 2026 The Tactus keyboard contributors
#
# SPDX-License-Identifier: GPL-3.0-only
#
# A gtest build for the parts of the gesture policy that are pure functions of their arguments.
#
# It builds for the DEVICE, not for this PC, and run-tests.sh pushes and runs it over adb. That is
# not the shape the plan first asked for: there is no host C++ toolchain on this machine (the NDK's
# clang defaults to x86_64-w64-windows-gnu but ships no host libc++, and there is no MSVC or MinGW),
# so a Windows binary cannot be produced without installing one. Building for arm64 with the NDK
# needs nothing that is not already installed, and it has an advantage the host build would not
# have: the numbers come from the compiler and ABI that ship.
#
# What it covers: gesture_scoring_params, gesture_alignment, and the free functions extracted from
# the weighting and the scoring. What it cannot cover: anything touching ProximityInfo (its only
# constructor wants a JNIEnv and Java-computed arrays) or a .dict (POSIX mmap). Those are measured
# on the device through androidTest instead.
#
# Do not define FLAG_DBG or FLAG_DO_PROFILE here. That branch of defines.h includes <execinfo.h>.

cmake_minimum_required(VERSION 3.22)
project(gesture_host_tests CXX)

# 17, to match what the shipping build actually uses: Android.mk sets no -std=, so ndk-build takes
# the NDK's default, which for r28 is C++17. The NDK's googletest needs at least 14 as well.
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

get_filename_component(JNI_ROOT "${CMAKE_CURRENT_LIST_DIR}/.." ABSOLUTE)

# googletest as the installed NDK ships it -- no download, so this honours the project's
# no-network rule even at build time.
if(NOT DEFINED GTEST_DIR)
    set(GTEST_DIR "${CMAKE_ANDROID_NDK}/sources/third_party/googletest")
endif()
if(NOT EXISTS "${GTEST_DIR}/src/gtest-all.cc")
    message(FATAL_ERROR "googletest not found at ${GTEST_DIR}. Pass -DGTEST_DIR=<path>.")
endif()

add_library(gtest_ndk STATIC
    "${GTEST_DIR}/src/gtest-all.cc"
    "${GTEST_DIR}/src/gtest_main.cc"
)
target_include_directories(gtest_ndk PUBLIC "${GTEST_DIR}/include")
target_include_directories(gtest_ndk PRIVATE "${GTEST_DIR}")

# Every file here must be reachable without a JNIEnv and without POSIX mmap. A file that needs
# either belongs in androidTest, not in this list.
add_executable(gesture_host_tests
    "${JNI_ROOT}/src/suggest/policyimpl/gesture/gesture_scoring_params.cpp"
    "${JNI_ROOT}/tests/suggest/policyimpl/gesture/gesture_scoring_params_test.cpp"
    "${JNI_ROOT}/tests/suggest/policyimpl/gesture/gesture_alignment_test.cpp"
    "${JNI_ROOT}/tests/suggest/policyimpl/gesture/gesture_dominance_test.cpp"
    "${JNI_ROOT}/tests/suggest/policyimpl/gesture/gesture_omission_test.cpp"
    "${JNI_ROOT}/tests/suggest/policyimpl/gesture/gesture_traversal_test.cpp"
    "${JNI_ROOT}/tests/suggest/policyimpl/gesture/gesture_weighting_test.cpp"
    "${JNI_ROOT}/tests/suggest/policyimpl/gesture/gesture_scoring_test.cpp"
)
target_include_directories(gesture_host_tests PRIVATE "${JNI_ROOT}/src")
# -Werror on OUR sources, but gesture_traversal.cpp reaches dic_node.h and with it a pile of
# upstream AOSP headers that do not build warning-clean (unused parameters, a deprecated implicit
# copy constructor). Those are not ours to fix -- editing them would break the upstream merge this
# fork is built to keep. --system-header-prefix marks the upstream subtrees as system headers, so
# their warnings are silent while every warning in suggest/policyimpl/gesture/ is still an error.
# Blanket SYSTEM on the whole include path would have covered our own headers too, and
# gesture_alignment.h is header-only: its warnings are exactly the ones worth keeping.
target_compile_options(gesture_host_tests PRIVATE -Wall -Wextra -Werror
    --system-header-prefix=suggest/core/
    --system-header-prefix=utils/)
target_link_libraries(gesture_host_tests gtest_ndk)
