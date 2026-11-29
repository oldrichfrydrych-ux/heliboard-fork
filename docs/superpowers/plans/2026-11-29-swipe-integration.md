# Swipe integration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the swipe decoder reachable from the keyboard — a gesture inserts a word, three candidates reach the strip, and gesture typing is available with no proprietary library.

**Architecture:** A `SwipeEngine` interface with two implementations: the native library (engine 1, unchanged, keeps priority) and the decoder built in `helium314.keyboard.swipe` (engine 2). An index service builds the vocabulary from the installed dictionaries on a background thread and persists it. `Suggest.getSuggestedWordsForBatchInput` makes exactly one call to produce gesture results; engine 2 substitutes for that call and everything downstream — capitalisation, dedup, the suppression threshold, the strip — stays untouched. A new "gesture decoding is available" predicate replaces `JniUtils.sHaveGestureLib` at the sites that gate user-facing availability, and only those.

**Tech Stack:** Kotlin, minSdk 21, no new dependencies. Decoder and index already exist and are tested.

**Spec:** [docs/superpowers/specs/2026-11-29-swipe-decoder-design.md](../specs/2026-11-29-swipe-decoder-design.md)

**Measurements this plan builds on:** [docs/superpowers/notes/2026-11-29-swipe-replay-signal.md](../notes/2026-11-29-swipe-replay-signal.md)

## Read this before Task 1

**The spec's accuracy gate is not met, and this plan does not close it.** Measured on 11 872
third-party recorded gestures: top-1 44 %, top-3 80 % for Czech on shape and location alone,
against the spec's ≥ 90 % / ≥ 97 %. Olda's own recorded set — the spec's actual gate, and Task 6 of
the decoder plan — has not been recorded.

Integration is still the right next step, for two reasons that are not "it is the next thing on the
list":

- **The replay had to fake the language prior.** A `.dict` cannot be opened on the JVM, so every
  recall figure so far used either a uniform prior or the recording's own word frequencies. The real
  prior is one of three weighted scoring channels and it only exists on a device. The recall numbers
  cannot improve on paper.
- **The cap is still unsettled.** The p95 projects to fitting the 50 ms budget at roughly 125 000
  words, from a measurement at 21 034. Only a real index on the phone settles it, and building one
  needs the engine wired up.

Engine 1 keeps priority throughout, so a user with the native library loses nothing. Nothing is
learned into any dictionary.

## Global Constraints

- **No `INTERNET` permission, ever** (`CLAUDE.md`). Vocabulary stays on the device.
- **New code in `helium314/keyboard/swipe/`**; edits to shared upstream files are registration and
  gating only, one line each wherever possible.
- minSdk 21, Kotlin, **no new dependencies**.
- **One `KeyMap` per layout, reused across gestures.** Measured: building one per decode turns the
  ideal-length cache from a 1.5× speed-up into a 20 % regression. Key the cache on the `Keyboard`
  instance, which upstream reuses for the life of a layout.
- The decoder runs on a background thread; the gesture UI never waits on it except at finger lift.
- Candidates reaching the strip carry a **non-null `sourceDict`** and scores above
  `Suggest.SUPPRESS_SUGGEST_THRESHOLD` (`-2000000000`), or they are silently dropped.
- Every entry point is wrapped so an odd gesture cannot crash the keyboard — the placeholder-regex
  lesson: `catch (Throwable)`, because class-init and `OutOfMemoryError` are not `Exception`s.
- Nothing is written to any dictionary.

## Review Focus

The input classes the spec implies that no task's tests exercise, most likely to bite first:

1. **A gesture spanning a layout switch** — the `Keyboard` instance changes mid-gesture, so the
   cached `KeyMap` and the points come from different geometries. Expected: the gesture is abandoned,
   not decoded against the wrong layout.
2. **First run, index not built yet** — the build walks every dictionary and takes seconds.
   Expected: gestures silently produce nothing, no hang and no wait on the UI thread.
