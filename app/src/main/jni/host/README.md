# Native gesture unit tests

Unit tests for the parts of the gesture policy that are pure functions of their arguments.

```
app/src/main/jni/host/run-tests.sh
app/src/main/jni/host/run-tests.sh --gtest_filter=GestureAlignmentTest.*
```

One command: configure, build for `arm64-v8a`, push to the attached phone, run. About twenty
seconds cold, a couple warm. Arguments are passed through to the test binary.

## They run on the phone, not on this PC

The plan asked for a host build. There is no host C++ toolchain on this machine: the NDK's `clang++`
defaults to `x86_64-w64-windows-gnu` but ships no host libc++, so `#include <cstdio>` fails, and
there is no MSVC or MinGW. Building for `arm64-v8a` with the NDK needs nothing that is not already
installed — the Android SDK carries CMake 3.22.1 and Ninja, and the NDK carries googletest, so
nothing is downloaded and the project's no-network rule holds at build time too.

It also has an advantage a host build would not: the numbers come from the compiler, the standard
library and the ABI that actually ship.

The cost is that unit tests need the phone attached. If that becomes painful, installing MSVC Build
Tools or MinGW would restore a PC-only harness, and `CMakeLists.txt` would need only a different
toolchain — the tests and the sources would not change.

## What it covers, and what it cannot

Covered: `gesture_scoring_params`, `gesture_alignment`, and the free functions extracted from the
weighting and the scoring so that their arithmetic is reachable.

Not covered, and not fixable here:

- anything that needs a `ProximityInfo`. Its only constructor is
  `ProximityInfo(JNIEnv *, …, jintArray, …, jfloatArray)` and the arrays are computed in Java.
- anything that opens a `.dict`, which goes through POSIX `mmap`.

So a whole decode cannot be driven from here. That is what `androidTest` is for, and why all three
of the design's measurement runs are on the device.

## Details worth knowing

- **It uses the NDK the project pins** (`ndkVersion` in `app/build.gradle.kts`), not the newest
  installed, so the tests are built by the same compiler as the shipping code. If that version is
  missing it warns and falls back.
- **C++17**, because `Android.mk` sets no `-std=` and so takes the NDK default, which is 17. The
  NDK's googletest needs at least 14 in any case.
- **Never define `FLAG_DBG` or `FLAG_DO_PROFILE` here.** That branch of `defines.h` includes
  `<execinfo.h>`, which is glibc-only. Without them `ASSERT` compiles to nothing.
- `-Wall -Wextra -Werror` on our own sources. `Android.mk` ends its warning flags with `-w`, which
  switches warnings off for the production build; new code here does not get that.
- The source list in `CMakeLists.txt` is explicit and short. It is not a copy of
  `NativeFileList.mk` — it is a different list for a different purpose, so there is nothing to
  drift from. A file that needs a `JNIEnv` does not belong in it.
- The SDK comes from `ANDROID_HOME`, or from `sdk.dir` in `local.properties`. A worktree does not
  get `local.properties` (it is git-ignored), so copy it in before the first run.
- Override with `ABI=`, `API=` or `ANDROID_SERIAL=` in the environment. A phone on both USB and
  wifi appears as two transports; the script picks the first unless `ANDROID_SERIAL` says otherwise.
