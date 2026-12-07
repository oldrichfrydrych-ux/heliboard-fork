# Swipe Decoder Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A shape-matching swipe decoder that turns a gesture into ranked words, measured offline against recorded swipes — with no keyboard integration, which is a second plan.

**Architecture:** Four layers, each testable without a device: a key map and path geometry; a word index built by walking the installed dictionaries and persisted to disk; a scorer with a location channel, a shape channel and the dictionary's prior; and an offline harness that replays recorded gestures and reports the spec's four numbers. The recorded JSON carries full key geometry, so every layer runs on the JVM.

**Tech Stack:** Kotlin, kotlinx.serialization (already a dependency), `java.util.Calendar`-era APIs only, JUnit 4 + Robolectric 4.16.1 for the two tasks that need a `Context`.

**Spec:** `docs/superpowers/specs/2026-11-29-swipe-decoder-design.md` (approved 2026-11-29).

## Global Constraints

- **No `INTERNET` permission, ever.** Vocabulary and model stay on the device.
- **`// SPDX-License-Identifier: GPL-3.0-only` as the first line of every new file.**
- All new code in `helium314/keyboard/swipe/`. **This plan touches no upstream file** — integration is the second plan.
- Targets from the spec, verbatim: **≥ 90 % top-1**, **≥ 97 % top-3**, **< 50 ms** per decode, **< 30 MB** added by the engine.
- minSdk 21, no new dependencies.
- The decoder never writes to any dictionary.
- **The harness defines its own copies of the recorded JSON's data classes.** `GestureDataGathering` is marked for deletion upstream; linking against it would take the harness with it.

## Review Focus

- **A tap, or a two-point path** reaches the decoder like any gesture and must return nothing rather than divide by zero in the shape channel. (Test in Task 1 and Task 4.)
- **A path over non-letter keys** — space, shift, enter, or off the keyboard's edge — must be scored or ignored, never crash the lookup. (Test in Task 1.)
- **A word whose letters are not all on the current layout** cannot be a candidate and must be dropped as the index is built, not at decode time. (Test in Task 2.)
- **No index yet** — dictionaries not installed, or the build still running — must give an empty result, so the caller can fall back. (Test in Task 2 and Task 4.)
- **A dictionary of a million words** must respect the cap and must not exhaust memory while finding the most probable N. (Test in Task 2.)

---

### Task 1: Key map and path geometry

**Files:**
- Create: `app/src/main/java/helium314/keyboard/swipe/KeyMap.kt`
- Create: `app/src/main/java/helium314/keyboard/swipe/SwipePath.kt`
- Test: `app/src/test/java/helium314/keyboard/swipe/KeyMapTest.kt`
- Test: `app/src/test/java/helium314/keyboard/swipe/SwipePathTest.kt`

**Interfaces:**
- Produces:
  - `data class KeyRect(val left: Int, val top: Int, val width: Int, val height: Int)` with `val centreX: Float` and `val centreY: Float`
  - `class KeyMap(keys: List<Pair<KeyRect, List<String>>>)` — each key with every string it can produce, its own label first — and `fun centreOf(char: Char): Pair<Float, Float>?`, `fun covers(word: String): Boolean`
  - `data class SwipePoint(val x: Float, val y: Float, val millis: Int)`
  - `object SwipePath` with `fun resample(points: List<SwipePoint>, count: Int): List<SwipePoint>` and `fun arcLength(points: List<SwipePoint>): Float`
  - `const val SAMPLE_COUNT = 64`

- [ ] **Step 1: Write the failing tests**

