# The native gesture spike: does the geometric path still run?

**2026-12-12**, OnePlus CPH2493, Android 16, `optimized` build `4.3-beta2`, installed over the
existing one at 22:58:12 (`firstInstallTime` stayed 2026-11-29, so settings, snippets and
dictionaries survived).

The question this exists to answer is the one reading cannot settle. AOSP's gesture decoder was
stripped from the released sources; the geometric half of the traversal — `pushTouchPoint`,
`updateAlignPointProbabilities`, `mCharProbabilities` — has had no working consumer in the open tree
for about a decade. Before building a decoder on top of it, we wanted to know whether a gesture can
reach our C++ at all without the process dying.

So the deliverable was deliberately useless as a feature: a policy that expands nothing, prices
nothing cheaply, and writes no string. Survive and produce nothing.

## What happened

**No crash of any kind.** 123,995 lines of `adb logcat -v threadtime`, from the install at 22:58 to
23:35, contain zero matches for `Fatal signal`, `SIGSEGV`, `tombstone` or `signal 11`.

**The keyboard stayed alive and in use.** `VibrationEffectConvertor` logs haptic feedback for
`cz.olda.keyboard.debug` at eleven separate moments between 23:01:20 and 23:31:30 — half an hour of
real use, with the policy engine selected.

**Nothing came out of a gesture.** Olda's report: "swipe nefunguje vůbec". That is the designed
outcome, not a fault: selecting `POLICY` turns the Kotlin decoder off
(`builtInAnswers(POLICY) = false`) and the stub returns nothing, so there is nothing left to offer.

## Did the gesture actually reach our C++?

**Not provable from the log, and worth saying plainly.** Our C++ logs nothing — `FLAG_DBG` and
`FLAG_DO_PROFILE` are off in `Android.mk` — and R8 renames the Kotlin log tags in `optimized`, so
`JniUtils` and friends cannot be found by tag either. An empty suggestion strip looks identical
whether the native path ran or was never called.

The inference is strong but it is an inference:

- With `POLICY` selected and no sideloaded library on this phone,
  `nativeMayBeCalled(policyPresent = true, libraryPresent = false)` is true, so
  `getSuggestedWordsForBatchInput` **did** call into native with a batch input.
- `builtInAnswers` is false for `POLICY`, so the Kotlin decoder did not answer and cannot explain the
  silence.
- Had the factory fallback not worked, the gesture `Suggest` would hold a null policy — which is the
  documented SIGSEGV in `GestureAvailability.nativeCanDecodeGestures`, written from a real crash on
  this same phone.

No crash, with the native call provably made, therefore means the policy was registered and ran. But
the evidence is the *absence* of a known crash, not a positive trace. **A single log line in
`gesture_traversal.cpp` would settle it directly**, at the cost of one build and one reinstall. Six
tasks rest on this answer, so that confirmation is worth taking.

## The four robustness cases

The plan asked for four inputs. Two are confirmed, two are not, and this note will not pretend
otherwise:

| Case | Status |
|---|---|
| Swipe a short word | walked — no word offered, keyboard alive |
| A single tap | walked — tap typing works, suggestions appear while composing |
| A scribble | **not confirmed** |
| A swipe off the edge of the keyboard | **not confirmed** |

All four are also Task 8's territory, where they become tests rather than a walk.

## One thing that is not ours

Olda also reported that suggestions appear while tapping out a word but disappear once a word is
accepted. That is **next-word prediction**, gated on `SettingsValues.mBigramPredictionEnabled`
(`InputLogic.java:1843` and `:1878`, the first with the comment "this is only for next word
suggestions, so they need to be enabled"). The preference is `PREF_BIGRAM_PREDICTIONS`
(`"next_word_prediction"`, default `true`), shown unconditionally as **Next-word suggestions** under
Text correction → Suggestions.

It is not a regression from this work, and the code says so rather than the author: neither
`InputLogic.java` nor `SettingsValues.java` is touched by this branch (both last changed in
`f3ea34ac`, an autocaps commit), and the only edit to `Suggest.kt` is one condition inside
`getSuggestedWordsForBatchInput`, which no non-batch input reaches.

## Method, and what it cost

`adb logcat` unfiltered rather than tag-filtered, on purpose: a filter that greps for the happy path
is silent through a crash, and silence would have looked like success. The capture died at 23:35 with
exit 4 when the phone dropped off wireless ADB — the port changes each time wireless debugging is
restarted — but by then it had the whole window.

Two caveats worth carrying forward. The walk cannot distinguish "ran and found nothing" from "never
ran", as above. And it says nothing about latency or accuracy: a policy that expands nothing is
trivially fast.
