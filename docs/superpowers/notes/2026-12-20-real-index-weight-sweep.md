# The scoring weights and the cap, measured against a real dictionary

**2026-12-20.** The re-run `ScoreWeights`' own documentation had been asking for since 2026-12-08,
when the weights were tuned against an index built from the recordings' own vocabulary — a prior
that carries the answer. The index now comes from `cs/main_user.dict` and `en-US/main.dict`, built
on the phone, and the gestures are the same 850 the device replays.

## What was measured

| input | |
|---|---|
| index | `real-index.bin`, 4 517 269 bytes, **300 000 words**, fingerprint `on-device-measurement-cap-300000` |
| | sha256 `94f06d8a0c95a8e2f37a7284e250a2756f2a14cbe99b9cdfbccd19866e673048` |
| gestures | `gestures.json`, 8 106 174 bytes, 1 000 labelled, 150 discarded as warm-up, **850 measured** |
| | sha256 `09602c8f85434ec2b2d0f45ff76a3c894a051254a30a5896f8f16dc7bd1e4d46` |

180 points: 5 shape weights × 6 prior weights × 6 caps, each at no score floor and at the shipped
`minimumScore = 0.5`. Figures below are at the shipped floor, which is what a phone does.

**The JVM and the phone agree exactly.** The incumbent's row — `shape 1.0, prior 0.6` — reads
0.2706 / 0.3235 at cap 25 000 and 0.5129 / 0.7094 at 300 000 in both reports, to four decimals, at
every one of the six caps. The sweep is measuring what the device measures.

## The prior's weight was the expensive mistake, not the cap

At cap 300 000, holding `shape` at 1.0 and sweeping the prior alone:

| prior | 0.00 | **0.15** | 0.30 | 0.60 (shipped) | 1.20 | 2.40 |
|---|---|---|---|---|---|---|
| top-1 | 0.5918 | **0.6200** | 0.5953 | 0.5129 | 0.4376 | 0.3541 |
| top-3 | 0.7765 | **0.8094** | 0.7988 | 0.7094 | 0.5812 | 0.4694 |

Moving the prior from the shipped 0.6 to 0.15 is worth **10.7 points of top-1** at one cap, with no
other change. The design predicted this and the reason holds: `IndexBuilder`'s own comment records
that the Czech dictionary carries about 253 distinct probability values across 3.15 million words,
so a real prior is nearly flat and weighting it heavily mostly adds noise. The 2026-12-08 sweep
could not see that, because the index it swept carried the batch's own word frequencies, where the
prior really did know the answer.

The cap is worth less, and still worth having:

| cap | 25 000 | 50 000 | 75 000 | 100 000 | 150 000 | 300 000 |
|---|---|---|---|---|---|---|
| top-1, incumbent weights | 0.2706 | 0.3659 | 0.4153 | 0.4412 | 0.4847 | 0.5129 |

100 000 → 300 000 is **+7.2 points** at the incumbent weights. Together, the two dials take top-1
from **0.4412 to 0.6200** and top-3 from **0.5824 to 0.8094**.

## What ships

**`ScoreWeights(location = 1f, shape = 1f, prior = 0.15f)` at `DEFAULT_CAP = 300_000`.**

The single best point in the whole grid is `shape 2.0, prior 0.15` at 0.6259, 0.59 points above the
chosen one. That is far inside the 3.4-point margin (2σ at n = 850, p ≈ 0.5), so the two are
indistinguishable, and the plan's tie rule sends it to the dial at its default — `shape` stays 1f,
which also happens to carry the better top-3 of the two (0.8094 against 0.8024). The same margin
makes priors 0.00, 0.15 and 0.30 mutually indistinguishable; 0.15 is the maximum of the three and
the claim being shipped is not "0.15 beats 0.30" but "0.15 beats the incumbent 0.6", which it does
by 10.7 points.

300 000 is also where the vocabulary runs out: the two dictionaries offer 169 571 + 136 514 =
306 085 indexable words, so a larger cap would admit about six thousand more. The cap has stopped
binding, which is the right place to stop raising it.

## What it costs

| | at 100 000 | at 300 000 |
|---|---|---|
| decode, phone (med / p95 / max) | 1 068 / 3 452 / 16 828 µs | 3 173 / 12 725 / 32 155 µs |
| serialised index | ~1.5 MB | 4 411 KB |
| read back at a warm start | ~38 ms at 150 000 | 93 ms |
| build, both dictionaries | 4.3 s | 4.3 s (unchanged: the walk reads the whole file either way) |

The p95 sits at a quarter of the 50 ms budget and the worst gesture at 32 ms, which is the figure to
watch if the cap is ever raised again. The build is background work on the `swipe-index` executor,
so the 4.3 s is not a wait the user sees — but the first swipe after a dictionary import does wait
for it.

`WordIndex.MAX_WORDS` is `4 × DEFAULT_CAP`, so the guard on what may be read back from disk widens
from 400 000 to 1 200 000 words with this change.

## Reproducing it

```
SWIPE_REAL_INDEX=<real-index.bin> SWIPE_REAL_GESTURES=<gestures.json> \
  ./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests \
  --tests '*RealIndexWeightSweepTest*'
```

Both files come off the phone in `build/device-tests/<run>/files/swipe/` after
`tools/run-device-tests.sh`. Stop the Gradle daemon first: a test JVM inherits its environment from
whichever daemon is alive, so variables exported for one invocation may never reach it — the same
trap `ReplayData`'s pointer file exists to avoid.

