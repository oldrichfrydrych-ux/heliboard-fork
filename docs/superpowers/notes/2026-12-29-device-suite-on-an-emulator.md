# The device suite on an emulator in a cloud container, 2026-12-29

The androidTest suite had not run since the audit of PR #80, and the phone is not reachable from a
cloud session: all three of the machine's Remote Control folders answer `not_available`, so there is
nothing to attach and no adb to drive. This ran the suite on an emulator inside the container
instead, and reproduces #80's figures exactly: **11 tests, 7 passed, 3 failed, 1 skipped.**

## Getting an emulator to run with no KVM

The container has no nested virtualisation -- `emulator -accel-check` answers *KVM requires a CPU
that supports vmx or svm* -- and modern emulator builds refuse `-accel off` outright. The escape
hatch is in the refusal itself:

```
ANDROID_I_WANT_MY_TCG=yes emulator -avd <avd> -no-window -no-audio -no-boot-anim \
    -gpu swiftshader_indirect -accel off -no-snapshot -memory 3072 -cores 4
```

`system-images;android-35;aosp_atd;x86_64` -- AOSP ATD, the stripped image meant for automated
tests -- booted under QEMU TCG in **about nine minutes** on four cores. `adb devices` says `device`
long before that: `sys.boot_completed` is the property to wait on, and `init.svc.bootanim` says
nothing when `-no-boot-anim` is passed.

Three things went wrong first, and each is worth knowing:

- **`INSTALL_FAILED_NO_MATCHING_ABIS`.** The APK carries `arm64-v8a` alone. `app/build.gradle.kts`
  already answers this: `-PallAbis` exists "for CI artifacts and for an emulator, which is usually
  x86_64". Build the instrumented pair with it.
- **`cmd: Can't find service: package`** means the install started before the system was up, not
  that anything is broken. Wait for `sys.boot_completed`.
- **The first run killed itself.** `INSTRUMENTATION_RESULT: shortMsg=Process crashed.`, and the
  logcat reads `SystemBroadcastReceiver: Killing my process`. The app kills its own process on
  `MY_PACKAGE_REPLACED` so it reloads; when `install -r` and `am instrument` follow each other
  within seconds, that broadcast lands in the middle of the run. `tools/run-device-tests.sh` does
  exactly that in sequence. Running `am instrument` separately, over an already-installed pair,
  avoids it -- and so would a pause after the install.

## What the run says

| | test | |
|---|---|---|
| pass | `NgramDictOnDeviceTest` x 4 | bigram ranking, score anchored on the target's unigram, a low unigram still carrying its bigrams, a non-main dictionary beside the main one |
| pass | `PersonalWordsOnDeviceTest` | a learned word reaches the swipe vocabulary; really writes and reads back |
| pass | `SwipeContextLookupOnDeviceTest` | measured, 500 rounds after 50 warm-up |
| **pass, measured nothing** | `SwipeDecodeOnDeviceTest` | returned early with no fixtures -- fixed in this commit |
| fail | `SourcedIndexOnDeviceTest` | no Czech dictionary at `files/dicts/cs/main_user.dict` |
| fail | `SwipeIndexOnDeviceTest` | no `.dict` in `files/swipe` |
| fail | `ExportUserHistoryTest` | `history dictionaries present: []` |
| skip | `InstallCzechDictTest` | assumption: push `ngram_cs.dict` first |

The four that did not decide need data that is on the phone and deliberately not in this public
repository: the hand-added Czech dictionary, the learned history, the recorded gestures
(`index.bin`, `gestures.json`) and `ngram_cs.dict`. An emulator cannot settle them, here or in #80.

**The one silent pass is the finding.** `SwipeDecodeOnDeviceTest` guarded its fixtures with a bare
`return`, so a bare device reported a green measurement test that measured nothing -- the same trap
`2026-12-20-on-device-suite-real-fixtures.md` was written about, which `SwipeIndexOnDeviceTest` has
asserted against ever since. It now asserts too, with the same message. A bare device is meant to go
red there. No unit test covers this: the change is a test's own guard, and what it guards against is
the absence of a file on a device.

**Checked on the same emulator, after the fix.** The one class on its own, fixtures still absent:
`Tests run: 1, Failures: 1`, `java.lang.AssertionError: no index.bin and gestures.json in
/data/user/0/cz.olda.keyboard.debug/files/swipe` at `SwipeDecodeOnDeviceTest.kt:47`. In the run
above, before the change, that same test on that same bare device reported a pass.

## The script waits for that broadcast now

`tools/run-device-tests.sh` clears logcat before the installs and, when a version was already
installed, waits for `SystemBroadcastReceiver`'s "Package has been replaced" before starting the
run, then gives the receiver three seconds to finish killing the process. A first-ever install sends
no such broadcast at all, and `version_before` is empty in exactly that case, so the wait is skipped
there instead of sitting out a 90 s timeout.

Both halves were exercised on this emulator:

- **First install** (`versionCode none -> 25680`, no broadcast): the wait was skipped and the whole
  suite ran to a verdict -- 11 tests, 5 failures -- where the same script had died with "Process
  crashed." before a single test reported.
- **Reinstall of the same APK** (`version_before` set, broadcast sent): "Waiting for the
  package-replaced broadcast..." printed, the wait matched rather than timing out, and
  `NgramDictOnDeviceTest` came back `OK (4 tests)`. The run's own logcat holds **no** "Killing my
  process" line, because the kill now happens before the capture starts.

On the phone none of this fires: the receiver only kills when the IME is not the current one, and
there Tactus is. The cost there is one `logcat -d` and a few seconds.

That second run also failed `PersonalWordsOnDeviceTest` ("not what the keyboard writes: []"), which
had passed earlier the same day. **Not a regression**: a changed versionCode makes the app delete
every extracted dictionary but `*user.dict`, and this emulator's data directory was fresh, so there
was no learned-word directory to find. The script's own note about that is printed right above it.

## The numbers, and why not to quote them

`context-lookup-report.txt` came back real -- per gesture median 913 us, p95 28 203 us; per lookup
median 114 us; 8 lookups a round, 500 rounds. **These are not performance figures.** QEMU TCG is
software CPU emulation, several times slower than the phone and with a different timing profile
altogether. The report says the code path runs and returns sane values, nothing about the 50 ms
budget. Every latency figure worth quoting still comes from the OnePlus.

## Reproducing it

```
ANDROID_HOME=/path/to/sdk sdkmanager "emulator" "system-images;android-35;aosp_atd;x86_64"
avdmanager create avd -n tactus-atd -k "system-images;android-35;aosp_atd;x86_64" -d pixel_6
ANDROID_I_WANT_MY_TCG=yes emulator -avd tactus-atd -no-window -no-audio -no-boot-anim \
    -gpu swiftshader_indirect -accel off -no-snapshot -memory 3072 -cores 4 &
adb wait-for-device; until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ]; do sleep 20; done
./gradlew -PallAbis :app:assembleInstrumented :app:assembleInstrumentedAndroidTest
bash tools/run-device-tests.sh --no-build --keep    # installs; its instrument step dies, see above
adb shell am instrument -w -r cz.olda.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner
```

The reports land in `/storage/emulated/0/Android/data/cz.olda.keyboard.debug/files/`. Nothing here
touches the phone, and nothing in the container survives the session.