```kotlin
class KeyMapTest {
    private val map = KeyMap(listOf(
        KeyRect(0, 0, 10, 10) to listOf("c", "č", "ć"),
        KeyRect(10, 0, 10, 10) to listOf("e", "é", "ě"),
        KeyRect(20, 0, 10, 10) to listOf(" "),
    ))

    @Test fun aLetterIsFoundOnItsOwnKey() {
        assertEquals(5f to 5f, map.centreOf('c'))
    }

    /** Czech accents are popups over their base key, which is why swiping c-e-s-k-y gives česky. */
    @Test fun anAccentedLetterIsFoundOnItsBaseKey() {
        assertEquals(5f to 5f, map.centreOf('č'))
        assertEquals(15f to 5f, map.centreOf('ě'))
    }

    @Test fun matchingIgnoresCase() {
        assertEquals(5f to 5f, map.centreOf('C'))
    }

    @Test fun aLetterNotOnTheLayoutIsNotFound() {
        assertNull(map.centreOf('ж'))
    }

    /** Review Focus: a word the layout cannot spell can never be a candidate. */
    @Test fun coversSaysWhetherEveryLetterIsOnTheLayout() {
        assertTrue(map.covers("češe"))
        assertFalse(map.covers("žena"))
    }

    /** Review Focus: a space or a modifier is a key like any other to this map. */
    @Test fun aNonLetterKeyIsStillAKey() {
        assertEquals(25f to 5f, map.centreOf(' '))
    }
}

class SwipePathTest {
    private fun line(n: Int) = (0 until n).map { SwipePoint(it * 10f, 0f, it * 10) }

    @Test fun resamplingGivesTheRequestedCount() {
        assertEquals(64, SwipePath.resample(line(7), 64).size)
    }

    @Test fun resamplingKeepsTheEndpoints() {
        val out = SwipePath.resample(line(7), 64)
        assertEquals(0f, out.first().x)
        assertEquals(60f, out.last().x)
    }

    /** Equal spacing by distance, not by time: a slow start must not get more samples. */
    @Test fun resamplingIsUniformByArcLength() {
        val out = SwipePath.resample(listOf(
            SwipePoint(0f, 0f, 0), SwipePoint(10f, 0f, 500), SwipePoint(30f, 0f, 520)
        ), 4)
        assertEquals(listOf(0f, 10f, 20f, 30f), out.map { it.x })
    }

    /** Review Focus: a tap is not a gesture. */
    @Test fun aPathWithOneOrNoPointsResamplesToNothing() {
        assertTrue(SwipePath.resample(line(1), 64).isEmpty())
        assertTrue(SwipePath.resample(emptyList(), 64).isEmpty())
    }

    @Test fun arcLengthIsTheSumOfSegments() {
        assertEquals(60f, SwipePath.arcLength(line(7)))
    }
}
```

- [ ] **Step 2: Run the tests and watch them fail**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.swipe.*' --rerun-tasks`
Expected: compilation failure — neither class exists.

- [ ] **Step 3: Implement `KeyMap` and `SwipePath`**

`KeyMap` builds a `Map<Char, KeyRect>` from every string each key can produce, taking the first character of each and lower-casing it; later keys do not overwrite an earlier claim on the same character. `resample` walks the polyline accumulating arc length and emits `count` points at equal intervals, interpolating `millis` linearly, and returns an empty list for fewer than two points or zero length.

- [ ] **Step 4: Run the tests and watch them pass**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.swipe.*' --rerun-tasks`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/swipe app/src/test/java/helium314/keyboard/swipe
git commit -m "feat(swipe): map letters to keys and resample a gesture path"
```

---

### Task 2: The word index

**Files:**
- Create: `app/src/main/java/helium314/keyboard/swipe/WordIndex.kt`
- Create: `app/src/main/java/helium314/keyboard/swipe/IndexBuilder.kt`
- Test: `app/src/test/java/helium314/keyboard/swipe/WordIndexTest.kt`
- Test: `app/src/test/java/helium314/keyboard/swipe/IndexBuilderTest.kt`

**Interfaces:**
- Consumes: `KeyMap.covers` (Task 1).
- Produces:
  - `data class IndexedWord(val word: String, val prior: Float)` — `prior` in `0f..1f`
  - `class WordIndex(val words: List<IndexedWord>)` with `fun write(file: File)`, `companion object { fun read(file: File): WordIndex?; val EMPTY: WordIndex }`
  - `object IndexBuilder` with
    `fun fromProbabilities(words: List<Pair<String, Int>>, cap: Int): List<IndexedWord>` — rank-normalises one source's probabilities into priors and keeps the `cap` most probable —
    `fun merge(sources: List<List<IndexedWord>>): WordIndex`, and
    `fun fromDictionaryFile(file: File, locale: Locale, cap: Int): List<IndexedWord>` — walks a `.dict` with `BinaryDictionary.getNextWordProperty`
  - `const val DEFAULT_CAP = 150_000`

- [ ] **Step 1: Write the failing tests**

```kotlin
class WordIndexTest {
    @Test fun anIndexRoundTripsThroughAFile() {
        val index = WordIndex(listOf(IndexedWord("hello", 0.9f), IndexedWord("česky", 0.5f)))
        val file = File.createTempFile("index", ".bin")
        index.write(file)
        assertEquals(index.words, WordIndex.read(file)?.words)
    }

