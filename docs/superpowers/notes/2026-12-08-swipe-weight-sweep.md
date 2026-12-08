# Swipe scorer weight sweep — what it measured, and what it could not

Run on 2026-12-08 by `RecordedBatchReplayTest`'s fourth sweep, over the three recorded Czech batches
(1 872 gestures) and the English batch (10 000). Thirty points over two dials: `location` is held at
`1f` because the combiner divides by the weights' sum, so scaling all three leaves every score
identical and there are only two degrees of freedom.

**Read the limitation section first.** The headline is that one weight moved and the other
deliberately did not, and the reason is in there.

## What shipped

`ScoreWeights(location = 1f, shape = 1f, prior = 0.6f)`, replacing `(1f, 1f, 0.3f)`. Only the prior
moved.

top-1 / top-3, both at the shipped `minimumScore = 0.5f`:

| weights | cs train (1 114) | cs `batch_3` (758) | cs all (1 872) | en (10 000) |
|---|---|---|---|---|
| `1.0 / 0.3` (old) | 0.7738 / 0.9246 | 0.6847 / 0.8602 | 0.7377 / 0.8985 | 0.5727 / 0.7576 |
| **`1.0 / 0.6` (shipped)** | 0.8546 / 0.9390 | 0.7718 / 0.8931 | **0.8210 / 0.9204** | **0.6066 / 0.7736** |
| `0.25 / 1.2` (training argmax) | 0.8994 / 0.9434 | 0.8127 / 0.9090 | 0.8643 / 0.9295 | 0.5322 / 0.6965 |
| `0.25 / 0.6` (shipped, then withdrawn) | 0.8806 / 0.9434 | 0.7968 / 0.9024 | 0.8467 / 0.9268 | 0.6009 / 0.7643 |

Czech moves from **73.8 % / 89.9 %** to **82.1 % / 92.0 %**, English from 57.3 % / 75.8 % to
60.7 % / 77.4 %. Every batch improves on both metrics: top-1 by +8.2, +7.6, +8.7 and +3.4 points,
top-3 by +1.4, +1.6, +3.3 and +1.6. Phase 4's gate is 90 % / 97 % and this closes neither; it closes
about half the Czech top-1 gap.

## The limitation that governs everything below

**A replay index's prior channel is partly the answer key.** `SwipeHarness.indexFrom` counts each
record's *target word* into the frequency counts that `IndexBuilder.fromProbabilities` then
rank-normalises into the prior. A correct answer is therefore mentioned at least twice — once as the
target, once in its own recorded suggestion list — while most of the vocabulary is mentioned once
and lands in a single enormous tie band.

Measured during review, by reimplementing `indexFrom` over the four batch files; the
reimplementation reproduces every report's `indexWords` exactly (10 414 / 2 225 / 9 464 / 58 618),
which is the only check that was run on it:

| batch | index words | mentioned once | correct answers mentioned ≥ 2× | mean prior of the correct answer | mean prior, whole index |
|---|---|---|---|---|---|
| `batch_1` cs | 10 414 | 87.2 % | 926 / 929 | 0.934 | 0.500 |
| `batch_2` cs | 2 225 | 90.8 % | 185 / 185 | 0.955 | 0.500 |
| `batch_3` cs | 9 464 | 86.5 % | 758 / 758 | 0.933 | 0.500 |
| `batch_3` en | 58 618 | 58.3 % | 9 992 / 10 000 | 0.885 | 0.500 |

So in these indexes "high prior" is, with ~99.7 % recall, a synonym for *"this word is the answer to
some gesture in this batch"*. **On a `.dict` index it is nothing of the kind** — there the prior is a
language frequency rank, uniform over rank by construction, carrying no information about the
gesture just made.

Raising the prior's weight therefore flatters itself, and the measured gain is inflated by an amount
this instrument cannot size. That is why only one dial moved, and why the shipped value is the
conservative end of what the grid supports rather than its argmax.

## Why `shape` did not move, though the grid begged it to

Czech says shape should be near zero: at prior 0.6 on `batch_1`, top-1 falls 0.8859 → 0.8784 →
0.8676 → 0.8525 → 0.8170 as shape goes 0 → 0.25 → 0.5 → 1 → 2. An earlier revision of this note
shipped `0.25` on that basis.

**The grid's `prior = 0` column is its only leak-free slice, and it says the opposite.** top-1 at the
shipped floor, as shape goes 0 → 0.25 → 0.5 → 1 → 2:

| batch | shape 0 | 0.25 | 0.5 | **1** | 2 |
|---|---|---|---|---|---|
| `batch_1` cs | 0.4327 | 0.4672 | 0.4736 | **0.4801** | 0.4855 |
| `batch_2` cs | 0.3892 | 0.4216 | 0.4324 | **0.4324** | 0.4324 |
| `batch_3` cs | 0.3602 | 0.3826 | 0.3997 | **0.4050** | 0.4037 |
| `batch_3` en | 0.3137 | 0.3570 | 0.3763 | **0.3881** | 0.3882 |

With the prior channel switched off, the old `shape = 1f` is at or near optimal on every batch and a
low shape is clearly worse. Shape only looks worthless once a leaked prior is doing the
discriminating — and the direction of travel for the shipped engine is *away* from that leak, not
toward it. Lowering shape would have been fitting the artifact. It stays at `1f`.

This is also the sharpest reading of the leak's size available without new measurement: the prior
channel is strong enough, in these indexes, to invert the verdict on an entirely different dial.

## What the prior sweep does and does not establish

