# Czech Next-Word Dictionary Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give Czech next-word predictions real data, by building a bigram dictionary from a corpus and installing it beside the existing Czech dictionary.

**Architecture:** A Kotlin pipeline under `app/src/test/java/helium314/keyboard/tools/dict/` counts unigrams and adjacent pairs from a corpus, prunes them per first word, and emits the keyboard's own "combined" text format; the repo's `DictIO.writeBinaryDictionary` turns that into a v2 `.dict` whose header type is `ngram`, which loads *alongside* the existing `main` dictionary and is queried for predictions. Nothing in the keyboard's own source changes; the only app-side additions are instrumented tests.

**Tech Stack:** Kotlin, JUnit 4, Robolectric (needed wherever `Ver2DictEncoder` logs), Java 21 toolchain, existing `makedict` classes (`CombinedInputOutput`, `DictIO`, `Ver2DictEncoder`), `tools/run-device-tests.sh`.

**Spec:** `docs/superpowers/specs/2026-12-21-czech-next-word-dictionary-design.md`

## Global Constraints

- **No changes to any file that exists upstream at `10638635`.** Every file in this plan is new.
- **No `INTERNET` permission.** Corpora are fetched on the development machine only.
- Dictionary format **v2** (`FormatSpec.VERSION202`), single file. Bigram probability is 4 bits, `MAX_BIGRAM_FREQUENCY = 15`, discretized against the unigram's own frequency.
- Header type is **`ngram`**, never `main`: `dictionary=ngram:cs,locale=cs,...`. A `main` type would delete the extracted internal dictionary and replace Olda's.
- **Accented forms only.** No accent-folded keys or words, ever: a folded word stops being corrected.
- Maximum word length **48** code points (`MAX_WORD_LENGTH`, `DICTIONARY_MAX_WORD_LENGTH`).
- Corpora, the history export and built dictionaries live **outside the repo** and are never committed.
- Attribution (`opensubtitles.org` link, Czech Wikipedia CC BY-SA) goes in the dictionary's header attribute map and in the pipeline README.
- Unit tests run with `./gradlew :app:testInstrumentedUnitTest` (local `testBuildType` is `instrumented`). On-device tests run **only** through `tools/run-device-tests.sh`.

## Review Focus

Input classes the spec implies but which no task's main deliverable exercises. Each has its test assigned to the task that owns the code.

1. **A bigram pointing at a pruned word.** Emitting a `bigram=` whose target is not in the wordlist produces a dangling reference; `Ver2DictEncoder.writeBigrams` dereferences `findWordInTree(...).mCachedAddressAfterUpdate` and would throw on null. → Task 4.
2. **Our header not recognised as combined.** `CombinedInputOutput.isCombinedDictionary` matches a regex against the first line; a miss sends the file down the XML path and the import fails with a generic error. → Task 4.
3. **Tokens over 48 code points, and non-Czech tokens.** Subtitles carry URLs, timecodes, emoji and run-together text. They must be dropped, not truncated, or they become words the keyboard believes in. → Task 3.
4. **A sentence-initial-only word colliding with a proper noun.** Case folding must not turn `Praha` into `praha` nor `Dobře` into two entries. → Task 3.
5. **An empty prediction result is still a valid result.** The evaluation must count a word with no successors as a miss, not skip it, or the headline non-empty rate measures only the words that worked. → Task 6.

---

### Task 1: A non-`main` dictionary loads and is asked for predictions

The premise the whole design rests on, currently only a code reading. Everything else waits on this.

**Files:**
- Test: `app/src/androidTest/java/helium314/keyboard/dict/NgramDictOnDeviceTest.kt`

