# Swipe scorer weight sweep — short design

**Size: a small change.** A fourth sweep in an existing harness, then two numbers change.

## Intent and the why

Phase 4's gate is swipe recall ≥ 90 % top-1 / ≥ 97 % top-3. Re-measured 2026-12-08 over all three
Czech batches (1 872 gestures): **44.7 % / 79.2 %** with a uniform prior, **73.8 % / 89.9 %** with a
frequency prior. English is worse. Olda chose to tune before revisiting the gate, and chose **top-1**
as the objective.

Every sweep run on this decoder so far was latency work — allocation-free scoring, the `SAMPLE_COUNT`
dead end, cached ideal path lengths. Recall has never been tuned, and `ScoreWeights`' own KDoc says
as much: *"Starting values: the baseline measurement is what makes them answerable, and tuning moves
these and nothing else."* `prior = 0.3f` has never been questioned, and switching the prior on is
worth 29 points of top-1 against 10 of top-3 — so the channel that decides *which* plausible word
wins is the one weighted lowest.

## Goals

- Find the weights that maximise top-1 on batches the sweep did not inform.
- Produce the evidence that decides whether the combiner itself is the limit — i.e. whether the
  log-linear rewrite (approach B below) is justified.
- Leave the sweep in the harness, so the next person re-runs it instead of re-deriving it.

## Non-goals

- Changing the combiner, adding a channel, or touching the gates.
- A neural reranker, or a context-aware prior from the dictionary's bigrams. Both are Phase 4, and
  the swipe design doc says this must not pre-empt it.
- Latency work. Weights do not change what gets scored, so the < 50 ms and < 30 MB budgets are
  untouched by construction.

## Anti-goals

Failures even if the thing technically works:

- **Weights fitted to one batch**, reported as if general.
- **The number presented as a quality claim.** The replay index is built from each batch's own
  targets, so every figure here is a ceiling. The report already says so in its header and that
  line stays.
- **Trading top-3 away for top-1.** Top-1 is the objective, but a large top-3 regression means the
  right word left the strip entirely, which is worse than second place.
- **Quietly spending `ScoreUnchangedTest`.** Its goldens protect the allocation rewrite, not the
  weights. Re-capturing them against new defaults would retire that protection without anyone
  deciding to.

## Constraints

- `SwipeDecoder` already takes `weights: ScoreWeights = ScoreWeights()` (`SwipeDecoder.kt:95`), so
  **the sweep needs no production change**. Only the defaults in `ScoreWeights` change, and only at
  the end.
- The sweep belongs in `RecordedBatchReplayTest`, beside the traversal-radius, minimum-score and
  sample-count sweeps that already follow this exact shape.
- **Only two degrees of freedom.** The combiner divides by `wL + wS + wP`, so scaling all three
  weights leaves every score identical. Fix `location = 1f` and sweep the other two.
- **This sweep must use the real prior.** The three existing sweeps all use the uniform prior
  deliberately — it is "the figure that measures shape and location alone". That reasoning inverts
  here: the prior's weight is one of the dials, and under a uniform prior the prior channel carries
  no information, so a uniform-prior weight sweep would measure nothing.
- The harness runs only when `SWIPE_DATA_DIR` or `.superpowers/swipe-data-dir.txt` points at the
  batches, so a plain `./gradlew test` stays unaffected. The dataset lives in a git-ignored worktree
  scratch directory — see the `swipe-gesture-dataset` note.
- Java 21 toolchain, as every test run here needs.

## Approaches

**A — sweep the three weights, change nothing else (chosen).** Cheap, no new production code, and
it is the only option that is also the *instrument*: judging B or C needs a train/validate loop and
a known-good weight baseline, and this builds both. Its ceiling is real — reweighting cannot fix the
combiner's form — and it is not expected to reach 90 % alone.

**B — replace the weighted average with a log-linear combiner,** so a near-zero channel vetoes a
word instead of being averaged into mid-table, and the prior acts as a log-probability rather than a
rank-normalised 0–1 term. Higher ceiling and the principled form, but it breaks the `0f..1f, higher
is better` contract documented throughout `SwipeScorer`, needs an epsilon story for `log(0)`, and
would still want this sweep afterwards. Deferred: starting here changes the model and the
measurement at once, and then neither explains the result.

**C — turn gate information into score information.** The pruning histogram is lopsided —
`FIRST_KEY` 86.7 %, `LAST_KEY` 11.0 %, `NOT_TRAVERSED` 0.9 % — so the traversal gate spends work
rejecting almost nothing. Whether the path turned or dwelt near each letter's key is strong evidence
that today only ever yields pass/fail. Probably the largest single win available, and genuinely new
feature design rather than tuning. Deferred.

## The design

A fourth sweep block in `RecordedBatchReplayTest.replayEveryBatchInTheGivenDirectory`, in the style
of the three already there: a header line, a column header, a loop, one formatted row per
combination.

- Build the index with `uniformPrior = false`, unlike the existing sweeps, for the reason under
  Constraints.
- Hold `location = 1f`. Sweep `shape` and `prior` over grids declared as named constants in the
  companion object with a comment saying why each range is the interesting one, as `RADII`,
  `MISSES`, `SAMPLE_COUNTS` and `FLOORS` all do.
- Each row reports `shape`, `prior`, `top1`, `top3`, and decode median/p95 — the timings as a
  control, since weights must not move them.
- **Train/held-out is a reading rule, not new machinery.** The report already prints per batch.
  Choose the weights on `batch_1` and `batch_2` (1 114 gestures); then read `batch_3` (758) and the
  English batch as held-out. Neither informs the choice.
- **What ships:** the chosen pair becomes the default in `ScoreWeights`. Nothing else changes.
- `ScoreUnchangedTest` is updated to pass `ScoreWeights(location = 1f, shape = 1f, prior = 0.3f)`
  explicitly, so its goldens keep protecting the allocation rewrite rather than tracking whatever
  the defaults become.
- Record the outcome in `docs/superpowers/notes/`, including the held-out figures and the plateau
  shape, because that note is the input to the B-or-not decision.

**The decision point this exists to reach:** if the best weights drive `prior` high and top-1 still
plateaus well short of 90 %, the averaging form is the binding constraint and B is justified by
measurement. If top-1 responds smoothly across the grid, there is more to get from tuning first.

## What's left to the builder

- The exact grid values and their justifying comments.
- Whether to print an aggregate row across batches, or leave the per-batch tables as the three
  existing sweeps do.
- Report column widths and formatting.
- How coarse a first pass to run before refining around the best region — a full fine grid over two
  dials across four batches is many decoder runs, and the existing sweeps are all single-pass.