3. **A dictionary added, removed or replaced while an index is loaded** — expected: the fingerprint
   rejects the stale index and a rebuild starts; stale words are never offered.
4. **A gesture in a password or no-suggestions field** — expected: no decode at all, nothing
   offered, nothing recorded.
5. **A locale with no indexable words** (an emoji-only dictionary, or a dictionary whose every word
   fails the index filter) — expected: an empty index decodes to nothing without dividing by zero.

Each has its test added to the task that owns the code, below.

---

### Task 1: The engine interface and the decoder behind it

**Files:**
- Create: `app/src/main/java/helium314/keyboard/swipe/SwipeEngine.kt`
- Create: `app/src/main/java/helium314/keyboard/swipe/BuiltInSwipeEngine.kt`
- Create: `app/src/main/java/helium314/keyboard/swipe/KeyboardKeyMap.kt`
- Test: `app/src/test/java/helium314/keyboard/swipe/BuiltInSwipeEngineTest.kt`
- Test: `app/src/test/java/helium314/keyboard/swipe/KeyboardKeyMapTest.kt`

**Interfaces:**
- Consumes: `SwipeDecoder`, `WordIndex`, `KeyMap`, `SwipePoint` (all existing).
- Produces: `interface SwipeEngine { fun decode(points: List<SwipePoint>, keyboard: Keyboard, max: Int): List<SwipeCandidate> }`;
  `class BuiltInSwipeEngine(indexSource: () -> WordIndex?) : SwipeEngine`;
  `object KeyboardKeyMap { fun of(keyboard: Keyboard): KeyMap }` — memoised on the `Keyboard`
  instance, holding one entry.

- [ ] **Step 1: Write the failing test for the key map adapter**

```kotlin
@Test fun aKeyboardsKeysBecomeAKeyMapWithTheirPopups()
@Test fun theSameKeyboardInstanceGivesTheSameKeyMap()   // assertSame
@Test fun aDifferentKeyboardInstanceGivesANewOne()
```

Build the `Keyboard` with Robolectric as `KeyboardLayoutSetTest` does, or a minimal fake if that
proves heavier than the adapter. A key's popups come from its `popupKeys`; take each label's first
character, the key's own label first, so accents resolve to their base key exactly as the recorded
adapter does.

- [ ] **Step 2: Run it, watch it fail, implement `KeyboardKeyMap.of`**

Expected before: unresolved reference. After: PASS.

- [ ] **Step 3: Write the failing tests for the engine**

```kotlin
@Test fun aGestureThroughAWordsKeysDecodesToThatWord()
@Test fun aTapDecodesToNothing()
@Test fun noIndexYetDecodesToNothingRatherThanThrowing()      // Review Focus 2
@Test fun anEmptyIndexDecodesToNothing()                       // Review Focus 5
@Test fun aThrowingIndexSourceDecodesToNothing()               // the Throwable wrap
```

- [ ] **Step 4: Run them, watch them fail, implement `BuiltInSwipeEngine`**

One `SwipeDecoder` per index — it owns the bucket and ideal-length caches, so it must outlive a
gesture. Rebuild it only when the index changes.

- [ ] **Step 5: Run the suite**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.swipe.*'`
Expected: PASS, no regressions in the existing swipe tests.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/helium314/keyboard/swipe app/src/test/java/helium314/keyboard/swipe
git commit -m "feat(swipe): put the decoder behind a SwipeEngine interface"
```

---

### Task 2: The index service

**Files:**
- Create: `app/src/main/java/helium314/keyboard/swipe/SwipeIndexService.kt`
- Test: `app/src/test/java/helium314/keyboard/swipe/SwipeIndexServiceTest.kt`

**Interfaces:**
- Consumes: `IndexBuilder.fromDictionaryFile`, `IndexBuilder.merge`, `WordIndex.write/read`,
  `DictionaryInfoUtils` for the dictionary directory.
- Produces: `class SwipeIndexService(context: Context)` with
  `fun index(): WordIndex?` (null until ready, never blocks),
  `fun refresh()` (starts a background build if the fingerprint moved),
  `fun fingerprint(): String`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun theFingerprintChangesWhenADictionaryFileChanges()      // Review Focus 3
@Test fun anIndexWrittenUnderAnotherFingerprintIsRejected()
@Test fun theIndexIsNullUntilTheBuildFinishes()                   // Review Focus 2
@Test fun aMissingDictionaryDirectoryGivesAnEmptyIndexNotACrash()
@Test fun aRebuildReplacesTheIndexWithoutATornRead()
```

