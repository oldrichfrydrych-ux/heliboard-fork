# Can the index build run in a foreground service? — spike

**Status: ANSWERED on 2026-12-07, and the answer is yes.** An IME on this phone may start a
foreground service from `onWindowShown`, `specialUse` is accepted at targetSdk 37, and the walk ran
protected from start to finish. The evidence is at the end, under *The answer*.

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

## The answer

Run on 2026-12-07, with `cz.olda.keyboard.debug` selected as the active input method and a text
field opened so the keyboard came up. The cache was deleted first to force a real walk.

**Android itself allowed it**, and said so:

```
ActivityManager: Background started FGS: Allowed [callingPackage: cz.olda.keyboard.debug;
  uidState: BFGS; code:PROC_STATE_BFGS; targetSdkVersion:37; startForegroundCount:0 ...]
SwipeIndexBuild: running in the foreground
SwipeIndexBuild: the index build finished
```

`dumpsys activity services` while the walk ran, which is the part that does not depend on our own
logging being right:

```
ServiceRecord{… cz.olda.keyboard.debug/helium314.keyboard.swipe.SwipeIndexBuildService}
  isForeground=true foregroundId=22295 types=0x40000000
  foregroundNoti=Notification(channel=swipe_index_build … flags=ONGOING_EVENT|FOREGROUND_SERVICE)
```

Question by question:

1. **May an IME showing its window start a foreground service?** Yes. The app was in `BFGS`
   (bound-foreground-service) state, which is what the platform accepted the start from.
2. **Is `specialUse` accepted at targetSdk 37?** Yes. `types=0x40000000` is
   `FOREGROUND_SERVICE_TYPE_SPECIAL_USE`, and no refusal was logged.
3. **Is the notification visible?** Not checked — `POST_NOTIFICATIONS` is still declared nowhere,
   so the channel exists and the notification is attached to the service, but whether it reaches
   the drawer is unverified. The service runs either way, which is what mattered here.

One thing the system noted, worth keeping: *"Foreground service started from background can not
have location/camera/microphone access"*. The walk wants none of those, so it does not bite — but
it is a reminder that this service is on the restricted path, not the privileged one.

**The build took 22 seconds**, not the 275 the design is written around: the only dictionary
installed on this phone is `en-US/main.dict` at 2.96 MB, where the 275 s figure came from the 15 MB
Czech dictionary pushed in as a fixture. The index came out at 1.4 MB. Adding Czech back should put
the build into minutes again, which is exactly the case the service exists for.

### Still unverified

The device checklist for gesture typing itself — a Czech word with diacritics, `c-e-s-k-y` →
`česky`, an English word, a tap, a scribble, a gesture off the edge, a layout switch mid-gesture.
This run proved the vocabulary gets built, not that a finger produces the right word.

Note for whoever runs the next device test: **installing the app deselects it as the input method**,
every time, because Android drops the selection when the package that is currently serving input is
replaced. So the loop is install → `adb shell ime set …` → test.
