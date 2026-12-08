# Swipe scorer weight sweep — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Measure top-1 recall across the scorer's weight space on the recorded gesture batches, then ship the weights that measurement picks.

**Architecture:** `SwipeDecoder` already accepts `weights: ScoreWeights`, so the sweep needs no production change. A new `SwipeHarness.weightSweep` runs the grid and returns one row per point; `RecordedBatchReplayTest` prints it as a fourth sweep block beside the three already there. Only `ScoreWeights`' defaults change, and only after the numbers are in.

**Tech Stack:** Kotlin, `kotlin.test` on JUnit 4, Gradle, Java 21 test toolchain.

**Spec:** `docs/superpowers/specs/2026-12-08-swipe-weight-sweep-design.md`

## Global Constraints

- **The sweep changes no production code.** `SwipeDecoder.kt:95` already takes `weights`; the only production edit in this plan is `ScoreWeights`' three defaults in `SwipeScorer.kt:9`, in Task 3.
- **No gate default moves.** `minimumScore` stays `0.5f`, the traversal and length tuning stay as they are, the combiner keeps its form, and no channel is added. Those are the spec's non-goals.
- **Only two degrees of freedom.** The combiner divides by `location + shape + prior`, so `location` is held at `1f` throughout and the other two are read relative to it.
- **The sweep uses the real prior**, `SwipeHarness.indexFrom(records, uniformPrior = false)`, unlike the three existing sweeps. Under a uniform prior the prior channel carries no information, so a uniform-prior weight sweep measures nothing.
- **Every figure is a ceiling.** The replay index is built from each batch's own targets. The report's existing two header lines — "development signal, NOT the baseline" and "index = the batch's own targets" — stay exactly as they are, and the note repeats the caveat.
- `ScoreUnchangedTest` is pinned to `ScoreWeights(location = 1f, shape = 1f, prior = 0.3f)` explicitly, so its goldens keep protecting the allocation rewrite instead of tracking new defaults.
- `// SPDX-License-Identifier: GPL-3.0-only` stays at the top of every file touched, and every new file gets it.
- Tests need the **Java 21** toolchain (already configured). Test task: `:app:testDebugNoMinifyUnitTest` (`testBuildType = "debugNoMinify"`). **The baseline is 8 known pre-existing failures, not zero.**
- The replay harness only runs when `SWIPE_DATA_DIR` or `../.superpowers/swipe-data-dir.txt` (relative to `app/`) names a directory of `*.gestures.json.zst`. It reads **one directory at a time**, so Czech and English are separate runs. `SWIPE_REPORT` must be an absolute path.
- `build.gradle.kts` is modified in the working tree by an AGP bump that predates this work. **It must not be committed by any task here.**
- Branch `feat/swipe-weight-sweep`, cut from `main` at `8eff1eb0`. The current branch `feat/autocaps-override` belongs to an open PR and is not the base.

## Review Focus

1. **A high prior weight promotes candidates the shipped `minimumScore = 0.5f` then rejects.** Scores are a weighted mean including `word.prior`, and most words in a batch index carry a low prior, so a prior-heavy weighting drags winning scores toward the floor. A weight pair that wins at no floor and loses at the shipped one is worthless on the phone. Task 2 reports top-1 and top-3 at **both** floors for every grid point for this reason, and what ships is decided on the `0.5` column.
2. **`ScoreWeights(0f, 0f, 0f)`** — the combiner divides by the weights' sum. `scoreOrNaN` returns `0f` when the sum is `<= 0f`; a reasonable person expects "nothing offered", not NaN ordering. Pinned in Task 1.
3. **A negative weight** is constructible and silently breaks the `0f..1f, higher is better` contract that `SwipeScorer`'s KDoc states throughout: `(−1·location + 1·shape + 0.3·prior) / 0.3` can exceed `1f`, and every floor comparison downstream assumes it cannot. The grid in Task 2 is non-negative by construction and nothing validates that. **Deliberately not pinned by a test** — a test asserting that a score exceeds `1f` would fail the day someone adds the `require` that fixes it, so this is left as a judgement for the reviewer rather than calcified.
4. **An empty grid.** A sweep header with no rows under it reads as "the sweep found nothing" rather than "the sweep did not run". Task 1 pins that an empty grid returns an empty list, and Task 2's header line carries the grid size.
5. **A batch with no active, labelled gestures.** Every row would read `0.0000 / 0.0000`, which is indistinguishable from "these weights destroyed recall". Task 2's sweep header carries the usable-gesture count so a zero-sample batch is unmistakable.

---

## File Structure