The fingerprint is built from each dictionary file's name, length and last-modified time, sorted —
cheap to compute on every start, and it moves whenever a dictionary is added, removed or replaced.

- [ ] **Step 2: Run them, watch them fail, implement the service**

Build on a single background thread, never on the main thread. Write through `WordIndex.write`,
which already renames through a temporary file. Publish the finished index by assigning one
`@Volatile` reference, so a reader sees either the old index or the new one.

- [ ] **Step 3: Run the tests**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.swipe.SwipeIndexServiceTest'`
Expected: PASS.

- [ ] **Step 4: Measure the build on the phone**

The spec's `< 30 MB` and the cold-start cost are both unmeasured. Extend
`SwipeDecodeOnDeviceTest`, or add a sibling, to build an index from a real installed `.dict` at
`IndexBuilder.DEFAULT_CAP` and record **build time, word count and serialised size**. Use the manual
install and `am instrument` route; **never `connectedAndroidTest`**, which uninstalls the app under
test and takes its data directory with it.

Record the numbers in the note. This is the measurement that sets the cap.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/swipe app/src/test app/src/androidTest docs/superpowers/notes
git commit -m "feat(swipe): build and persist the vocabulary index off the main thread"
```

---

### Task 3: Gesture typing available without the proprietary library

**Files:**
- Create: `app/src/main/java/helium314/keyboard/swipe/GestureAvailability.kt`
- Modify: `app/src/main/java/helium314/keyboard/latin/settings/SettingsValues.java:260`
- Modify: `app/src/main/java/helium314/keyboard/settings/SettingsContainer.kt:68`
- Modify: `app/src/main/java/helium314/keyboard/settings/screens/TextCorrectionScreen.kt:60`
- Modify: `app/src/main/java/helium314/keyboard/settings/screens/MainSettingsScreen.kt:80`
- Modify: `app/src/main/java/helium314/keyboard/settings/WelcomeWizard.kt:96`
- Test: `app/src/test/java/helium314/keyboard/swipe/GestureAvailabilityTest.kt`

**Interfaces:**
- Produces: `object GestureAvailability { fun gestureDecodingAvailable(): Boolean }` — true when the
  native library is present **or** the built-in engine is selectable.

**Do not touch** `GestureDataGathering.kt:174`, `GestureDataGatheringSettings.kt:181`,
`MainSettingsScreen.kt:87` or `SettingsActivity.kt:147`. Those gate the NLnet gesture-data gathering
and upload, which is about the closed library specifically, and must keep asking for
`JniUtils.sHaveGestureLib`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun gestureDecodingIsAvailableWithTheNativeLibrary()
@Test fun gestureDecodingIsAvailableWithTheBuiltInEngineAndNoLibrary()
@Test fun gestureDecodingIsUnavailableWhenBothAreOff()
```

- [ ] **Step 2: Run them, watch them fail, implement the predicate**

- [ ] **Step 3: Replace `sHaveGestureLib` at the five user-facing sites**

One line each. `SettingsValues.mGestureInputEnabled` is the one that actually enables gesture input;
the other four decide whether the user can see and reach the settings.

- [ ] **Step 4: Verify the settings tree appears without the library**

