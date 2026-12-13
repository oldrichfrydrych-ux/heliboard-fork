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

## Did the gesture actually reach our C++? Yes, and here is the line

The first walk could not tell "ran and found nothing" from "never ran" — an empty suggestion strip
looks the same either way, `AKLOGI` compiles to nothing without `FLAG_DBG`, and R8 renames the Kotlin
tags in `optimized`. The inference available then was strong but circumstantial: the native call was
provably made, the Kotlin decoder was off, and a null policy there is the documented SIGSEGV from
this same phone. Absence of a known crash is not a trace.

So instrumentation went in — one line per decode from `GestureScoring::getMostProbableString`, which
`SuggestionsOutputUtils` calls unconditionally after the terminals loop, so it fires once per decode
and never per node. `Android.mk` now links `-llog` unconditionally rather than only in the debug
variants. Rebuilt, reinstalled, one more walk, **2026-12-13 10:03**:

```
10:03:05.994 18082 18581 I TactusGesture: gesture policy ran: scoring reached
                                          getMostProbableString, writing nothing
10:03:05.995 18082 18581 I SwipeTyping:   gesture: engine=policy nativeAnswered=false
                                          builtInAnswers=false state=READY locale=en_GB
```

That settles it. **The geometric path runs.** A gesture reaches this fork's C++, our `Scoring` is
invoked, and the process lives. The spike's question is answered positively, not by elimination.

## What the same lines also settled

**"Swipe does nothing" was the selected engine, not a fault.** `engine=policy` across every line:
the policy engine was selected the whole time and was never switched back. `builtInAnswers=false` is
why the Kotlin decoder stayed silent, and `nativeAnswered=false` is the stub returning nothing. Three
separate reports of "swipe nic nedělá" were all this. Selecting **Automatic** restores engine 2.

**The Kotlin vocabulary is built**: `state=READY`. So engine 2 has something to decode from, and a
future comparison against it is possible on this phone.

**The main locale is `en_GB`, on a layout that is meant to be Czech and English at once.** Not acted
on here, but it is a loose thread for Phase 1: the measurement is specified per language, and a
decode whose main locale is English on a bilingual layout is a thing to understand before any Czech
number is quoted.

## The decode runs continuously, and more often than expected

Not what the spike was looking for, and the most useful thing it found. The timestamps:

| gesture | ticks | interval between ticks | native decodes per tick |
|---|---|---|---|
| 10:03:05.994 – 06.597 | 6 | 91–149 ms | 6 |
| 10:03:18.903 – 19.433 | 4 | 144–198 ms | 6 |

So one gesture costs roughly **24 to 36 policy invocations**, not one. Two things cause it. The
decode re-runs during the stroke rather than after the lift, which is what the spec asks for. And the
six-per-tick comes from two threads (18252 and 18581) running decodes in parallel —
`DictionaryFacilitatorImpl` launches one `getSuggestions` per dictionary group concurrently.

This is direct evidence for the latency worry behind `MAX_CACHE_DIC_NODE_SIZE`, which was set to tap
typing's 170 on the reasoning that "the real cost is this number times the number of locales". It is.
The 50 ms p95 budget is per decode, and there are several decodes in flight per tick, several ticks
per gesture.

## The four robustness cases

Two confirmed, two not, and this note will not round up:

| Case | Status |
|---|---|
| Swipe a short word | walked — policy ran, no word offered, keyboard alive |
| A single tap | walked — tap typing works, suggestions appear while composing |
| A scribble | **not confirmed** |
| A swipe off the edge of the keyboard | **not confirmed** |

All four are Task 8's territory, where they become tests rather than a walk, so they are left there
rather than chased by hand.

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

The first walk's caveat — that it could not distinguish "ran and found nothing" from "never ran" —
is what the instrumentation removed, and the cost of removing it was one build, one reinstall and
`-llog` in every variant. Cheap, and the lines stay: the spec wants three measurement runs on this
device, and all three need to see which engine answered.

One caveat does carry forward. **None of this says anything about latency or accuracy.** A policy
that expands nothing is trivially fast, and the tick counts above are the shape of the work, not its
cost. The first real number comes when the traversal does something.