| File | Responsibility |
|---|---|
| `app/src/sharedTest/java/helium314/keyboard/swipe/harness/SwipeHarness.kt` | gains `WeightRow` and `weightSweep` — the instrument, beside `run`, `prune` and `offeredPerGesture` it already owns. In `sharedTest` so the androidTest measurements can reuse it. |
| `app/src/test/java/helium314/keyboard/swipe/harness/SwipeHarnessTest.kt` | the instrument's tests, on the committed two-gesture fixture, so they run on a plain `./gradlew test` with no recorded data. |
| `app/src/test/java/helium314/keyboard/swipe/harness/RecordedBatchReplayTest.kt` | the fourth sweep block and the grid constants. |
| `app/src/main/java/helium314/keyboard/swipe/SwipeScorer.kt` | `ScoreWeights`' defaults and their KDoc — the only production change. |
| `app/src/test/java/helium314/keyboard/swipe/SwipeScorerTest.kt` | one test pinning the shipped defaults to what was measured. |
| `app/src/test/java/helium314/keyboard/swipe/ScoreUnchangedTest.kt` | its `weights` pinned explicitly, so the goldens stop tracking the defaults. |
| `docs/superpowers/notes/2026-12-08-swipe-weight-sweep.md` | the outcome: the grid, the choice, the held-out figures, the plateau shape. The input to the B-or-not decision. |

**A deviation from the design, stated here rather than discovered during execution.** The design says the sweep is "a fourth sweep block in `RecordedBatchReplayTest` ... in the style of the three already there", and the report block is exactly that. The loop body, however, goes into `SwipeHarness.weightSweep` rather than inline, because `RecordedBatchReplayTest` returns early without recorded data and so nothing inline in it can ever be tested. The three existing sweeps are untested for that reason. This one gets a tested instrument and an identical-looking report block; the cost is one more public function in the harness.

---

### Task 1: `SwipeHarness.weightSweep`

**Files:**
- Modify: `app/src/sharedTest/java/helium314/keyboard/swipe/harness/SwipeHarness.kt`
- Test: `app/src/test/java/helium314/keyboard/swipe/harness/SwipeHarnessTest.kt`
- Also commit: `docs/superpowers/specs/2026-12-08-swipe-weight-sweep-design.md` (approved, still untracked)

**Interfaces:**
- Consumes: `SwipeHarness.run(records, decoder, index): HarnessReport` (fields `top1`, `top3`, `medianMicros`, `p95Micros`), `SwipeDecoder(index, weights, tuning, sampleCount)`, `ScoreWeights(location, shape, prior)`, `PruneTuning(minimumScore = ...)`.
- Produces:
  ```kotlin
  data class WeightRow(
      val weights: ScoreWeights,
      val top1: Float,
      val top3: Float,
      val medianMicros: Long,
      val p95Micros: Long,
  )

  fun weightSweep(
      records: List<RecordedGesture>,
      index: WordIndex,
      grid: List<ScoreWeights>,
      tuning: PruneTuning,
  ): List<WeightRow>
  ```
  `tuning` has **no default on purpose**: the floor is the one thing that can make this sweep lie, so every caller states it.

- [ ] **Step 1: Write the four failing tests** in `SwipeHarnessTest.kt`, in its existing style (backtick-free method names, a KDoc saying what each is for). `records` and `indexOf(vararg words)` already exist in that class.

```kotlin
@Test fun theSweepReturnsOneRowPerGridPointInOrder() {
    val grid = listOf(
        ScoreWeights(shape = 0f, prior = 0f),
        ScoreWeights(shape = 1f, prior = 0.3f),
        ScoreWeights(shape = 2f, prior = 1.2f),
    )
    val rows = SwipeHarness.weightSweep(records, indexOf("hey"), grid, PruneTuning())
    assertEquals(grid, rows.map { it.weights })
}

/** The sweep's rows have to be comparable with every other figure in the report, so a row at the
 *  defaults must be the plain run — this is what catches a sweep that quietly built its decoder
 *  with different tuning or a different sample count. */
@Test fun aSweepAtTheDefaultsAgreesWithAPlainRun() {
    val index = indexOf("hey")
    val plain = SwipeHarness.run(records, SwipeDecoder(index), index)
    val row = SwipeHarness.weightSweep(records, index, listOf(ScoreWeights()), PruneTuning()).single()
    assertEquals(plain.top1, row.top1)
    assertEquals(plain.top3, row.top3)
}

@Test fun anEmptyGridSweepsNothing() {
    assertEquals(
        emptyList(),
        SwipeHarness.weightSweep(records, indexOf("hey"), emptyList(), PruneTuning()),
    )
}

/** The combiner divides by the weights' sum. At zero `scoreOrNaN` returns `0f`, so every candidate
 *  falls below any floor above zero and the strip is empty — "nothing offered", not NaN ordering. */
@Test fun allZeroWeightsOfferNothingRatherThanNaN() {
    val rows = SwipeHarness.weightSweep(
        records, indexOf("hey"),
        listOf(ScoreWeights(location = 0f, shape = 0f, prior = 0f)),
        PruneTuning(minimumScore = 0.01f),
    )
    assertEquals(0f, rows.single().top3)
}
```