Run the app with no native library (`nouserlib` is not needed; simply do not sideload it) and
confirm the gesture typing screen is reachable. Expected: it is, and it was not before.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard app/src/test/java/helium314/keyboard/swipe
git commit -m "feat(swipe): make gesture typing available without the proprietary library"
```

---

### Task 4: Routing gesture suggestions through the engine

**Files:**
- Create: `app/src/main/java/helium314/keyboard/swipe/SwipeSuggestions.kt`
- Modify: `app/src/main/java/helium314/keyboard/latin/suggestions/Suggest.kt:293-302`
- Test: `app/src/test/java/helium314/keyboard/swipe/SwipeSuggestionsTest.kt`

**Interfaces:**
- Consumes: `SwipeEngine` from Task 1, `SwipeIndexService` from Task 2.
- Produces: `object SwipeSuggestions { fun resultsFrom(candidates: List<SwipeCandidate>, locale: Locale, dictionary: Dictionary): SuggestionResults }`.

The single insertion point is the `mDictionaryFacilitator.getSuggestionResults(...)` call at
`Suggest.kt:299`. When the built-in engine is the selected one, its results replace that call's and
every line after it runs unchanged — capitalisation, dedup, the emoji shuffle, the suppression
threshold, the strip.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun aCandidateBecomesASuggestionAboveTheSuppressionThreshold()
@Test fun everyCandidateCarriesANonNullSourceDict()
@Test fun theBestCandidateIsFirstAndThreeAreOffered()
@Test fun scoresPreserveTheDecodersOrdering()
@Test fun noCandidatesGiveAnEmptyResultNotAnException()
```

Scores map from the decoder's `0f..1f` to `(score * 1_000_000).toInt()`, which sits far above
`SUPPRESS_SUGGEST_THRESHOLD` and preserves ordering. The `sourceDict` is the main dictionary for the
current locale, because the batch path capitalises through `sourceDict.mLocale`.

- [ ] **Step 2: Run them, watch them fail, implement `SwipeSuggestions.resultsFrom`**

- [ ] **Step 3: Write the failing test for the routing itself**

```kotlin
@Test fun theNativeEngineKeepsPriorityWhenPresent()
@Test fun theBuiltInEngineIsUsedWhenTheNativeOneIsAbsent()
@Test fun aGestureDuringALayoutSwitchIsAbandoned()        // Review Focus 1
@Test fun noSuggestionsFieldGesturesAreNotDecoded()        // Review Focus 4
```

- [ ] **Step 4: Run them, watch them fail, add the routing to `Suggest.kt`**

Guard the whole engine call with `catch (Throwable)` and fall back to the facilitator's results, so a
decoder fault degrades to "no gesture suggestions" rather than a crash.

