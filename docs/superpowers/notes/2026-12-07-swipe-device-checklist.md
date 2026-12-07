# Swipe on the device — the checklist, and what it found

Run on 2026-12-07, with the Czech dictionary finally installed. The first real gesture on a real
phone found a crash that no test in this project could have found.

## The finding: the first swipe kills the keyboard

**Severity: critical. Fixed the same day in `72414485`; this section is kept because the reasoning
is worth more than the diff.**

One gesture, and the keyboard process dies with a native segfault:

```
F libc  : Fatal signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0
          in tid 16699 (InputLogicHandl), pid 16660 (.keyboard.debug)
F DEBUG : Cause: null pointer dereference
F DEBUG : #00 latinime::Suggest::getSuggestions(...)      libjni_latinime.so
F DEBUG : #01 latinime::Dictionary::getSuggestions(...)   libjni_latinime.so
```

### Why

`Suggest.getSuggestedWordsForBatchInput` calls the native decoder **first**, unconditionally, and
only then offers the gesture to our engine:

```kotlin
val nativeResults = mDictionaryFacilitator.getSuggestionResults(
    wordComposer.composedDataSnapshot, ngramContext, keyboard,
    settingsValuesForSuggestion, SESSION_ID_GESTURE, inputStyle
)
// The sideloaded library keeps priority: it is only absent, and this empty, when there is
// no library to decode with -- which is when the fork's own decoder is the whole point.
```

That comment is the bug. The claim is that with no sideloaded library the native call returns
**empty**. It does not: it **segfaults**. The gesture decoder is stripped from the released AOSP
sources, so the open `libjni_latinime.so` that ships with HeliBoard has the `Suggest` entry point
present and its internals null — calling it on a batch input dereferences zero.

Upstream never hits this because `JniUtils.sHaveGestureLib` gates gesture input off entirely when
the proprietary library is missing. **This fork removed that gate** — that is exactly what
`GestureAvailability.gestureDecodingAvailable()` was for — so gesture input is enabled, reaches the
native batch path, and dies there.

### Why no test caught it

Every net in `helium314/keyboard/swipe/` is a Kotlin `catch (Throwable)`, and a SIGSEGV is neither
catchable nor reachable by one: the process is gone before our code runs. No unit or Robolectric
test can load the native library, so none of them exercise this call at all. The only way to find
it was to swipe on a phone, which is what this checklist is for and why it stayed open so long.

### The fix, in outline

Do not call the native decoder for batch input when the real gesture library is absent: gate that
one call on `JniUtils.sHaveGestureLib` (the actual library, not
`GestureAvailability.gestureDecodingAvailable()`, which this fork made always true) and go straight
to our engine otherwise. Small change, one call site — but it needs its own device run to confirm,
because nothing below the JNI boundary can be tested from here.

## The rest of the checklist

Re-run after the fix landed, same session:

| Item | Result |
|---|---|
| A tap | **Passes.** Letter inserted, suggestion strip offered You / By / Years. |
| An English word by gesture | **Passes.** The stroke from `p` across to `t` inserts **Put** and offers **Pot** and **Pit** — three words that lie along it, ranked. The decoder works, and this is the first time gesture typing has produced a word on this phone without Google's library. |
| A gesture off the edge | **Passes.** A stroke from `g` out past the right edge of the screen: same pid, no crash, nothing inserted. |
| A Czech word with diacritics, `c-e-s-k-y` → `česky` | **Still unrun.** Not blocked any more — just not drivable from adb, because `input swipe` draws a straight line and `česky` has corners. |
| A scribble | **Still unrun**, same reason. |
| A layout switch mid-gesture | **Still unrun**, same reason. |

The three that remain need a finger or an instrumented test. They are the three that judge *quality* —
whether the right word comes out, whether nonsense is rejected — rather than whether the thing
stands up.

## What did work

- The Czech dictionary is in: `files/dicts/cs/main_user.dict`, 1.0 MB, and the space bar reads
  `en_GB 1, cs 1`, so both dictionaries are loaded. The layout switched to QWERTZ.
- The index rebuilt when the dictionaries changed, in the foreground service, in **19 seconds**
  (1 444 156 bytes). The fingerprint did its job: new dictionaries, new build, no prompting.
- The foreground service was allowed again, as on 2026-12-07's earlier run.

## Notes for the next device run

- **Installing the app deselects it as the input method.** Loop: install, `adb shell ime set …`,
  test.
- **Gestures cannot be synthesised from adb.** `input motionevent` is one process per event, around
  150 ms apart, and the keyboard sees nothing at all. `input swipe` produces a smooth drag and does
  reach the keyboard — that is what crashed it — but it is a straight line between two points, so
  it cannot spell a word with corners. A real checklist run needs a finger, or an instrumented test
  that posts `MotionEvent`s into `KeyboardView` inside the app's process.
- **`run-as` does not work on the `optimized` build**, which is not debuggable. Use the debug build
  when you need to read the app's data directory.