## What the cap is load-bearing for

Two places read `DEFAULT_CAP` for something other than building an index, and both were checked
before it was tripled.

**`WordIndex.MAX_WORDS` is `4 × DEFAULT_CAP`**, so it widens from 400 000 to 1 200 000. It is not a
capacity limit but a corrupt-header guard: a declared word count past it is treated as corruption,
because allocating for it throws `OutOfMemoryError`, which is an `Error` and would escape the
`catch` below it. The guard's ratio — four times the largest legitimate index — is what the author
chose and is unchanged; what changes is that a corrupt header can now ask for three times the
allocation it could before it is refused.

**`PersonalWords.layered` merges at `base.words.size + overlay.size`**, deliberately, so that a
learned word with a low prior cannot be evicted by the cap and evicts nothing itself. That stays
true at any cap; the only difference is that the base those words sit on is three times larger. The
layered index is never the one written to the cache file — `SwipeIndexService` persists the merged
base — so it never meets `MAX_WORDS` either.

## Confirmed on the phone

The shipped tuning was re-run through `tools/run-device-tests.sh`, where
`SwipeIndexOnDeviceTest` builds its decoder on the defaults and therefore picks the new ones up by
itself. The device and the JVM agree **to four decimals at both caps checked**:

| cap | JVM sweep (shape 1.0, prior 0.15) | phone, shipped defaults |
|---|---|---|
| 100 000 | 0.4588 / 0.5871 | 0.4588 / 0.5871 |
| 300 000 | **0.6200 / 0.8094** | **0.6200 / 0.8094** |

There is no margin to argue about: the same decoder over the same gestures and the same index
returns the same answers on both machines.

### The timings moved, and the weights did not move them

| run | 100 000 | 300 000 |
|---|---|---|
| 22:31, before the change | 1 068 / 3 452 / 16 828 µs | 3 173 / 12 725 / 32 155 µs |
| 22:34, before the change | 1 105 / 3 594 / 14 774 µs | 3 111 / 12 297 / 43 168 µs |
| 23:21, after the change | 1 640 / 5 441 / 23 760 µs | 4 883 / 19 283 / 54 812 µs |
| 23:25, after the change (Task 5) | 1 516 / 4 465 / 29 710 µs | 5 076 / 20 935 / 51 814 µs |

**The words scored per gesture are identical in every run** — 225/1 000 at cap 100 000 and
631/3 063 at 300 000 — so the decoder is doing exactly the same work, and the weights cannot be the
cause: the gates never read them. The slowdown is uniform across all six caps at about 1.5×, which
is what a phone an hour into a run of instrumented tests looks like. The JVM sweep agrees: its
decode medians sit between 1 418 and 1 525 µs across all thirty weight points at cap 300 000.

**What this does leave is a worst-gesture figure that is no longer comfortably inside the budget.**
The p95 is 12.3–20.9 ms against 50 ms, which is the budget as the spec states it and is met with
headroom in any state the phone was measured in. The single worst gesture is 32.2–54.8 ms depending on
how warm the phone is, and the warmest reading is over the line. The cap is what governs it:
150 000 reads 8.3 ms p95 and 45 ms worst in the same warm run, for 9.3 points less top-1. That is
the trade Olda settled on 2026-12-21: **the cap stays at 300 000.** It is recorded here rather than reopened,
because nothing in the measurement says the p95 budget is breached, and the cold-phone run below puts the worst gesture at 33.8 ms. Lowering it again is one constant if a stutter is ever actually felt.

## The memory budget, measured 2026-12-21

The spec's engine budget is "< 30 MB added by the engine", and the earlier figure in this note --
4 411 KB -- is the *serialised* size, which is not that. `SwipeIndexOnDeviceTest` now measures the
retained size directly: three collections with a pause between them, a reading, the index read back
from disk, then the same again.

**A 300 000-word index retains 14.6 MB**, against a budget of 30. The index is the dominant term
but not the whole engine: the decoder's letter buckets are built lazily on first decode and are not
in that figure, and `PersonalWords.layered` builds a second list of `base + overlay` entries when
there are learned words. Both were out of this measurement and are named here rather than guessed
at.

The number the old report printed in its place was `heap grew by: ~-105 MB`, which is what
subtracting two raw `totalMemory() - freeMemory()` readings gives when the collector runs in
between. Same instrument, same place, now settled.

### A fifth run, on a cool phone

| run | 300 000, decode med / p95 / max |
|---|---|
| 22:31, 22:34 (before the change) | 3 173 / 12 725 / 32 155 · 3 111 / 12 297 / 43 168 µs |
| 23:21, 23:25 (after, after an hour of test runs) | 4 883 / 19 283 / 54 812 · 5 076 / 20 935 / 51 814 µs |
| **09:20 next morning, cold** | **3 247 / 12 104 / 33 779 µs** |

The worst gesture reads 33.8 ms on a phone that has been idle overnight, against 54.8 ms on one an
hour into instrumented runs -- with the same 631/3 063 words scored in every run. That is the
thermal reading this note argued for, now with a cold control. **The p95 range across all five runs
is 12.1–20.9 ms and the worst-gesture range is 32.2–54.8 ms**, against a 50 ms budget.

Recall is unchanged at every cap by the harness's new shared warm-up filter -- 0.6200 / 0.8094 at
300 000, to four decimals, which is the regression check that the filter altered no measured set.