    /** Review Focus: no index yet is a normal state, not an error. */
    @Test fun readingAMissingOrCorruptFileGivesNull() {
        assertNull(WordIndex.read(File("nope.bin")))
        val junk = File.createTempFile("junk", ".bin").apply { writeText("not an index") }
        assertNull(WordIndex.read(junk))
    }

    @Test fun theEmptyIndexHasNoWords() {
        assertTrue(WordIndex.EMPTY.words.isEmpty())
    }
}

class IndexBuilderTest {
    /** Review Focus: the cap is what keeps a million-word dictionary inside the memory budget. */
    @Test fun theCapKeepsTheMostProbableWords() {
        val words = (1..100).map { "w$it" to it }
        val kept = IndexBuilder.fromProbabilities(words, cap = 10)
        assertEquals(10, kept.size)
        assertEquals("w100", kept.first().word)
        assertTrue(kept.none { it.word == "w1" })
    }

    /** Probabilities are normalised within a dictionary, so one language would swamp the other
     *  unless each source is rank-normalised to the same 0..1 scale. */
    @Test fun priorsAreRankNormalisedWithinASource() {
        val kept = IndexBuilder.fromProbabilities(listOf("a" to 10, "b" to 200, "c" to 3), cap = 10)
        assertEquals(1f, kept.first { it.word == "b" }.prior)
        assertTrue(kept.first { it.word == "c" }.prior < kept.first { it.word == "a" }.prior)
        assertTrue(kept.all { it.prior in 0f..1f })
    }

    @Test fun twoSourcesWithDifferentProbabilityScalesStayComparable() {
        val cs = IndexBuilder.fromProbabilities(listOf("ano" to 255, "ne" to 250), cap = 10)
        val en = IndexBuilder.fromProbabilities(listOf("yes" to 12, "no" to 11), cap = 10)
        val merged = IndexBuilder.merge(listOf(cs, en))
        assertEquals(1f, merged.words.first { it.word == "ano" }.prior)
        assertEquals(1f, merged.words.first { it.word == "yes" }.prior)
    }

    @Test fun anEmptySourceGivesNoWords() {
        assertTrue(IndexBuilder.fromProbabilities(emptyList(), cap = 10).isEmpty())
    }
}
```

And, Robolectric, against the dictionary the app already ships:

```kotlin
@RunWith(RobolectricTestRunner::class)
class IndexBuilderDictionaryTest {
    /** The whole point of the design: the vocabulary comes from the dictionaries already there. */
    @Test fun aBundledDictionaryCanBeWalked() {
        val file = copyAssetToTempFile("dicts/main_en-US.dict")
        val words = IndexBuilder.fromDictionaryFile(file, Locale.US, cap = 500)
        assertEquals(500, words.size)
        assertTrue(words.any { it.word == "the" })
        assertTrue(words.all { it.prior in 0f..1f })
    }
}
```

A `copyAssetToTempFile(path)` helper goes in the test: read from `ApplicationProvider`'s assets into a temp file, because `BinaryDictionary` opens a path, not a stream.

- [ ] **Step 2: Run the tests and watch them fail**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.swipe.*' --rerun-tasks`
Expected: compilation failure — `WordIndex` and `IndexBuilder` do not exist.

- [ ] **Step 3: Implement `WordIndex` and `IndexBuilder`**

