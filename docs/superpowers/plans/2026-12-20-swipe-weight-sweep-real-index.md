# Swipe weight and cap re-sweep against a real index — implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Choose `ScoreWeights` and `IndexBuilder.DEFAULT_CAP` from a sweep run against an index built from real dictionaries, replacing values tuned against an index that leaked the answer.

**Architecture:** The phone builds the index, because the dictionary walk is native; the JVM sweeps it, because the grid, the replay harness and the report format already exist in `app/src/sharedTest`. One opt-in JVM test reads a serialised index and the 850-gesture slice, runs the existing 30-point `WEIGHT_GRID` at each cap, and writes a report naming both inputs by digest. The chosen point is then confirmed on the device, where it will actually run.

**Tech Stack:** Kotlin, JUnit/kotlin.test, the existing `SwipeHarness` (`app/src/sharedTest`), `adb` and `tools/run-device-tests.sh`.

**Spec:** `docs/superpowers/specs/2026-12-20-swipe-weight-sweep-real-index-design.md`

## Global Constraints

- **No recording and no dictionary enters this repository.** Both inputs reach the sweep by environment variable or the git-ignored pointer, exactly as `SWIPE_DATA_DIR` does in `app/src/test/java/helium314/keyboard/swipe/harness/ReplayData.kt`. The test is a no-op without them.
- **No network, ever** (`CLAUDE.md`): the index is built on the phone from dictionaries already installed there.
- **A point must beat the incumbent by ≥ 3.4 points of top-1** (2σ at n = 850, p ≈ 0.47) to be preferred. Ties go to the smaller cap, then to the weighting with a dial at its default.
- **On-device runs go through `tools/run-device-tests.sh`**, never `./gradlew connectedInstrumentedAndroidTest`, which uninstalls the app and takes its data with it.
- The incumbent to beat is `ScoreWeights(location = 1f, shape = 1f, prior = 0.6f)` at `DEFAULT_CAP = 100_000`, measured on device at **top-1 0.4329 / top-3 0.5741**.

## Review Focus

1. **A rejected index file reads as "no data" and the sweep passes empty.** `WordIndex.read` returns `null` on a wrong fingerprint or a truncated file; the three on-device tests already spent two green runs measuring nothing this way. Covered in Task 2, Step 1.
2. **A gestures file with no labelled records** divides by zero and reports top-1 `NaN` or `0.0`, which reads as a catastrophic regression rather than an empty input. Covered in Task 2, Step 1.
3. **A cap larger than the index** silently yields `take(cap)` = the whole index, so two rows claim different caps and carry identical numbers. The report must print the effective word count. Covered in Task 2, Step 5.
4. **`DEFAULT_CAP` is load-bearing elsewhere:** `WordIndex.MAX_WORDS` is `4 × DEFAULT_CAP`, and `PersonalWords` documents that merging into a base already at the cap evicts the lowest-prior words. Raising it changes both. Covered in Task 4, Step 2.
5. **A larger cap moves the first-swipe wait**, which is background work today (1.6 s + 2.7 s at 150 000) and is not in any test. Covered in Task 5, Step 3, which reads the build time out of the device report rather than assuming it.

---

### Task 1: Build a 300 000-word index on the phone and collect it

The sweep needs an index larger than the 150 000 already built, because recall was still rising at
the top of the measured range. It also needs that file off the phone — today it lands in internal
storage, where `run-device-tests.sh` cannot reach it and only a `debug` install can.

**Files:**
- Modify: `app/src/androidTest/java/helium314/keyboard/swipe/SwipeIndexOnDeviceTest.kt`

**Interfaces:**
- Consumes: `IndexBuilder.fromDictionaryFile`, `IndexBuilder.merge`, `WordIndex.write`, the existing `FINGERPRINT = "on-device-measurement"`.
- Produces: `real-index.bin` and `index-report.txt` under `getExternalFilesDir(null)/swipe/`, which `tools/run-device-tests.sh` pulls; `CAPS` ending at `300_000`.

- [ ] **Step 1: Add `300_000` to `CAPS` and copy the outputs to external storage**

In the companion object, `CAPS` becomes `listOf(25_000, 50_000, 75_000, 100_000, 150_000, 300_000)`.
After the report is written, copy `real-index.bin` and `index-report.txt` into
`InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)/swipe/`,
creating the directory. Keep the internal copies: the decode test reads `index.bin` from there and
a second run should not have to rebuild.

- [ ] **Step 2: Run the suite on the phone**

Run: `ANDROID_HOME="$LOCALAPPDATA/Android/Sdk" bash tools/run-device-tests.sh --keep`
Expected: `OK (3 tests)`, and a run time in minutes rather than the 0.05 s a fixture-less run takes.

- [ ] **Step 3: Verify the pulled files**