- [ ] **Step 2: Run them and watch them fail**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "helium314.keyboard.swipe.harness.SwipeHarnessTest" --rerun-tasks`
Expected: compilation failure, `unresolved reference: weightSweep`.

- [ ] **Step 3: Implement `WeightRow` and `weightSweep`** in `SwipeHarness.kt`, beside `offeredPerGesture`. One `SwipeDecoder(index, weights = point, tuning = tuning)` and one `run` per grid point, mapped into a row. KDoc says what the function is for, that the caller owns the floor and why, and that the prior channel is dead under a uniform-prior index so callers must pass a frequency-prior one.

- [ ] **Step 4: Run them and watch them pass**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "helium314.keyboard.swipe.harness.SwipeHarnessTest" --rerun-tasks`
Expected: PASS, 0 failures.

- [ ] **Step 5: Commit** — the design doc rides along, since it is the approved spec this plan argues from and is still untracked.

```bash
git add docs/superpowers/specs/2026-12-08-swipe-weight-sweep-design.md \
        docs/superpowers/plans/2026-12-08-swipe-weight-sweep.md \
        app/src/sharedTest/java/helium314/keyboard/swipe/harness/SwipeHarness.kt \
        app/src/test/java/helium314/keyboard/swipe/harness/SwipeHarnessTest.kt
git commit -m "test(swipe): add a weight sweep to the replay harness"
```

---

### Task 2: The report block, the runs, and the note

**Files:**
- Modify: `app/src/test/java/helium314/keyboard/swipe/harness/RecordedBatchReplayTest.kt`
- Create: `docs/superpowers/notes/2026-12-08-swipe-weight-sweep.md`

**Interfaces:**
- Consumes: `SwipeHarness.weightSweep(records, index, grid, tuning): List<WeightRow>` from Task 1.
- Produces: the chosen `ScoreWeights(location = 1f, shape = S, prior = P)` pair, recorded in the note, which Task 3 ships.

**This task has no RED→GREEN cycle.** Its deliverable is numbers and a note; the report block cannot be unit-tested, which is why Task 1 exists. Its verification is the report files and the suite staying green.

- [ ] **Step 1: Add the grid constants** to the companion object of `RecordedBatchReplayTest`, in the style of `RADII` / `MISSES` / `SAMPLE_COUNTS` / `FLOORS` — each with a KDoc saying why that range is the interesting one.

```kotlin
/** Relative to `location`, held at 1f: the combiner divides by the weights' sum, so scaling all
 *  three changes nothing. 0f asks whether the channel earns its place at all; 2f asks what happens
 *  when it outweighs the other two together. */
val SHAPE_WEIGHTS = listOf(0f, 0.25f, 0.5f, 1f, 2f)

/** `0.3f` is the never-questioned starting value and sits in the middle. Switching the prior on at
 *  that weight is worth 29 points of top-1 against 10 of top-3, so the range runs up to where it
 *  dominates both channels and down to off. Non-negative throughout: a negative weight would put
 *  scores outside the `0f..1f` the whole engine assumes. */
val PRIOR_WEIGHTS = listOf(0f, 0.15f, 0.3f, 0.6f, 1.2f, 2.4f)

/** 30 points, two dials. */
val WEIGHT_GRID = SHAPE_WEIGHTS.flatMap { shape ->
    PRIOR_WEIGHTS.map { prior -> ScoreWeights(location = 1f, shape = shape, prior = prior) }
}
```

- [ ] **Step 2: Add the fourth sweep block** at the end of the per-batch loop in `replayEveryBatchInTheGivenDirectory`, after the sample-count sweep, in the same shape as the three above it: a comment saying what is measured and why, a header line, a column header, a loop, one formatted row.

It differs from the three above it in two ways the comment must state. The index is the **frequency** one, because the prior's weight is a dial and a uniform prior leaves that channel carrying no information. And every point is run **twice** — at no floor and at the shipped `minimumScore = 0.5f` — because the floor is the one thing that can make this sweep lie: a prior-heavy weighting promotes candidates the floor then rejects. The `@0` columns answer "how high can this combiner reach", the `@.5` columns answer "what would a phone do", and the gap between them is what the note reports about the floor.

