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
moving. The earlier 60–120 ms estimate was not pessimism. Pruning is where this is won: the three
gates in `SwipeDecoder.survivesPruning` are the thing to measure next — how many of the 59 k words
each one actually removes — before any scoring work.

**The shape of the gap is informative.** Top-3 at 80 % with a uniform prior on Czech means the right
word is usually *in* the candidate set and ranked wrong, not pruned away. That points at the scoring
weights and the degenerate shape channel already ledgered as a deferred minor, rather than at the
pruning radius being too tight.

## What it is not

- Not Olda's thumbs. Someone else's hand, someone else's phone, someone else's keyboard size.
- Not an unbiased sample. These recordings were gathered through the closed Google library, so
  strokes it rejected outright are under-represented.
- Not the real vocabulary. A 150 000-word index from the installed dictionaries adds distractors
  this run never saw, and brings a real language prior these runs had to fake.
