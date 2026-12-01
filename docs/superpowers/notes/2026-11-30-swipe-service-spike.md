# Can the index build run in a foreground service? — spike

**Status: partly answered. The decisive question is still open**, because it cannot be answered
without the keyboard enabled as an input method on the phone.

Device: OnePlus CPH2493 (`adb-FQAUKJPJVOKZVW8H`), Android 16. App: `cz.olda.keyboard.debug`,
targetSdk 37, minSdk 21.

## What the service declares

`specialUse`, not `dataSync` or `shortService`:

- `shortService` caps at roughly three minutes; the measured walk is **275 seconds for one
  dictionary**, so it would be killed partway on a single Czech dictionary.
- `dataSync` is runtime-capped from API 35 and Android steers new code towards user-initiated data
  transfer jobs. An on-device index build is neither a data transfer nor user-initiated in that
  sense.
- `specialUse` fits, with `PROPERTY_SPECIAL_USE_FGS_SUBTYPE = swipe_index_build`. Google Play's
  justification review for `specialUse` does not apply: this app is never published (`CLAUDE.md`).

Permissions added: `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_SPECIAL_USE`. **No `INTERNET`.**

## Answered

**The service is declared and the system resolves it.** Starting it from the shell:

```
$ adb shell am start-foreground-service -n cz.olda.keyboard.debug/helium314.keyboard.swipe.SwipeIndexBuildService
Starting service: Intent { cmp=cz.olda.keyboard.debug/helium314.keyboard.swipe.SwipeIndexBuildService }
Error: Requires permission not exported from uid 11511
```

The component resolved — the refusal is the `android:exported="false"` check, not a missing class.
That is the correct posture for a service only our own process should start, and it also means
**there is no way to trigger the spike from `adb`**: a shell-initiated start would in any case be
exempt from the background-start restrictions that the real question is about, so it could not have
answered it even if it had been allowed.

## Still open

1. **Whether an IME showing its window may start a foreground service at all.** From API 31 an app
   may only start one while the platform considers it foreground. A showing keyboard is the closest
   an IME comes to that, and nothing in the documentation says whether it counts. This is the
   question the whole design rests on.
2. **Whether `startForeground` succeeds with `specialUse` on this device**, or throws
   `ForegroundServiceStartNotAllowedException`.
3. **Whether the notification is visible.** `POST_NOTIFICATIONS` is a runtime grant from API 33 and
   an IME has no activity to ask from; only `SettingsActivity` could. The service runs either way.

All three need `cz.olda.keyboard.debug` enabled as an input method. It is not:

```
$ adb shell settings get secure enabled_input_methods
dev.patrickgold.florisboard.beta/...:com.touchtype.swiftkey.beta/...:com.google.android.tts/...
:com.touchtype.swiftkey/...:dev.patrickgold.florisboard/...:com.google.android.inputmethod.latin/...
```

The debug keyboard was lost when `connectedAndroidTest` uninstalled it (see
`2026-11-29-swipe-on-device-baseline.md`) and re-enabling an input method is the user's to grant, not
something to do with `adb shell ime enable` on their behalf.

## How to finish it

With the keyboard enabled, open it in any text field and read:

```
adb logcat -c
# open the keyboard
adb logcat -d -s SwipeIndexBuild:V ActivityManager:W ActivityManager:E
```

Every line below carries the tag `SwipeIndexBuild`, `requestBuild`'s own failure included — so
"nothing under that tag" does **not** mean the ask was refused. Read the message, not the tag:

| Log line | What it means |
|---|---|
| `running in the foreground` | Yes to questions 1 and 2. The walk is protected. |
| `could not ask for an index build` + throwable | Question 1 is no: the platform refused the start itself. `SwipeTyping` falls back to the daemon thread in `SwipeIndexService`, unprotected, exactly as before this branch. |
| `no foreground start; stopping the service, walking unprotected` | The start was accepted but `startForeground` was refused, so question 2 is no. The service stops itself first — it must, or the platform kills the IME process for not entering the foreground in time — and the walk continues unprotected on the service's own thread. |
| nothing at all | Neither was reached: `onWindowShown` did not fire, or the service was never created. Check `ActivityManager` and that the keyboard really came up. |

A no on either question leaves the walk unprotected, which is what the keyboard did before this
branch — not a regression, just goal 1 unmet. The design's other two goals, honest build states and
the settings row, stand on their own without it.