Two decisions the design left open, settled here: **rows stay per batch**, with no aggregate row, exactly as the three existing sweeps do — the train/held-out split is read off the per-batch tables, so collapsing them would destroy the thing the split needs. And there is **one pass, not a coarse pass then a refinement**: 30 points is already coarse, and at roughly 60 decoder passes per batch over ~620 gestures the whole grid costs minutes, so a two-stage search would buy nothing and halve the grid's readability.

```kotlin
val priorIndex = SwipeHarness.indexFrom(records, uniformPrior = false)
val usable = records.count { it.activeMode && !it.targetWord.isNullOrEmpty() }
val free = SwipeHarness.weightSweep(records, priorIndex, WEIGHT_GRID, PruneTuning(minimumScore = 0f))
val shipped = SwipeHarness.weightSweep(records, priorIndex, WEIGHT_GRID, PruneTuning())
report.appendLine("weight sweep (batch frequency prior, ${WEIGHT_GRID.size} points, $usable gestures)")
report.appendLine("  shape  prior  top1@0  top3@0  top1@.5 top3@.5  decode us(med/p95)")
for ((noFloor, withFloor) in free.zip(shipped)) {
    report.appendLine("  %5.2f  %5.2f  %.4f  %.4f   %.4f  %.4f  %6d/%-6d".format(
        noFloor.weights.shape, noFloor.weights.prior,
        noFloor.top1, noFloor.top3, withFloor.top1, withFloor.top3,
        withFloor.medianMicros, withFloor.p95Micros,
    ))
}
```

The grid size and gesture count are in the header so that an empty grid and a batch with no labelled gestures cannot be misread as a result.

- [ ] **Step 3: Verify the suite is unaffected with no recorded data**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "helium314.keyboard.swipe.*" --rerun-tasks`
Expected: PASS. `RecordedBatchReplayTest` returns early when no data directory is configured, so the new block must not change that.

- [ ] **Step 4: Commit the instrument before running it**

```bash
git add app/src/test/java/helium314/keyboard/swipe/harness/RecordedBatchReplayTest.kt
git commit -m "test(swipe): sweep the scoring weights in the batch replay report"
```

- [ ] **Step 5: Run the sweep on the three Czech batches**

Confirm `.superpowers/swipe-data-dir.txt` holds the Czech `data` path (see the `swipe-gesture-dataset` memory; the path is inside the `advanced-theming` worktree's scratch directory). Then, in the background, with an absolute `SWIPE_REPORT`:

```bash
SWIPE_REPORT="$PWD/../sweep-cs.txt" ./gradlew :app:testDebugNoMinifyUnitTest \
  --tests "helium314.keyboard.swipe.harness.RecordedBatchReplayTest" --rerun-tasks
```

Expected: the task passes and `sweep-cs.txt` holds, per batch, 30 weight rows after the three existing sweeps. Estimated a few minutes: 60 decoder passes per batch over ~620 gestures each, against the existing ~31.

- [ ] **Step 6: Run the same sweep on the English batch as held-out data**

Point the pointer file at the `data-en` directory, re-run with `SWIPE_REPORT="$PWD/../sweep-en.txt"`, then **put the pointer back to the Czech path**. The English batch is 10 000 gestures, so allow roughly ten minutes. If it exceeds half an hour, stop it and record in the note that English is unverified rather than guessing at it.

- [ ] **Step 7: Choose the weights, on `batch_1` and `batch_2` only**

Read `sweep-cs.txt`. The objective is **top-1 on the `@.5` columns** — the shipped floor is what a phone has — averaged over `batch_1` and `batch_2` (1 114 gestures). `batch_3` (758) and the English report are held out and must not inform the choice. A pair that wins top-1 while costing more than ~2 points of top-3 against the `shape = 1f, prior = 0.3f` row is rejected: a large top-3 regression means the right word left the strip entirely.

- [ ] **Step 8: Write the note** at `docs/superpowers/notes/2026-12-08-swipe-weight-sweep.md`, covering:
  - the grid, both floors, and the chosen pair with the training figures it was chosen on;
  - the held-out figures: `batch_3` and English at the chosen pair and at the old defaults;
  - **the plateau shape** — whether top-1 rises smoothly across the grid or flattens, and where. This is the input to the decision the sweep exists to reach: a `prior` driven to the top of the range with top-1 still short of 90 % says the averaging combiner is the binding constraint and the log-linear rewrite (approach B) is justified by measurement;
  - what the `@0` against `@.5` gap says about whether `minimumScore = 0.5f` is still free at the new weights — its KDoc's table was measured at the old ones;
  - the ceiling caveat: the index is built from each batch's own targets, so none of these are quality claims;
  - that the dataset still lives only in a git-ignored worktree scratch directory.

- [ ] **Step 9: Commit the note**

```bash
git add docs/superpowers/notes/2026-12-08-swipe-weight-sweep.md
git commit -m "docs(swipe): record what the weight sweep measured"
```

---

### Task 3: Ship the chosen weights

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/swipe/SwipeScorer.kt:9`
- Modify: `app/src/test/java/helium314/keyboard/swipe/SwipeScorerTest.kt`
- Modify: `app/src/test/java/helium314/keyboard/swipe/ScoreUnchangedTest.kt:33`