Expected: under `build/device-tests/<timestamp>/files/swipe/`, a `real-index.bin` of roughly 4 MB
and an `index-report.txt` whose sweep table has a `300000` row. If that row is absent, the merge
ran out of words before the cap — record the effective count and carry on; the sweep covers what
exists.

- [ ] **Step 4: Commit**

```bash
git add app/src/androidTest/java/helium314/keyboard/swipe/SwipeIndexOnDeviceTest.kt
git commit -m "test: build the on-device index to 300k and leave it where the script can collect it"
```

---

### Task 2: The JVM sweep against a real index

**Files:**
- Create: `app/src/test/java/helium314/keyboard/swipe/harness/RealIndexWeightSweepTest.kt`
- Create: `app/src/test/java/helium314/keyboard/swipe/harness/RealIndexInputs.kt`
- Test: the same two files — the loader's guards are unit-tested; the sweep itself is opt-in.

**Interfaces:**
- Consumes: `SwipeHarness.parse(InputStream)`, `SwipeHarness.weightSweep(records, index, grid, tuning)`, `WordIndex.read(File, String)`, `PruneTuning(minimumScore = 0f)` and `PruneTuning()` (whose default floor is `0.5f`), `RecordedBatchReplayTest`'s `WEIGHT_GRID` shape (5 shape weights × 6 prior weights).
- Produces: `internal fun realIndexFile(): File?`, `internal fun realGesturesFile(): File?`, `internal fun loadRealIndex(file: File): WordIndex`, `internal fun usableRecords(records: List<RecordedGesture>): List<RecordedGesture>`.

- [ ] **Step 1: Write the failing tests for the two guards**

In `RealIndexWeightSweepTest.kt`:

```kotlin
@Test fun loadRealIndexRejectsAFileTheFingerprintDoesNotMatch() {
    val file = File.createTempFile("index", ".bin").also { it.writeText("not an index") }
    val thrown = assertFailsWith<IllegalStateException> { loadRealIndex(file) }
    assertTrue(thrown.message!!.contains(file.name), "the message must name the file")
}

@Test fun usableRecordsRejectsASetWithNothingLabelled() {
    val unlabelled = listOf(recordWithNoTarget())
    assertFailsWith<IllegalStateException> { usableRecords(unlabelled) }
}
```

`recordWithNoTarget()` is a local helper building one `RecordedGesture` with `targetWord = null`;
copy the construction from `SwipeHarnessTest`.

- [ ] **Step 2: Run them to verify they fail**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests '*RealIndexWeightSweepTest*'`
Expected: FAIL — unresolved reference `loadRealIndex`.

- [ ] **Step 3: Implement the loader and the guard in `RealIndexInputs.kt`**

`realIndexFile()` reads `SWIPE_REAL_INDEX`, `realGesturesFile()` reads `SWIPE_REAL_GESTURES`, both
blank-tolerant and both returning `null` when unset, following `recordedDataDir()`'s shape — but
**no pointer-file fallback**: these two files are produced per measurement, not configured once.
`loadRealIndex` calls `WordIndex.read(file, "on-device-measurement")` and throws
`IllegalStateException` naming the file when it returns `null`; `usableRecords` keeps records with
`activeMode` and a non-empty `targetWord` and throws when none remain. The point of both throws is
that a fixture problem must never read as a measurement.

- [ ] **Step 4: Run them to verify they pass**

Run: the command from Step 2.
Expected: PASS, 2 tests.

- [ ] **Step 5: Write the sweep**

`@Test fun sweepWeightsAndCapsAgainstTheRealIndex()` returns early when either file is unset. It
loads the index through `loadRealIndex` and the gestures through `SwipeHarness.parse` into `usableRecords`, then for each cap in
`listOf(25_000, 50_000, 75_000, 100_000, 150_000, 300_000)` that does not exceed
`index.words.size`, truncates once with `WordIndex(index.words.take(cap))` and runs
`SwipeHarness.weightSweep` twice over that one truncation — `PruneTuning(minimumScore = 0f)` and
`PruneTuning()` — reusing it across all 30 points. The report carries, in this order: the SHA-256
of both input files and their byte sizes, the record count, and per cap a header line giving the
**effective** `words.size` followed by `RecordedBatchReplayTest`'s column layout
(`shape prior top1@0 top3@0 top1@.5 top3@.5 decode us(med/p95)`). It goes to `SWIPE_REPORT` when
set, else `real-index-sweep.txt` beside the index file.

- [ ] **Step 6: Verify the sweep is inert without its inputs**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests`
Expected: the full suite still green at **zero** failures, and no report written.

- [ ] **Step 7: Commit**

```bash
git add app/src/test/java/helium314/keyboard/swipe/harness/RealIndexWeightSweepTest.kt app/src/test/java/helium314/keyboard/swipe/harness/RealIndexInputs.kt
git commit -m "test: sweep the scoring weights and the cap against a real-dictionary index"
```