- [ ] **Step 5: Run the suite**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.swipe.*'` then
`./gradlew testDebugUnitTest --tests 'helium314.keyboard.latin.*'` (one package per invocation —
both together hang this project's test runner).
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/helium314/keyboard app/src/test/java/helium314/keyboard/swipe
git commit -m "feat(swipe): route gesture suggestions through the selected engine"
```

---

### Task 5: Choosing the engine

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/latin/settings/Settings.kt` (one new key)
- Modify: `app/src/main/java/helium314/keyboard/latin/settings/Defaults.kt` (its default)
- Modify: `app/src/main/java/helium314/keyboard/settings/screens/GestureTypingScreen.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/test/java/helium314/keyboard/swipe/SwipeEngineChoiceTest.kt`

**Interfaces:**
- Produces: `PREF_SWIPE_ENGINE` with values `auto`, `native`, `builtin`, `off`; default `auto` —
  native when present, built-in otherwise, which is what makes the feature appear for a user who
  has no library without changing anything for a user who has one.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun autoPrefersTheNativeEngineWhenPresent()
@Test fun autoFallsBackToTheBuiltInEngine()
@Test fun builtinIsUsedEvenWhenTheNativeLibraryIsPresent()
@Test fun offDecodesNothingWithEitherEngineInstalled()
```

- [ ] **Step 2: Run them, watch them fail, add the preference and the selection**

- [ ] **Step 3: Add the setting to the gesture typing screen**

A list preference, visible whenever `GestureAvailability.gestureDecodingAvailable()` is true. The
strings are English only; this fork has no translation workflow.

- [ ] **Step 4: Run the tests and check the screen on the phone**

Expected: the setting appears, switching it changes which engine decodes, and `off` disables
gesture input.

- [ ] **Step 5: Commit**

```bash
git add app/src/main app/src/test
git commit -m "feat(swipe): choose the gesture engine in settings"
```

---

### Task 6: The measurement that decides the cap

**Files:**
- Create: `docs/superpowers/notes/2026-MM-DD-swipe-on-device-baseline.md`
- Modify: `app/src/androidTest/java/helium314/keyboard/swipe/SwipeDecodeOnDeviceTest.kt`

This is the task the whole decoder plan deferred, now possible because the engine can build a real
index on the phone.

- [ ] **Step 1: Build a real index on the phone and record it**

From the installed Czech and English dictionaries at `DEFAULT_CAP`. Record word count, serialised
size, build time, and peak memory against the spec's **< 30 MB**.

- [ ] **Step 2: Replay the recorded gestures against that index**

The same fixture and harness as the existing on-device test, but with the real index and therefore
**the real language prior** — the first recall figure that is not using a faked one. Record top-1,
top-3, decode median and p95 against **≥ 90 %, ≥ 97 %, < 50 ms**.

- [ ] **Step 3: Set the cap from the measurement**

If the p95 misses 50 ms, lower `IndexBuilder.DEFAULT_CAP` until it fits and record the recall cost.
The projection says the budget fits at roughly 125 000 words; the measurement decides.

- [ ] **Step 4: Walk the device checklist**

Swipe a Czech word with diacritics, a word that needs the base-key rule (`c-e-s-k-y` → `česky`),
an English word, a tap, a scribble, a gesture off the edge, and a gesture during a layout switch.
Each must either insert a sensible word or do nothing.

- [ ] **Step 5: Commit**

```bash
git add docs/superpowers/notes app/src/androidTest
git commit -m "test(swipe): measure the real index on the phone and set the cap"
```

---

## Self-review notes

- **Spec coverage:** goal 1 (a gesture inserts a word) is Tasks 1 and 4; goal 2 (one vocabulary,
  diacritics from base keys) is Tasks 1 and 2 and was already tested in the decoder; goal 3 (three
  candidates, best inserted, alternatives tappable) is Task 4; goal 4 (available without the blob)
  is Tasks 3 and 5; goal 5 (measured, not asserted) is Task 6. The trail and floating preview need
  no work — they are upstream's and the spec says so.
- **Deliberately not here:** tuning the scoring weights, the fallback to "approach B" while the
  index loads (the index returning null already means "no gesture suggestions", which is the same
  behaviour with no extra code), and anything that writes to a dictionary.
- **One deviation from the spec:** it names a `SwipeGesture` type holding "the sampled points and
  times from the existing `InputPointers`". `SwipeDecoder` already takes `List<SwipePoint>`, and a
  `SwipePoint` already carries x, y and milliseconds, so the wrapper would hold one field and add a
  conversion at every call. The interface takes the list. If a later engine needs more of a
  gesture than its points — pressure, pointer count — the wrapper earns its place then.
- **One correction to the spec:** it expected the upstream footprint to be "six to eight small
  edits". Counted: eleven `sHaveGestureLib` sites, of which **five** are user-facing gates to
  change and four belong to the NLnet gathering and stay, the rest being `JniUtils`'s own
  assignments. Task 3 names each one.
- **Interfaces:** `SwipeEngine` from Task 1 is consumed by Tasks 4 and 5; `SwipeIndexService` from
  Task 2 by Tasks 1 and 4; `GestureAvailability` from Task 3 by Task 5. Names checked across tasks.
- **Proportion:** six tasks over a 228-line spec, code blocks limited to signatures and test names.
- **The weakest point:** accuracy. This plan makes the decoder reachable and measurable with a real
  prior; it does not make it good. If Task 6 reports top-3 far below 97 %, the next work is scoring
  — the degenerate shape channel for short words and the equal-weight location channel are the
  ledgered suspects — and not more integration.