`0.6` beats the old `0.3` on all four batches, and `1.2` beats `0.6` on the three Czech ones while
being *worse than the old defaults* on English — top-1 0.5727 → 0.5322, top-3 0.7576 → 0.6965. The
held-out batch rejected the training argmax, which is what held-out data is for, and the choice was
made again using it. **The consequence is that the shipped value has no remaining held-out check.**

Two hypotheses fit the four batches' optima equally well, and they disagree about the phone:

| batch | index words | vocabulary mentioned ≥ 2× | best prior weight |
|---|---|---|---|
| `batch_2` cs | 2 225 | 9.2 % | 2.4 |
| `batch_3` cs | 9 464 | 13.5 % | 1.2 |
| `batch_1` cs | 10 414 | 12.8 % | 1.2 |
| `batch_3` en | 58 618 | 41.7 % | 0.6 |

- **Index size.** More vocabulary means more common-but-wrong words for the prior to promote. Says
  the optimum on a 150 000-word shipped index is at or below `0.6`.
- **Leak strength.** The smaller the high-prior band, the more precisely "high prior" means "is the
  answer", so the more a high prior weight pays. Says the optimum on a real dictionary index — where
  the band is the whole vocabulary and the leak is zero — is *far* below the grid, possibly below the
  old `0.3`.

Both order the four optima perfectly, and **nothing here separates them**: the three high-prior
points are all Czech and the one low point is the only English batch, so language, index size and
leak strength are completely confounded. The two Czech batches that differ in index size by 10 %
give the same optimum, so there is no within-language variation at all. An earlier revision of this
note asserted index size as the mechanism, with the word "monotonically"; that was four points with a
tie and a confound, and it is withdrawn.

Both hypotheses point the same way — downward — which is the only reason `0.6` rather than `1.2`
ships. What would falsify index size: a large-index Czech batch, or a subsampled English one with a
~10 000-word index.

## Honest accounting of the selection rule

The rule applied was: improve both top-1 and top-3 on every one of the four batches, against the old
defaults. **Seven of the thirty grid points satisfy it** — `(0.25, 0.3)`, `(0.25, 0.6)`,
`(0.5, 0.3)`, `(0.5, 0.6)`, `(1.0, 0.6)`, `(2.0, 0.6)` and `(2.0, 1.2)` — so it does not pick a
point on its own. An earlier revision of this note claimed the shipped point was the only one and
that no point with prior ≥ 1.2 qualified; both were false, and `(2.0, 1.2)` is the counterexample.

Among the seven, the shipped `(1.0, 0.6)` is the one the leak-free column endorses. It is not the
highest Czech top-1 of the seven — `(0.25, 0.6)` is, at 0.8467 against 0.8210 — and that 2.6-point
Czech difference is exactly what the leak-free column says is illusory.

## Controls

- **The floor is not binding at the shipped weights.** Every point was run twice, at no floor and at
  the shipped `minimumScore = 0.5f`, because a prior-heavy weighting pulls winning scores toward the
  floor. At prior ≥ 0.6 the two column pairs differ by at most 0.16 points anywhere — not identical,
  as an earlier revision of this note claimed, but immaterial. At prior 0 the floor costs 4.6 points
  of top-1 on `batch_1`. So the floor bites at *low* prior weights, the opposite of the risk the
  design planned for, and nothing about it needs revisiting. Its KDoc's table was measured at the old
  weights under a uniform prior: stale as a table, intact as a conclusion.
- **Decode timings did not move**, as they must not: 67–73 µs median on `batch_1`, and 394–455 µs on
  English, across all thirty points. The two lowest English figures are the two lowest-prior points,
  where the floor rejects nearly everything and there is less work to do. Weights change which word
  wins, not which words are scored.

## The decision this sweep existed to reach

The design said: if the best weights drive the prior high and top-1 still plateaus well short of
90 %, the averaging combiner is the binding constraint and the log-linear rewrite (approach B) is
justified by measurement; if top-1 responds smoothly, there is more to get from tuning.

**Neither answer came back, and the reason is the leak.** Top-1 responds enormously to the prior's
weight, but most of that response is the instrument reading its own answer key, so it cannot
adjudicate a combiner's *form*. B is not justified — not because it is wrong, but because nothing
here is evidence about it either way.

## Blocked on

**A weight sweep against a real dictionary index**, under `androidTest` with
`IndexBuilder.fromDictionaryFile` on the phone's own Czech and English `.dict` files, alongside
`SwipeIndexOnDeviceTest` which already walks real dictionaries. A `.dict` cannot be opened on the
JVM, so there is no way to do this in the unit suite.

Until that runs, `prior = 0.6f` is a bet: better than `0.3f` on four indexes whose prior channel
leaks, with both competing explanations of the leak pointing downward and `0.6` being the lower of
the two values the data offered. It is two characters to revert.

## Other caveats

- **Not on a phone.** Nothing here ran in the real Android framework. The change is one float and
  the timing control says it cannot cost latency, so the risk is confined to whether these recorded
  thumbs resemble Olda's.
- Every figure is a replay ceiling for the ordinary reasons too: the strokes are other people's
  thumbs, and each index is the batch's own vocabulary rather than 150 000 words from a `.dict`.
- The dataset no longer lives in git-ignored worktree scratch. On 2026-12-08 it was copied to
  `C:/Users/Oldas/AndroidStudioProjects/tactus-gesture-data/2026-11-29-swipe-decoder/` (146 files,
  17 225 842 bytes, every file checksum-matched), the worktree copy was deleted, and a disarmed
  pointer was parked at `.superpowers/swipe-data-dir.txt.off`. That path is now the only copy.