`fromProbabilities` sorts by probability descending, takes `cap`, and maps each kept word's rank to a prior of `1f - rank / size`. `merge` concatenates and drops duplicate words, keeping the higher prior. `fromDictionaryFile` opens a `BinaryDictionary` over the file and iterates `getNextWordProperty(token)` until the token returns to 0, collecting word and probability, then calls `fromProbabilities`; it runs on a background thread by contract, never the UI thread. `write`/`read` use a `DataOutputStream` with a magic number and a version so a corrupt or stale file reads as null rather than as garbage.

- [ ] **Step 4: Run the tests and watch them pass**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.swipe.*' --rerun-tasks`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/swipe app/src/test/java/helium314/keyboard/swipe
git commit -m "feat(swipe): build a capped word index from the installed dictionaries"
```

---

### Task 3: The scorer

**Files:**
- Create: `app/src/main/java/helium314/keyboard/swipe/SwipeScorer.kt`
- Test: `app/src/test/java/helium314/keyboard/swipe/SwipeScorerTest.kt`

**Interfaces:**
- Consumes: `KeyMap`, `SwipePoint`, `SwipePath.resample` (Task 1); `IndexedWord` (Task 2).
- Produces:
  - `data class ScoreWeights(val location: Float = 1f, val shape: Float = 1f, val prior: Float = 0.3f)`
  - `object SwipeScorer` with
    `fun idealPath(word: String, keyMap: KeyMap, count: Int = SwipePath.SAMPLE_COUNT): List<SwipePoint>?`,
    `fun locationScore(sampled: List<SwipePoint>, ideal: List<SwipePoint>, keyWidth: Float): Float`,
    `fun shapeScore(sampled: List<SwipePoint>, ideal: List<SwipePoint>): Float`, and
    `fun score(sampled: List<SwipePoint>, word: IndexedWord, keyMap: KeyMap, weights: ScoreWeights): Float?`
  - Every score is `0f..1f`, higher is better; `null` means the word cannot be scored on this layout.

- [ ] **Step 1: Write the failing tests**

```kotlin
class SwipeScorerTest {
    // three keys in a row, 10 wide: h at 5, e at 15, y at 25
    private val map = KeyMap(listOf(
        KeyRect(0, 0, 10, 10) to listOf("h"),
        KeyRect(10, 0, 10, 10) to listOf("e"),
        KeyRect(20, 0, 10, 10) to listOf("y"),
    ))
    private val weights = ScoreWeights()

    @Test fun theIdealPathRunsThroughEachLettersKeyCentre() {
        val ideal = SwipeScorer.idealPath("hey", map, count = 3)!!
        assertEquals(listOf(5f, 15f, 25f), ideal.map { it.x })
    }

    @Test fun aWordTheLayoutCannotSpellHasNoIdealPath() {
        assertNull(SwipeScorer.idealPath("žok", map))
    }

    @Test fun theRightWordScoresBetterThanTheWrongOne() {
        val path = SwipePath.resample(listOf(SwipePoint(5f, 5f, 0), SwipePoint(25f, 5f, 100)), 32)
        val hey = SwipeScorer.score(path, IndexedWord("hey", 0.5f), map, weights)!!
        val he = SwipeScorer.score(path, IndexedWord("he", 0.5f), map, weights)!!
        assertTrue(hey > he, "expected hey ($hey) to beat he ($he)")
    }

    /** The shape channel is why a big sloppy swipe and a small tidy one of the same word agree. */
    @Test fun theShapeScoreIgnoresTranslationAndScale() {
        val small = SwipePath.resample(listOf(SwipePoint(0f, 0f, 0), SwipePoint(10f, 10f, 10)), 16)
        val big = SwipePath.resample(listOf(SwipePoint(100f, 100f, 0), SwipePoint(300f, 300f, 10)), 16)
        assertEquals(SwipeScorer.shapeScore(small, small), SwipeScorer.shapeScore(small, big), 0.01f)
    }

    @Test fun theLocationScoreFallsAsThePathMissesTheKeys() {
        val ideal = SwipeScorer.idealPath("hey", map, count = 16)!!
        val near = SwipePath.resample(listOf(SwipePoint(5f, 6f, 0), SwipePoint(25f, 6f, 10)), 16)
        val far = SwipePath.resample(listOf(SwipePoint(5f, 90f, 0), SwipePoint(25f, 90f, 10)), 16)
        assertTrue(SwipeScorer.locationScore(near, ideal, 10f) > SwipeScorer.locationScore(far, ideal, 10f))
    }

