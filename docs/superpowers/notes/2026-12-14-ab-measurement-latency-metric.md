# The A/B measurement, and the latency metric it was being judged by

2026-12-14. First run of the native gesture policy's A/B suite through
`tools/run-device-tests.sh`, on the OnePlus CPH2493 (Android 16, sdk 36), over the 850 labelled
gestures of `tactus-gesture-data/2026-11-29-swipe-decoder/device-cs` after 150 warm-up records.
Native library built optimised, not `-O0`.

The numbers below are copied off the phone rather than retyped from memory. The run that produced
them is the third of the day; the first measured nothing and the second used the old latency metric.

## The headline is not a number, it is that the metric was wrong

The latency test summed every dictionary's decode time and asserted that, and said in a comment that
the sum was "what a swipe on this phone really waits for". It is not.

`dictionary.cpp:42` builds `mGestureSuggest` inside *each* `Dictionary`, so gesture decoding happens
per dictionary. `DictionaryFacilitatorImpl.getSuggestionResults` hands each locale's
`DictionaryGroup` to its own thread and joins them on a `CountDownLatch`. This phone runs `cs` and
`en-US`, two locales, so the two beams decode **concurrently**. Only dictionary *types* within one
locale run in sequence. The wait is therefore the sum inside a locale group and the maximum across
groups — which is what the test now computes and asserts.

| | p50 | p95 | max |
|---|---|---|---|
| slowest locale group — the wait | 10.8 ms | **22.6 ms** | 38.7 ms |
| every dictionary summed in sequence | 19.8 ms | 41.0 ms | — |

Against the spec's 50 ms budget that is **27 ms of headroom, not 9**, and the slowest single gesture
now fits where the summed 64 ms did not. Every latency decision taken against the old figure was
correspondingly more pessimistic than the phone.

It does not rescue `CT_OMISSION`: its p95 of 240 ms was measured the same way, so it roughly halves,
to about 120 ms — still twice the budget. See `2026-12-14-ct-omission-latency.md`.

Per beam: `cs/main_user.dict` p50 10.4 ms / p95 22.3 ms, `en-US/main.dict` p50 9.2 ms / p95 18.9 ms.
A deliberate scribble of 240 points decodes in 80 ms against a 500 ms bound, so the beam does not
widen without limit.

## Accuracy: unchanged, and still well behind the Kotlin engine

| engine | top-1 (95% CI) | top-3 (95% CI) |
|---|---|---|
| native policy | 0.427 ± 0.033 | 0.564 ± 0.033 |
| Kotlin engine | 0.481 ± 0.034 | **0.824 ± 0.026** |

Answered at all: policy 850, Kotlin 847. Candidates returned per gesture: median 12, max 31.

Where the target sits in the policy's list: top-1 0.427, top-3 0.564, top-10 0.619, top-30 0.631,
anywhere 0.631. **`anywhere` sits barely above top-3, so the beam is not holding the word** — a
longer suggestion strip cannot help. By target length:

| length | gestures | anywhere | top-3 |
|---|---|---|---|
| 2-3 | 19 | 0.895 ± 0.138 | 0.579 ± 0.222 |
| 4-5 | 117 | 0.726 ± 0.081 | 0.547 ± 0.090 |
| 6-7 | 255 | 0.671 ± 0.058 | 0.596 ± 0.060 |
| 8-9 | 270 | 0.641 ± 0.057 | 0.600 ± 0.058 |
| 10+ | 189 | 0.476 ± 0.071 | 0.476 ± 0.071 |

At 10+ characters `anywhere` equals top-3, which is the collapse `CT_OMISSION` was built for.

These figures **reproduce the earlier measurement exactly** — 0.631 anywhere, 0.564 top-3, 0.895 at
2-3 against 0.476 at 10+ are the same values recorded in `gesture_omission.h`'s KDoc. Nothing about
the decoder's accuracy has moved; this run is the first that produced a report which survived.

## Vocabulary is not the limit

Of 850 targets, 847 distinct. Both vocabularies hold **1.000 ± 0.000** of them: the engine index
(21034 words) and the policy's tries, in exact spelling and in any case form. Nothing lies beyond
the policy's vocabulary, 0 of 847. The negative control passes, 6 of 6 nonsense strings absent.

So the loss is in the search, not in what the decoder knows. The policy line is only a ceiling: a
word the trie holds need not be reachable.

## Against the spec

The spec wants top-1 >= 90 %, top-3 >= 97 %, finger-lift to word < 50 ms, engine memory < 30 MB.
Latency passes. Both accuracy targets are far off, for both engines. Memory was not measured here.

Worth repeating because it keeps being forgotten: the spec defines its gate **on Olda's own swipes**,
recorded with HeliBoard's gesture data gathering. That has still never been done. Every figure above
is from HeliBoard Gesture Data Project recordings, so it says how the decoder does on other people's
strokes.

## Caveats on these specific numbers

- The Czech dictionary reports as `cs/main_user.dict`, where the November run had a hand-added
  `main_<id>.dict`. The 1.000 ceiling says coverage is fine, but whether it is the *same* vocabulary
  as November cannot be told from the report. The earlier one was destroyed by the uninstall this
  morning and re-added by hand afterwards.
- The on-device `ab-report.txt` is **appended to, not replaced**, so a pulled copy can hold several
  runs' sections interleaved. The accuracy figures of today's second and third runs are identical,
  which is why the mixture is harmless here, but a future reader should check which block is which.
  Clearing the file before a run would remove the ambiguity.

## What this says to do next

Not "make it faster" — the budget passes, and the gap is recall. The 27 ms of real headroom is what
buys the next accuracy attempt, which the old metric made look unaffordable.

Before optimising anything, profile. The beam has never been profiled, so where its time goes is
unknown; `simpleperf` on the instrumented build would say. Two candidates to confirm or refute there:
the uniform fan-out of `MAX_ALIGNMENT_CANDIDATES = 3` placements per letter regardless of how
unambiguous the placement is, which could be made adaptive, and the repeated
`alignLetterCandidates` work across siblings sharing an input index, which could be memoised on
(input index, key index). Both buy time without paying recall, which matters when top-3 is 0.564
against a 0.97 target.
