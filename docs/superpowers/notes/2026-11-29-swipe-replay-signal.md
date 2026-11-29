# Swipe decoder — replay signal on third-party recorded gestures

**2026-11-29. This is not the baseline.** The baseline is Task 6 of
[the swipe plan](../plans/2026-11-29-swipe-decoder.md): Olda's own swipes, on his own phone, against
an index built from the dictionaries actually installed there. This note is the first time the
decoder has met real human gestures at all, and it exists to catch recall bugs and to tell us which
tuning constants are wrong — not to say how good the feature is.

## What ran

`RecordedBatchReplayTest` replays batches from the
[gesture-data](https://codeberg.org/Helium314/gesture-data) project, which collects recorded swipes
for exactly this purpose (CC BY-SA 4.0). Four batches were fetched; they stay in the git-ignored
workspace and never enter this repository, and the test is off unless pointed at a directory.

Every record carries its own keyboard geometry, so no device is involved. The index for each run is
built from the batch itself (`SwipeHarness.indexFrom`) — a `.dict` cannot be opened on the JVM — out
of its target words plus the suggestions the recording engine offered. Those suggestions are used as
**vocabulary only, never as labels**: all 11 872 replayed records are active-mode, where the target
word is what the human meant to type rather than what some decoder guessed.

Each batch is run twice, because the prior is the one ingredient this data cannot supply honestly:

- **uniform** — every word carries the same prior, so the number measures shape and location alone.
  This is the clean figure.
- **batch frequency** — the prior is the word's rank by how often the batch mentions it. Optimistic,
  and partly circular: a target word's own appearances feed its count, so the word being looked for
  is pushed up by the fact that it was typed. Read it as a ceiling, not a forecast.

## The numbers

| set | gestures | index | top-1 (uniform) | top-3 (uniform) | top-1 (freq) | top-3 (freq) |
|---|---|---|---|---|---|---|
| Czech, 3 batches | 1 872 | 2 225–10 414 | **44 %** | **80 %** | 74 % | 91 % |
| English, 1 batch | 10 000 | 58 618 | **39 %** | **66 %** | 58 % | 77 % |

(Recall is unchanged by the bucketing work below, to within the tie-break shift it describes.)

Decode time, desktop JVM, per gesture:

| set | index | median | p95 | max |
|---|---|---|---|---|
| Czech | 2 k–10 k words | 0.2–1.0 ms | 0.5–3.8 ms | 33 ms |
| English | 59 k words | 4.5 ms | 12 ms | 50 ms |

Full output: `replay-report.txt` and `replay-report-en.txt` in the plan's workspace.

## Running it again

The test does nothing unless told where the batches are, so a plain `./gradlew test` stays fast —
one batch of 10 000 gestures adds two minutes. Either way works:

- write the directory's path into `.superpowers/swipe-data-dir.txt` (git-ignored), or
- export `SWIPE_DATA_DIR`, and `SWIPE_REPORT` for an **absolute** output path — tests run with `app/`
  as their working directory, so a relative one lands somewhere surprising or not at all.

## What this says

**Recall is well short of the spec's ≥ 90 % / ≥ 97 %**, and short on an index that is *easier* than
the real one: 59 k words at the top end against a planned cap of 150 000. Nothing here is a reason
to abandon the approach — the scorer has never been tuned, and these are the starting constants the
plan said were starting constants — but it does mean the second plan should not be written as if
integration were the only thing left.

**Latency is the harder finding.** Time grows with the index, and the English run at 59 k words
already sits at a 12 ms p95 and a 50 ms worst case *on a desktop JVM*. The spec's budget is 50 ms on
a phone, which is several times slower, and a decode happens repeatedly while the finger is still
moving. The earlier 60–120 ms estimate was not pessimism. The next section measures where that time
goes.

**The shape of the gap is informative.** Top-3 at 80 % with a uniform prior on Czech means the right
word is usually *in* the candidate set and ranked wrong, not pruned away. That points at the scoring
weights and the degenerate shape channel already ledgered as a deferred minor, rather than at the
pruning radius being too tight.

## What pruning removes

Measured through the decoder's own gate (`SwipeDecoder.pruneHistogram`), so this is what the hot
loop does, counting instead of scoring. Every (gesture, word) pair, 586 million of them on the
English set:

| gate | Czech (10 414 words) | English (58 618 words) |
|---|---|---|
| too short | 0.1 % | 0.0 % |
| **first key** | **86.7 %** | **87.3 %** |
| **last key** | **11.0 %** | **9.8 %** |
| not covered | 0.0 % | 0.0 % |
| length | 1.4 % | 1.9 % |
| **reaches the scorer** | **0.87 %** | **0.95 %** |

Two map lookups remove 97 % of the index, and the figure is stable across two languages and a 5.6×
difference in index size. The pruning design works.

**But the cheap gates are only cheap per word, and they run on every word.** The gate walk alone
costs 45–52 ns per word per decode, measured consistently on both sets — which means it is linear in
the index and nothing about it gets cheaper as the vocabulary grows:

| | Czech | English |
|---|---|---|
| gates alone, median | 0.47 ms | 3.04 ms |
| gates alone, p95 | 0.75 ms | 4.68 ms |
| whole decode, median | 1.02 ms | 4.49 ms |
| whole decode, p95 | 3.81 ms | 11.8 ms |
| words scored, median | 71 | 303 |
| words scored, p95 | 252 | 2 000 |
| words scored, worst | 424 | 5 833 |

Scoring costs about 4 µs per surviving word, also stable across both sets. So a decode is two linear
terms: the gate walk over the whole index, and the scorer over ~0.95 % of it.

**Extrapolated to the planned 150 000-word cap**, holding both per-unit costs: gates ≈ 7.8 ms
median, scorer ≈ 3.1 ms median, so ≈ 11 ms median and ≈ 32 ms p95 *on this desktop JVM*. A phone
doing scalar float work in ART is commonly 3–6× slower, which puts the median at 35–65 ms against a
50 ms budget, and the p95 far past it — and a decode runs repeatedly while the finger is still
moving. **The 150 000-word cap is not reachable with a linear scan.**

Two things follow, in this order:

1. ~~**Bucket the index by first key, then by last key.**~~ **Done** — see the next section. Both
   gates read nothing but a word's first and last letter, so one test per *letter* answers for
   every word with it.
2. **Then fix the tail, which bucketing does not touch.** Once the scan is gone, the p95 is the
   survivor count: 2 000 words scored at 59 k, extrapolating to ~5 000 at 150 k, or ~20 ms of
   scoring on a desktop. The length gate is the candidate — it removes only 1.9 %, which for the
   one gate that looks at the stroke's *shape* rather than its ends is close to doing nothing.
   Either it is tuned far too loose, or an interior-key gate (did the stroke pass anywhere near the
   word's middle letters?) is the missing third cheap test.

The accuracy gap and the latency gap point at the same place from opposite directions: too many
wrong words are surviving to be scored.

## What bucketing bought

`WordBuckets` groups the index by each word's first and last letter, built once per index and never
per decode. The walk then tests a letter and rejects its whole group. **The stage histogram came
back byte-identical** — the same 511 933 010 words rejected at `FIRST_KEY`, the same 5 555 335
surviving — which is the measurement that matters: nothing about which words are candidates changed,
only how long it took to find out.

| English set, 58 618 words | linear scan | bucketed |
|---|---|---|
| key-gate distance tests, median | up to 117 236 | **111** |
| gates alone, median | 3.04 ms | **0.28 ms** |
| gates alone, p95 | 4.68 ms | **1.20 ms** |
| whole decode, median | 4.49 ms | **1.39 ms** |
| whole decode, p95 | 11.8 ms | **8.25 ms** |

On the Czech set, at 10 414 words, the gates went from 0.47 ms to 0.075 ms median and a whole decode
from 1.02 ms to 0.47 ms.

**Re-extrapolated to 150 000 words:** gates ≈ 0.7 ms median and 3.1 ms p95; the scorer, unchanged at
~3.7 µs per surviving word, ≈ 2.9 ms median and ~19 ms p95. So ≈ 3.6 ms median (was 11 ms) and
≈ 22 ms p95 (was 32 ms) on this desktop JVM — which at the 3-6× phone factor is **11-22 ms at the
median, inside the 50 ms budget**, and 66-132 ms at the p95, still outside it.

That is the predicted outcome: the median was the scan, and the scan is gone. **The tail is now
entirely the scorer**, running on the 2 000-word p95 survivor count, so item 2 above is the whole
remaining latency problem.

One behaviour change fell out of this, and it is worth recording because it was invisible until the
numbers moved. Ranking had been breaking exact score ties by whichever order the index happened to
be walked in; bucketing changed that order and a replay's top-1 shifted by half a point on nothing
else. Ties are now broken by spelling, which makes a decode independent of index order — and *not*
by prior, since the prior is already one of the three channels inside the score. The uniform-prior
figures above therefore differ from the pre-bucketing run by a few tenths of a point in both
directions; the frequency-prior top-1 is identical to the digit, because real priors leave almost
no exact ties.

## What it is not

- Not Olda's thumbs. Someone else's hand, someone else's phone, someone else's keyboard size.
- Not an unbiased sample. These recordings were gathered through the closed Google library, so
  strokes it rejected outright are under-represented.
- Not the real vocabulary. A 150 000-word index from the installed dictionaries adds distractors
  this run never saw, and brings a real language prior these runs had to fake.