**Interfaces:**
- Consumes: `DictIO.writeBinaryDictionary`, `DictIO.readCombinedDictionary`, `DictionaryInfoUtils.getCacheDirectoryForLocale`, `DictionaryFacilitatorProvider`, `Settings.init` + `loadSettings` (without it no main dictionary loads at all -- see `SwipeContextLookupOnDeviceTest`'s KDoc).
- Produces: `installNgramDict(context, locale, combinedText): File` and `predictionsAfter(facilitator, word): List<String>`, reused by Task 2 and Task 7.

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun aNonMainDictionaryLoadsBesideTheMainOneAndPredicts() {
    // combined text: "ahoj" with bigrams "jak" and "co"; "jak" and "co" as words too
    installNgramDict(context, czech, TOY_COMBINED)
    val facilitator = resetCzechDictionaries()   // useContactsDict=false, usePersonalizedDicts=false
    assertTrue(File(cacheDir, "main_user.dict").exists(), "the existing Czech dictionary is still there")
    val predictions = predictionsAfter(facilitator, "ahoj")
    assertTrue("jak" in predictions && "co" in predictions, "got $predictions")
}
```

- [ ] **Step 2: Run it and watch it fail**

Run: `tools/run-device-tests.sh --keep --tests helium314.keyboard.dict.NgramDictOnDeviceTest`
Expected: FAIL -- either the helpers do not exist yet, or the predictions come back empty.

- [ ] **Step 3: Implement the helpers in the test file**

`installNgramDict` writes `combinedText` to a temp file, calls `DictIO.readCombinedDictionary` then `DictIO.writeBinaryDictionary` (default `VERSION202`), and moves the result to `<cacheDirForLocale>/ngram_user.dict`. `predictionsAfter` builds a `NgramContext(WordInfo(word))` and calls `getSuggestionResults` with empty `ComposedData(InputPointers(1), false, "")` -- the same call `Suggest.getNextWordSuggestions` makes -- then maps to `word`.

- [ ] **Step 4: Run it and watch it pass**

Run: as Step 2. Expected: PASS.
**If it fails with the toy dictionary present and well-formed, stop and report.** The design's fallback is revision 1's replacement approach, which is a different plan.

- [ ] **Step 5: Commit**

```bash
git add -- app/src/androidTest/java/helium314/keyboard/dict/NgramDictOnDeviceTest.kt
git commit -m "test: a non-main dictionary loads beside the main one and predicts" -- app/src/androidTest/java/helium314/keyboard/dict/NgramDictOnDeviceTest.kt
```

---

### Task 2: What `f=` means for a bigram

Pins the count-to-`f` mapping and the unigram floor before any large build. Cannot be a unit test: reading probabilities back needs the native library, which is why `DictionaryTest.readAndWrite` stops at "can't read it without lib".

**Files:**
- Modify: `app/src/androidTest/java/helium314/keyboard/dict/NgramDictOnDeviceTest.kt`

**Interfaces:**
- Consumes: Task 1's `installNgramDict`, `predictionsAfter`.
- Produces: the documented mapping, recorded as a comment in the test and in the pipeline README; Task 4 encodes it.

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun bigramOrderFollowsTheFValue() {
    // one first word, three successors with f=1, f=8, f=15, all with the same unigram f
    installNgramDict(context, czech, RANKING_COMBINED)
    val ordered = predictionsAfter(resetCzechDictionaries(), "ahoj")
    assertEquals(listOf("tri", "dva", "jedna"), ordered)  // f=15, f=8, f=1
}

@Test fun aLowUnigramProbabilityStillCarriesItsBigrams() {
    // the conservative-wordlist case: unigram f=1, bigram f=15
    installNgramDict(context, czech, LOW_UNIGRAM_COMBINED)
    assertTrue("tri" in predictionsAfter(resetCzechDictionaries(), "ahoj"))
}
```

- [ ] **Step 2: Run both and watch them fail or reveal the real ordering**

Run: `tools/run-device-tests.sh --keep --tests helium314.keyboard.dict.NgramDictOnDeviceTest`
Expected: at least one fails. The failure message is the finding: it shows what the encoder's discretization actually did.

- [ ] **Step 3: Record the mapping**

Adjust the fixtures and the expected order until both pass, then write the mapping down as a comment above them: what range of `f` separates into distinct ranks, and the lowest unigram `f` that still carries bigrams. If `f` turns out to be a rank rather than a frequency, say so there -- Task 4 reads this comment.

- [ ] **Step 4: Run to verify both pass**

Run: as Step 2. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add -- app/src/androidTest/java/helium314/keyboard/dict/NgramDictOnDeviceTest.kt
git commit -m "test: pin what f= means for a bigram and how low a unigram may go" -- app/src/androidTest/java/helium314/keyboard/dict/NgramDictOnDeviceTest.kt
```

---

### Task 3: Corpus counting

**Files:**
- Create: `app/src/test/java/helium314/keyboard/tools/dict/Counting.kt`
- Test: `app/src/test/java/helium314/keyboard/tools/dict/CountingTest.kt`

**Interfaces:**
- Produces:
  - `fun tokenize(line: String): List<String>` -- sentence-final punctuation becomes the token `"."`, which callers treat as a boundary.
  - `class Counts { val unigrams: Map<String, Long>; val bigrams: Map<String, Map<String, Long>> }`
  - `fun count(lines: Sequence<String>, minCount: Long): Counts` -- streams, and drops entries below `minCount` as it goes rather than holding every pair.
  - `fun dropAccentStrippedVariants(counts: Counts): Counts`
  - `fun foldSentenceInitialCase(counts: Counts, properNounRatio: Double): Counts`

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun sentenceBoundariesEndABigram()            // "Ahoj. Jak se mas" -> no ahoj->jak
@Test fun tokensLongerThan48CodePointsAreDropped()   // Review Focus 3
@Test fun tokensWithNonCzechCharactersAreDropped()   // URLs, digits, emoji; Review Focus 3
@Test fun aSentenceInitialCapitalFoldsToLowerCase()  // "Dobre rano" -> dobre
@Test fun aProperNounKeepsItsCapital()               // Praha frequent mid-sentence; Review Focus 4
@Test fun anAccentStrippedVariantOfACommonWordIsDropped()  // zitra dropped, zitra-with-accents kept
```

- [ ] **Step 2: Run them to verify they fail**

Run: `./gradlew :app:testInstrumentedUnitTest --tests '*CountingTest*'`
Expected: FAIL, unresolved reference `tokenize`.

- [ ] **Step 3: Implement `Counting.kt`**

Pure Kotlin, no Android imports, so no Robolectric. Accent stripping for the comparison in `dropAccentStrippedVariants` uses `java.text.Normalizer` NFD with combining marks removed -- it is only ever used to *find* variants, never to emit a key.

- [ ] **Step 4: Run to verify they pass**

Run: as Step 2. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add -- app/src/test/java/helium314/keyboard/tools/dict/
git commit -m "add corpus counting for the Czech bigram dictionary" -- app/src/test/java/helium314/keyboard/tools/dict/
```

---

### Task 4: Pruning and the combined file

**Files:**
- Create: `app/src/test/java/helium314/keyboard/tools/dict/CombinedEmitter.kt`
- Test: `app/src/test/java/helium314/keyboard/tools/dict/CombinedEmitterTest.kt`

**Interfaces:**
- Consumes: Task 3's `Counts`; Task 2's recorded `f=` mapping.
- Produces: `fun emit(counts: Counts, topK: Int, minUnigramCount: Long, unigramF: Int, out: Writer)`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun keepsTopKSuccessorsPerFirstWord()
@Test fun everyBigramTargetIsAlsoAWord()             // Review Focus 1
@Test fun unigramsGetTheConservativeProbability()     // unigramF, from Task 2
@Test fun theHeaderIsRecognisedAsCombined() {          // Review Focus 2
    val f = File(tmp, "cs.combined"); f.writeText(emitted)
    assertTrue(CombinedInputOutput.isCombinedDictionary(f.absolutePath))
}
@Test fun theHeaderCarriesTheAttribution()            // opensubtitles.org and CC BY-SA
@Test fun roundTripsThroughReadCombinedDictionary()   // DictIO.readCombinedDictionary finds the bigrams
```

- [ ] **Step 2: Run them to verify they fail**

Run: `./gradlew :app:testInstrumentedUnitTest --tests '*CombinedEmitterTest*'`
Expected: FAIL.

- [ ] **Step 3: Implement `CombinedEmitter.kt`**

Format exactly as `app/src/test/resources/somelist.combined`: header line, then one leading space for `word=`, two for `bigram=`. Header type `ngram`, locale `cs`. Prune bigrams whose target survives no unigram threshold **before** writing, not after.

- [ ] **Step 4: Run to verify they pass**

Run: as Step 2. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add -- app/src/test/java/helium314/keyboard/tools/dict/
git commit -m "emit the combined dictionary file, pruned per first word" -- app/src/test/java/helium314/keyboard/tools/dict/
```

---

### Task 5: The build entry point

**Files:**
- Create: `app/src/test/java/helium314/keyboard/tools/dict/BuildCzechDict.kt`
- Create: `tools/dict/README.md`

**Interfaces:**
- Consumes: Tasks 3 and 4; `DictIO.writeBinaryDictionary`.
- Produces: a `@Test`-annotated entry point driven by system properties `-Dcorpus.dir=`, `-Dout.dir=`, `-Dmix=3:1`, `-Dtop.k=`, skipped via `Assume.assumeNotNull` when they are absent so the ordinary suite stays green.

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun buildsADictFromATinyCorpusFixture() {
    // two-line fixture corpus in src/test/resources, out.dir a temp folder
    buildCzechDict(corpusDir, outDir, mix = "3:1", topK = 4)
    val dict = File(outDir, "ngram_cs.dict")
    assertTrue(dict.length() > 0)
    assertEquals("ngram", DictionaryInfoUtils.getDictionaryFileHeaderOrNull(dict)!!.mIdString.substringBefore(":"))
}
```

- [ ] **Step 2: Run it to verify it fails**

Run: `./gradlew :app:testInstrumentedUnitTest --tests '*BuildCzechDict*'`
Expected: FAIL.

- [ ] **Step 3: Implement `BuildCzechDict.kt`**

`@RunWith(RobolectricTestRunner::class)` -- `writeBinaryDictionary` logs. Reads the corpus by streaming, applies the mix by sampling lines in proportion, and writes both the `.combined` and the `.dict` into `out.dir`. The README records the corpora, their versions, the attribution text and the exact gradle command.

- [ ] **Step 3b: Add `tools/dict/fetch.sh`**

Downloads the Czech OpenSubtitles monolingual archive and a Czech Wikipedia dump into a directory given as its argument, outside the repo, and writes a `SOURCES.txt` next to them recording each URL, its date and the dump version. No corpus file is ever written inside the working tree.

- [ ] **Step 4: Run to verify it passes**

Run: as Step 2. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add -- app/src/test/java/helium314/keyboard/tools/dict/ tools/dict/README.md app/src/test/resources/
git commit -m "add the Czech dictionary build entry point" -- app/src/test/java/helium314/keyboard/tools/dict/ tools/dict/README.md app/src/test/resources/
```

---

### Task 6: Evaluation against the history export

**Files:**
- Create: `app/src/test/java/helium314/keyboard/tools/dict/Evaluate.kt`
- Test: `app/src/test/java/helium314/keyboard/tools/dict/EvaluateTest.kt`

**Interfaces:**
- Consumes: Task 4's emitted table; the exported Czech user history, read with `DictIO.readCombinedDictionary`.
- Produces: `data class Score(val nonEmptyRate: Double, val top1: Double, val top3: Double)` and `fun evaluate(table: Counts, heldOut: FusionDictionary): Score`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun aFirstWordWithNoSuccessorsCountsAsAMiss()   // Review Focus 5
@Test fun top3CountsAHitAnywhereInTheFirstThree()
@Test fun nonEmptyRateIgnoresWhetherThePredictionWasRight()
```

- [ ] **Step 2: Run them to verify they fail**

Run: `./gradlew :app:testInstrumentedUnitTest --tests '*EvaluateTest*'`
Expected: FAIL.

- [ ] **Step 3: Implement `Evaluate.kt`**

The held-out set is the history dictionary's own `(word, bigram)` pairs, **not** running text: for each pair, ask the table for that word's successors. Record in the README that the export is biased toward what Olda typed more than once and recently.

- [ ] **Step 4: Run to verify they pass, then score the mixes**

Run: as Step 2. Expected: PASS.
Then run `BuildCzechDict` with `-Dmix=` at 3:1, 1:1 and 1:0 against the real corpus and the real export, and write the three `Score`s into `docs/superpowers/notes/2026-12-21-czech-bigram-mix.md`. Pick the best top-3 and say so there.

- [ ] **Step 5: Commit**

```bash
git add -- app/src/test/java/helium314/keyboard/tools/dict/ docs/superpowers/notes/2026-12-21-czech-bigram-mix.md
git commit -m "score the corpus mixes against the history export" -- app/src/test/java/helium314/keyboard/tools/dict/ docs/superpowers/notes/2026-12-21-czech-bigram-mix.md
```

---

### Task 7: The real dictionary on the phone

**Files:**
- Modify: `app/src/androidTest/java/helium314/keyboard/dict/NgramDictOnDeviceTest.kt`

**Interfaces:**
- Consumes: Task 1's helpers, Task 5's built `.dict`, Task 6's chosen mix.

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun theRealDictionaryPredictsAfterCommonCzechWords() {
    // pushed to the device by the script, not built here
    val words = listOf("ahoj", "jak", "kdy", "uz", "dobre")   // accented forms in the real fixture
    val facilitator = resetCzechDictionaries()
    val withPredictions = words.count { predictionsAfter(facilitator, it).isNotEmpty() }
    assertTrue(withPredictions >= 4, "only $withPredictions of ${words.size}")
    // and the diacritic-less counterpart, so the size of that gap is known rather than assumed
    report("unaccented hit rate", words.count { predictionsAfter(facilitator, strip(it)).isNotEmpty() })
}
```

- [ ] **Step 2: Build and install**

Build the dictionary with the chosen mix (Task 5), push it to the device's external files dir, and have the test copy it into the Czech cache directory. Then: `tools/run-device-tests.sh --tests helium314.keyboard.dict.NgramDictOnDeviceTest`
Expected: FAIL until the real dictionary is present.

- [ ] **Step 3: Run with the dictionary in place**

Expected: PASS, and the report file carries the unaccented hit rate and the timing.

- [ ] **Step 4: Install it for real and look at the strip**

Olda adds the `.dict` through the keyboard's add-dictionary dialog and types Czech. Check: suggestions appear after a word; the existing Czech dictionary still corrects as before; English does not crowd the strip in the bilingual layout. If it does, that is the locale-weighting finding the spec anticipates -- record it, do not fix it here.

- [ ] **Step 5: Commit and write the note**

```bash
git add -- app/src/androidTest/java/helium314/keyboard/dict/NgramDictOnDeviceTest.kt docs/superpowers/notes/2026-12-21-czech-bigram-device-walk.md
git commit -m "verify the Czech bigram dictionary on the phone" -- app/src/androidTest/java/helium314/keyboard/dict/NgramDictOnDeviceTest.kt docs/superpowers/notes/2026-12-21-czech-bigram-device-walk.md
```

---

## After the plan

The spec's bar for "typing did not get worse" is **a week of ordinary use**, not a harness. The plan
ends before that. Reverting is `adb`-free and one step: delete `ngram_user.dict` through the
keyboard's dictionary settings. If typing does degrade, the knobs are `minUnigramCount` and
`unigramF` from Task 4 -- a smaller, quieter wordlist -- not a change to the keyboard.