    @Test fun thePriorBreaksATieBetweenTwoEquallyShapedWords() {
        val path = SwipePath.resample(listOf(SwipePoint(5f, 5f, 0), SwipePoint(15f, 5f, 10)), 16)
        val common = SwipeScorer.score(path, IndexedWord("he", 1f), map, weights)!!
        val rare = SwipeScorer.score(path, IndexedWord("he", 0f), map, weights)!!
        assertTrue(common > rare)
    }

    /** Review Focus: a tap has no shape. */
    @Test fun anEmptyPathCannotBeScored() {
        assertNull(SwipeScorer.score(emptyList(), IndexedWord("hey", 0.5f), map, weights))
    }
}
```

- [ ] **Step 2: Run the tests and watch them fail**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.swipe.*' --rerun-tasks`
Expected: compilation failure — `SwipeScorer` does not exist.

- [ ] **Step 3: Implement `SwipeScorer`**

`idealPath` maps each letter to its key centre and resamples that polyline to `count` points, returning null if any letter is off the layout. `locationScore` is the mean point-to-point distance between the two equal-length sequences, divided by `keyWidth` and mapped into `0..1` by a falling function. `shapeScore` translates each path to its centroid and scales it to unit size before the same comparison, which is what makes it invariant. `score` resamples nothing itself — the caller passes an already-sampled path — and combines the three channels by the weights.

- [ ] **Step 4: Run the tests and watch them pass**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.swipe.*' --rerun-tasks`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/swipe app/src/test/java/helium314/keyboard/swipe
git commit -m "feat(swipe): score a gesture against a word on location, shape and prior"
```

---

### Task 4: Pruning and the decoder

**Files:**
- Create: `app/src/main/java/helium314/keyboard/swipe/SwipeDecoder.kt`
- Test: `app/src/test/java/helium314/keyboard/swipe/SwipeDecoderTest.kt`

**Interfaces:**
- Consumes: everything from Tasks 1–3.
- Produces:
  - `data class SwipeCandidate(val word: String, val score: Float)`
  - `class SwipeDecoder(private val index: WordIndex, private val weights: ScoreWeights = ScoreWeights())` with `fun decode(points: List<SwipePoint>, keyMap: KeyMap, max: Int = 3): List<SwipeCandidate>`
  - `const val FIRST_LAST_KEY_RADIUS = 1.5f` — in key widths — and `const val LENGTH_SLACK = 2`

- [ ] **Step 1: Write the failing tests**

```kotlin
class SwipeDecoderTest {
    private val map = qwertzRow()  // h, e, y, o, l in a row; built in the test
    private val index = WordIndex(listOf(
        IndexedWord("hey", 0.8f), IndexedWord("hello", 0.9f),
        IndexedWord("he", 0.7f), IndexedWord("yell", 0.4f),
    ))

    @Test fun aPathThroughAWordsKeysDecodesToThatWord() {
        val path = pathThrough("hey")
        assertEquals("hey", SwipeDecoder(index).decode(path, map).first().word)
    }

    @Test fun decodeReturnsAtMostMaxCandidatesInDescendingScore() {
        val out = SwipeDecoder(index).decode(pathThrough("hey"), map, max = 3)
        assertTrue(out.size <= 3)
        assertEquals(out.sortedByDescending { it.score }, out)
    }

    /** Pruning is what buys the 50 ms: a word starting nowhere near the path's start is not
     *  scored at all. */
    @Test fun aWordWhoseFirstKeyIsFarFromTheStartIsPruned() {
        assertTrue(SwipeDecoder(index).decode(pathThrough("hey"), map).none { it.word == "yell" })
    }

    @Test fun aWordFarTooLongForThePathIsPruned() {
        assertTrue(SwipeDecoder(index).decode(pathThrough("he"), map).none { it.word == "hello" })
    }