**Interfaces:**
- Consumes: the chosen `shape` and `prior` from Task 2's note.
- Produces: `ScoreWeights()`'s new defaults, which every call site without explicit weights picks up — `SwipeDecoder`'s own default parameter, and so the shipped keyboard.

- [ ] **Step 1: Write the failing test** in `SwipeScorerTest.kt`, with a KDoc naming the note as the provenance and saying what reverting it would cost.

```kotlin
/** The weights are a measurement, not a preference: swept over 1 872 recorded Czech gestures on
 *  2026-12-08 and chosen on two of the three batches. See
 *  `docs/superpowers/notes/2026-12-08-swipe-weight-sweep.md`. This pins the result so a later
 *  edit cannot quietly put the unmeasured starting values back. */
@Test fun theShippedWeightsAreTheMeasuredOnes() {
    assertEquals(1f, ScoreWeights().location)
    assertEquals(CHOSEN_SHAPE, ScoreWeights().shape)
    assertEquals(CHOSEN_PRIOR, ScoreWeights().prior)
}
```

`CHOSEN_SHAPE` and `CHOSEN_PRIOR` are the literal values from the note, written inline.

- [ ] **Step 2: Run it and watch it fail**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "helium314.keyboard.swipe.SwipeScorerTest" --rerun-tasks`
Expected: FAIL on the `shape` or `prior` assertion, reporting the old default.

- [ ] **Step 3: Change the defaults** in `ScoreWeights` and replace its KDoc's "Starting values" sentence with what was measured: the dataset, the date, that `location` is held at `1f` because the combiner divides by the sum, the top-1 the pair earned on the held-out batch, and a pointer to the note. Nothing else in `SwipeScorer.kt` changes.

- [ ] **Step 4: Run it and watch it pass**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "helium314.keyboard.swipe.SwipeScorerTest" --rerun-tasks`
Expected: PASS.

- [ ] **Step 5: Pin `ScoreUnchangedTest`** — `private val weights = ScoreWeights(location = 1f, shape = 1f, prior = 0.3f)`, with a sentence in the comment saying the goldens were captured at these weights and so must name them rather than follow the defaults.

- [ ] **Step 6: Verify the goldens survived**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "helium314.keyboard.swipe.ScoreUnchangedTest" --rerun-tasks`
Expected: PASS, all four tests. A failure here means the pin is wrong, not that the rewrite broke.

- [ ] **Step 7: Run the whole swipe package against the new defaults**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "helium314.keyboard.swipe.*" --rerun-tasks`
Expected: PASS. Any failure is a test that silently depended on the old weights; fix the test's expectation, not the defaults, and ledger it.

- [ ] **Step 8: Run the full suite**

Run: `./gradlew :app:testDebugNoMinifyUnitTest -PskipNetworkTests --rerun-tasks`
Expected: **8 failures, the known pre-existing ones** (`CharacterIteratorTest` ×2, `InputLogicTest.insertLetterIntoWordHangulFails`, `StringUtilsTest.detectEmojiAtStartFails`, `ParserTest` ×4). Read the count from `app/build/test-results/`, not from a Gradle line, and treat a run reporting `up-to-date` as having executed nothing.

- [ ] **Step 9: Commit**

```bash
git add app/src/main/java/helium314/keyboard/swipe/SwipeScorer.kt \
        app/src/test/java/helium314/keyboard/swipe/SwipeScorerTest.kt \
        app/src/test/java/helium314/keyboard/swipe/ScoreUnchangedTest.kt
git commit -m "feat(swipe): ship the measured scoring weights"
```

Delete `app/src/test/resources/somelist.temp` if `DictionaryTest` left it behind; it is not gitignored. `build.gradle.kts` stays out of every commit above.