---

### Task 3: Run the sweep and decide

**Files:**
- Create: `docs/superpowers/notes/2026-12-20-real-index-weight-sweep.md`

**Interfaces:**
- Consumes: Task 1's `real-index.bin`, the `gestures.json` already on the phone's external storage, Task 2's test.
- Produces: the chosen `ScoreWeights` and cap, argued in the note, for Task 4 to ship.

- [ ] **Step 1: Run the sweep**

```bash
SWIPE_REAL_INDEX=<pulled real-index.bin> SWIPE_REAL_GESTURES=<pulled gestures.json> \
  ./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests '*RealIndexWeightSweepTest*'
```
Expected: PASS, and a report whose every cap row names its effective word count.

- [ ] **Step 2: Apply the decision rule and write the note**

The note records: both digests, the whole table, the incumbent's row (`shape 1.0, prior 0.6` at cap
100 000, against the device's 0.4329 / 0.5741 as a cross-check that the JVM and the phone agree),
the winning row, the margin, and whether that margin clears 3.4 points. **If nothing clears it, the
incumbent ships and the note says so** — a sweep that changes nothing is a result, and this one
would mean the leaked prior had been flattering a tuning that was right anyway. Also record what
the prior's weight did across the grid, since the design predicts it matters less with a real
dictionary, where the Czech prior is nearly flat.

- [ ] **Step 3: Commit**

```bash
git add docs/superpowers/notes/2026-12-20-real-index-weight-sweep.md
git commit -m "docs: what the weights and the cap measure against a real index"
```

---

### Task 4: Ship the chosen constants

Skip this task entirely if Task 3 found no point clearing the margin; say so in the commit log of
Task 5 instead.

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/swipe/SwipeScorer.kt`
- Modify: `app/src/main/java/helium314/keyboard/swipe/IndexBuilder.kt`

**Interfaces:**
- Consumes: Task 3's decision.
- Produces: new defaults on `ScoreWeights` and `IndexBuilder.DEFAULT_CAP`.

- [ ] **Step 1: Change the two constants and rewrite what documents them**

`ScoreWeights`' KDoc currently says `0.6` "rests on the batch whose prior leaks" and asks for this
re-run; replace that passage with what it was measured against this time, naming the note. The same
goes for the paragraph above `DEFAULT_CAP` saying the recall figures "are no longer reproducible
from this code" — they are, and the note says how.

- [ ] **Step 2: Check what the cap is load-bearing for**

Read `WordIndex.MAX_WORDS` (`4 × DEFAULT_CAP`) and `PersonalWords`' merge, whose KDoc warns that a
base already at the cap evicts the lowest-prior words when personal words are merged in. Record in
the note what the new cap does to each. If `MAX_WORDS` would now exceed what `WordIndex.read`
should accept from disk, say so rather than quietly widening the guard.

- [ ] **Step 3: Run the whole unit suite**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests`
Expected: zero failures. `SwipeScorerGoldenTest` names its weights explicitly rather than taking
the defaults, so it is not expected to move; `SwipeDecoderTest` does construct decoders on the
defaults, and a failure there is a real behaviour change to explain, not a number to update.

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/helium314/keyboard/swipe/SwipeScorer.kt app/src/main/java/helium314/keyboard/swipe/IndexBuilder.kt
git commit -m "feat: tune the swipe weights and the index cap on a real-dictionary measurement"
```

---

### Task 5: Confirm the shipped point on the phone

**Files:**
- Modify: `docs/superpowers/notes/2026-12-20-real-index-weight-sweep.md`

**Interfaces:**
- Consumes: Task 4's defaults, which `SwipeIndexOnDeviceTest` picks up through `SwipeDecoder`'s own defaults.

- [ ] **Step 1: Re-run the on-device suite**

Run: `ANDROID_HOME="$LOCALAPPDATA/Android/Sdk" bash tools/run-device-tests.sh`
Expected: `OK (3 tests)`, minutes not milliseconds, and the daily `optimized` build reinstalled with
the IME re-selected when it finishes.

- [ ] **Step 2: Compare the phone against the JVM**

Take the new cap's row from the pulled `index-report.txt` and the same cap's row from the sweep
report. Expected: top-1 within 3.4 points — the same margin, since the same noise governs both. A
wider gap means the two are not running the same thing, and that is the finding, not a rounding
difference to wave through.

- [ ] **Step 3: Append the confirmation to the note**

Record both rows, the index build time per dictionary at the new cap, and the decode median and p95
against the 50 ms budget. If the build time has grown into seconds, say what a first swipe after a
dictionary import now waits for.

- [ ] **Step 4: Commit**

```bash
git add docs/superpowers/notes/2026-12-20-real-index-weight-sweep.md
git commit -m "docs: the shipped tuning, confirmed on the phone"
```