    /** Review Focus: a tap is not a gesture, and must not crash or guess. */
    @Test fun aTapDecodesToNothing() {
        assertTrue(SwipeDecoder(index).decode(listOf(SwipePoint(5f, 5f, 0)), map).isEmpty())
    }

    /** Review Focus: no index yet — the caller falls back, so this must be empty and quiet. */
    @Test fun anEmptyIndexDecodesToNothing() {
        assertTrue(SwipeDecoder(WordIndex.EMPTY).decode(pathThrough("hey"), map).isEmpty())
    }

    @Test fun aWordTheLayoutCannotSpellIsNeverACandidate() {
        val cyrillic = WordIndex(listOf(IndexedWord("жена", 0.9f)))
        assertTrue(SwipeDecoder(cyrillic).decode(pathThrough("hey"), map).isEmpty())
    }
}
```

The test builds its own `qwertzRow()` key map and a `pathThrough(word)` helper that walks the word's key centres and resamples — the same shape a real gesture has, without a device.

- [ ] **Step 2: Run the tests and watch them fail**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.swipe.*' --rerun-tasks`
Expected: compilation failure — `SwipeDecoder` does not exist.

- [ ] **Step 3: Implement `SwipeDecoder`**

`decode` resamples the path to `SwipePath.SAMPLE_COUNT` and returns empty for a path that resamples to nothing. It then prunes the index: a word survives only if its first letter's key centre is within `FIRST_LAST_KEY_RADIUS` key widths of the path's first point, its last letter's within the same of the last point, and its length is plausible for the path's arc length in key widths give or take `LENGTH_SLACK`. Survivors are scored with `SwipeScorer.score` and the top `max` returned.

- [ ] **Step 4: Run the tests and watch them pass**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.swipe.*' --rerun-tasks`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/swipe app/src/test/java/helium314/keyboard/swipe
git commit -m "feat(swipe): prune and rank candidates for a gesture"
```

---

### Task 5: The offline harness

**Files:**
- Create: `app/src/test/java/helium314/keyboard/swipe/harness/RecordedGesture.kt`
- Create: `app/src/test/java/helium314/keyboard/swipe/harness/SwipeHarness.kt`
- Test: `app/src/test/java/helium314/keyboard/swipe/harness/SwipeHarnessTest.kt`
- Create: `app/src/test/resources/swipe/fixture.json`

**Interfaces:**
- Consumes: `SwipeDecoder`, `KeyMap`, `SwipePoint`, `WordIndex`.
- Produces:
  - `@Serializable data class RecordedGesture(val targetWord: String?, val gesture: List<RecordedPoint>, val keyboardInfo: RecordedKeyboard, val activeMode: Boolean)` with `RecordedPoint(id, x, y, millis)`, `RecordedKeyboard(width, height, keys)` and `RecordedKey(left, width, top, height, value, alts)` — **our own mirrors of the recorded JSON, deliberately not the upstream classes**
  - `fun RecordedGesture.keyMap(): KeyMap` and `fun RecordedGesture.points(): List<SwipePoint>`
  - `data class HarnessReport(val samples: Int, val top1: Float, val top3: Float, val medianMillis: Long, val indexWords: Int)`
  - `object SwipeHarness` with `fun run(records: List<RecordedGesture>, decoder: SwipeDecoder, index: WordIndex): HarnessReport` and `fun parse(json: String): List<RecordedGesture>`

- [ ] **Step 1: Write the failing tests**

`fixture.json` holds two hand-written records in the recorded format — one whose path traces `hey` with `targetWord` `hey`, one with `targetWord` null — over a three-key keyboard.

```kotlin
class SwipeHarnessTest {
    private val records = SwipeHarness.parse(readResource("swipe/fixture.json"))

    @Test fun theRecordedFormatParses() {
        assertEquals(2, records.size)
        assertEquals("hey", records.first().targetWord)
        assertEquals(3, records.first().keyboardInfo.keys.size)
    }

    @Test fun aRecordsKeyboardBecomesAKeyMap() {
        assertNotNull(records.first().keyMap().centreOf('h'))
    }

    @Test fun aRecordWithNoTargetWordIsNotScored() {
        val report = SwipeHarness.run(records, SwipeDecoder(indexOf("hey")), indexOf("hey"))
        assertEquals(1, report.samples)
    }

    @Test fun theReportCountsTopOneAndTopThree() {
        val report = SwipeHarness.run(records, SwipeDecoder(indexOf("hey")), indexOf("hey"))
        assertEquals(1f, report.top1)
        assertEquals(1f, report.top3)
    }

    @Test fun aWrongDecodeCountsAgainstTopOne() {
        val report = SwipeHarness.run(records, SwipeDecoder(indexOf("zzz")), indexOf("zzz"))
        assertEquals(0f, report.top1)
    }
}
```

- [ ] **Step 2: Run the tests and watch them fail**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.swipe.harness.*' --rerun-tasks`
Expected: compilation failure — the harness does not exist.

- [ ] **Step 3: Implement the harness**

`parse` is `Json { ignoreUnknownKeys = true }.decodeFromString`, so the upstream record gaining fields does not break it. `run` skips records with a null `targetWord`, decodes each with its own recorded keyboard, counts how often the target is first and in the top three, and takes the median decode time.

- [ ] **Step 4: Run the tests and watch them pass**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.swipe.*' --rerun-tasks`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Commit**

```bash
git add app/src/test
git commit -m "test(swipe): replay recorded gestures and report the spec's numbers"
```

---

### Task 6: The baseline — blocked on recorded data

**This task cannot start until Olda has sideloaded the gesture library and recorded a set.** It is in the plan so the number is produced deliberately rather than assumed.

**Files:**
- Create: `docs/superpowers/notes/2026-MM-DD-swipe-baseline.md`
- Create: `app/src/test/resources/swipe/recorded/` — the frozen export

- [ ] **Step 1: Take the export off the phone and freeze it**

The recorded set is exported from Settings and copied into `app/src/test/resources/swipe/recorded/`. It is the system of record from then on; the harness never reads the live database.

- [ ] **Step 2: Build the index from the dictionaries that recorded the set**

Each record names its dictionaries. Build the index from the same `.dict` files with `DEFAULT_CAP`, and report the word count and the serialised size.

- [ ] **Step 3: Run the harness and write the report down**

Record top-1, top-3, median decode time and index size against the spec's targets — **≥ 90 %, ≥ 97 %, < 50 ms, < 30 MB** — with the sample count and the Czech/English split, in the notes file. This is the baseline every later tuning change is judged against.

- [ ] **Step 4: Commit**

```bash
git add app/src/test/resources/swipe docs/superpowers/notes
git commit -m "test(swipe): freeze the recorded set and the baseline measurement"
```

---

## Self-review notes

- **Spec coverage:** the key map covers diacritics-from-base-key (goal 2); the index covers the vocabulary-from-installed-dictionaries decision and the cap; the scorer and decoder cover the pipeline; the harness covers goal 5 and the four targets. Goals 1, 3 and 4 — the trail, three candidates in the strip, gesture typing available without the blob — are **integration**, and belong to the second plan.
- **Deliberately not here:** `SwipeEngine`, the `Suggest` routing, the `gestureAvailable` predicate, settings, engine selection, the fallback to approach B, and the `sourceDict`/score-scale requirements for candidates reaching the strip. Those are the second plan, and this one is useless to a user without it — which is the point: it tells us whether the decoder is worth integrating before any upstream file is touched.
- **Interfaces:** `SwipePoint` and `KeyMap` from Task 1 are used by 3, 4 and 5; `IndexedWord`/`WordIndex` from Task 2 by 3, 4 and 5; `SwipeDecoder` from Task 4 by 5. Names checked across tasks.
- **Proportion:** five buildable tasks, each a layer with its own tests, plus one gated on data. The code blocks are tests and signatures; no function body is specified that its signature and tests already determine.
- **The weakest point:** `FIRST_LAST_KEY_RADIUS`, `LENGTH_SLACK`, `SAMPLE_COUNT`, `DEFAULT_CAP` and the three weights are starting values, not answers. Task 6's baseline is what makes them answerable, and nothing before Task 6 should be read as a quality claim.
