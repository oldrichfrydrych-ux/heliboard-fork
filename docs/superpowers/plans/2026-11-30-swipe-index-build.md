# Swipe index build Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the swipe vocabulary index in a foreground service Android will not kill, and make a
build that has not happened — or cannot happen — visible and retried instead of silently cached as
an empty index.

**Architecture:** A new `SwipeIndexBuildService` owns the 275-second walk and stops itself when done;
`LatinIME.onWindowShown` asks for it once per process. `SwipeIndexService` gains a named state
(`SwipeBuildState`) in place of a nullable index, and `IndexBuilder.fromDictionaryFile` stops
swallowing walk failures so that state can tell "nothing to index" from "could not index". The
gesture settings screen shows the state.

**Tech Stack:** Kotlin, Android foreground service (`specialUse`), Compose for the settings row,
JUnit + Mockito on the JVM, `am instrument` on the device.

**Spec:** `docs/superpowers/specs/2026-11-30-swipe-index-build-design.md` (approved 2026-11-30)

## Global Constraints

- **No `INTERNET` permission, ever.** Nothing in this plan adds a permission beyond
  `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_SPECIAL_USE`.
- minSdk 21, targetSdk 37, no new dependencies.
- New code in `helium314/keyboard/swipe/`. Shared upstream files get one line each where possible;
  `AndroidManifest.xml` and `GestureTypingScreen.kt` are the two exceptions, and `LatinIME.java`
  gets one line.
- **Never `./gradlew connectedAndroidTest`** — it uninstalls the app under test and deletes its data
  directory. Use `adb install -r` plus `adb shell am instrument`.
- Device commands need `MSYS_NO_PATHCONV=1` for `/data/local/tmp` paths; the Gradle test tasks need
  a Java 21 toolchain.
- Run `latin.*` and `swipe.*`/`expander.*` in separate Gradle invocations — one package per
  invocation, or the suite hangs. Two `latin` failures are pre-existing and expected:
  `InputLogicTest.insertLetterIntoWordHangulFails` and `StringUtilsTest.detectEmojiAtStartFails`.
- No progress percentage and no time estimate anywhere in the UI (spec non-goal: per-word cost varies
  threefold across trie order, so any estimate from early progress is a lie).

## Review Focus

Five things the spec implies that no task below fully exercises, most likely to bite first:

1. **`startForeground` refused.** On API 34+ a missing or wrong-typed permission throws
   `ForegroundServiceStartNotAllowedException`; uncaught, that kills the IME process and the
   keyboard with it. Task 1 pins the catch; the device run is the only real proof.
2. **The process is killed mid-walk.** A half-written cache file must not read back as a valid index.
   `WordIndex.read` already checks a fingerprint, but not that the file is complete. Task 2 pins a
   truncated cache file reading back as null.
3. **`onWindowShown` fires on every keyboard appearance** — dozens of times an hour. A build must not
   start per appearance, and the service must not be asked to start while one is running. Task 3
   pins the once-per-process latch.
4. **One dictionary of several is unreadable.** The readable ones must still index, the state must be
   `Failed`, and nothing must be cached. Task 2 pins it.
5. **Notification permission denied.** The service still runs and the build still completes; what the
   user sees is nothing. Task 1 pins that the build does not depend on the notification being posted.

---

## File Structure

| File | Responsibility |
|---|---|
| `swipe/SwipeIndexBuildService.kt` (new) | The Android service: foreground, runs one build, stops itself. |
| `swipe/SwipeBuildState.kt` (new) | The named states and the rules for deriving one from a build's outcome. |
| `swipe/SwipeIndexService.kt` | Gains the state; keeps the fingerprint, cache and executor. |
| `swipe/IndexBuilder.kt` | Walk failures propagate; `BoundedTop` tie-break made explicit. |
| `swipe/SwipeTyping.kt` | Asks for the service once per process; exposes the state. |
| `AndroidManifest.xml` | The service declaration and its two permissions. |
| `latin/LatinIME.java` | One line in `onWindowShown`. |
| `settings/screens/GestureTypingScreen.kt` | Shows the state under the engine picker. |

---

### Task 1: The service starts at all

A spike and the scaffolding in one: the real service, doing nothing but starting foreground and
stopping. **If the device run fails, stop and report — every later task assumes it works.**

**Files:**
- Create: `app/src/main/java/helium314/keyboard/swipe/SwipeIndexBuildService.kt`
- Create: `app/src/test/java/helium314/keyboard/swipe/SwipeIndexBuildServiceTest.kt`
- Modify: `app/src/main/AndroidManifest.xml`
- Create: `docs/superpowers/notes/2026-11-30-swipe-service-spike.md`

**Interfaces:**
- Produces: `class SwipeIndexBuildService : Service()`, with
  `companion object { fun requestBuild(context: Context) }` and
  `internal fun goForeground(): Boolean` — true when `startForeground` succeeded, false when the
  platform refused it. `requestBuild` never throws.

**Why `specialUse`:** `shortService` caps at ~3 minutes and the measured walk is 275 seconds;
`dataSync` is runtime-capped from API 35 and Android steers new code to user-initiated jobs; this
build is neither a user-initiated transfer nor short. `specialUse` fits, and Play's justification
review does not apply because this app is never published (`CLAUDE.md`). It needs
`android:foregroundServiceType="specialUse"` plus a
`PROPERTY_SPECIAL_USE_FGS_SUBTYPE` property on the `<service>` element.

- [ ] **Step 1: Write the failing test**

In `SwipeIndexBuildServiceTest.kt`, with a mocked `Context` whose `startForegroundService` /
`startService` throws:

```kotlin
@Test fun requestingABuildNeverThrowsWhenThePlatformRefuses() {
    val context = mock(Context::class.java)
    `when`(context.startForegroundService(any())).thenThrow(IllegalStateException("not allowed"))
    `when`(context.startService(any())).thenThrow(IllegalStateException("not allowed"))
    SwipeIndexBuildService.requestBuild(context)   // must not throw
}
```

- [ ] **Step 2: Run it and watch it fail**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "helium314.keyboard.swipe.SwipeIndexBuildServiceTest"`
Expected: FAIL — unresolved reference `SwipeIndexBuildService`.

- [ ] **Step 3: Write `SwipeIndexBuildService`**

`onStartCommand` calls `goForeground()` and, for this task only, `stopSelf()` immediately, logging
through `SwipeLog`. `goForeground` creates the notification channel on API 26+, builds a notification
whose text is `R.string.swipe_index_preparing` (add the string: "Preparing gesture typing"), calls
`startForeground` inside `try/catch (Throwable)` and returns whether it succeeded. `requestBuild`
wraps the start call in `try/catch (Throwable)` and uses `startForegroundService` on API 26+,
`startService` below. Return `START_NOT_STICKY` — a killed build is not resumed (spec non-goal).

- [ ] **Step 4: Run it and watch it pass**

Run: same command as Step 2.
Expected: PASS.

- [ ] **Step 5: Declare it in the manifest**

`<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />` and
`android.permission.FOREGROUND_SERVICE_SPECIAL_USE`, plus the `<service>` element with
`android:exported="false"`, `android:foregroundServiceType="specialUse"` and the subtype property
value `swipe_index_build`.

- [ ] **Step 6: Call it from the keyboard**

One line in `LatinIME.onWindowShown` (`app/src/main/java/helium314/keyboard/latin/LatinIME.java:938`):
`SwipeTyping.INSTANCE.onKeyboardShown(this);` — and in `SwipeTyping`, `onKeyboardShown(context)`
calls `SwipeIndexBuildService.requestBuild` behind a `@Volatile private var requested = false` latch
so it happens once per process. `onWindowShown` fires on every keyboard appearance.

- [ ] **Step 7: Build, install and measure on the device**

```bash
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb logcat -c
# open the keyboard in any text field, then:
adb logcat -d -s SwipeIndexBuildService:V ActivityManager:W
```
Expected: a log line saying the service went foreground. A
`ForegroundServiceStartNotAllowedException` or `startForeground` refusal in the log is the no-go
answer — record it and stop.

- [ ] **Step 8: Write the note and commit**

`docs/superpowers/notes/2026-11-30-swipe-service-spike.md`: the device, the SDK level, the exact log
lines, whether the notification was visible, and the go/no-go. Commit both.

---

### Task 2: A failed walk is a failed walk

The spec's goal 3. Today `IndexBuilder.fromDictionaryFile` catches `Throwable` and returns
`emptyList()`, so `SwipeIndexService.loadOrBuild`'s `failed` flag is **unreachable from production
code** — only the test's fake throws. A real unreadable dictionary yields an empty index, cached
under the real fingerprint, and gesture typing is dead until the dictionary changes.

**Files:**
- Create: `app/src/main/java/helium314/keyboard/swipe/SwipeBuildState.kt`
- Modify: `app/src/main/java/helium314/keyboard/swipe/IndexBuilder.kt` (remove the outer `catch`)
- Modify: `app/src/main/java/helium314/keyboard/swipe/SwipeIndexService.kt`
- Test: `app/src/test/java/helium314/keyboard/swipe/SwipeBuildStateTest.kt`

**Interfaces:**
- Consumes: nothing from Task 1.
- Produces: `enum class SwipeBuildState { NOTHING_TO_INDEX, PREPARING, READY, FAILED }` and
  `fun SwipeIndexService.state(): SwipeBuildState`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun aWalkThatCannotRunDoesNotLookLikeAnEmptyDictionary() {
    // No native library on the JVM, so the walk cannot run. It must throw, not return empty.
    assertFailsWith<Throwable> { IndexBuilder.fromDictionaryFile(dict("main_cs")) }
}

@Test fun aBuildWithNoDictionariesAtAllSaysSoRatherThanFailing() {
    val service = SwipeIndexService(FakeDictionaries(emptyList()), cache(), now)
    service.refresh()
    assertEquals(SwipeBuildState.NOTHING_TO_INDEX, service.state())
}

@Test fun oneUnreadableDictionaryStillIndexesTheOthersAndReportsFailed() {
    val source = FailingOn("broken_xx", listOf(dict("main_cs"), dict("broken_xx")))
    val service = SwipeIndexService(source, cache(), now)
    service.refresh()
    assertEquals(SwipeBuildState.FAILED, service.state())
    assertTrue(service.index()!!.words.any { it.word.startsWith("main_cs") })
}

@Test fun aTruncatedCacheFileIsNotTrustedAsAnIndex() {
    val file = cache()
    WordIndex(listOf(IndexedWord("ahoj", 1f))).write(file, "fp")
    file.writeBytes(file.readBytes().dropLast(4).toByteArray())
    assertNull(WordIndex.read(file, "fp"))
}

@Test fun theStateIsPreparingBeforeAnythingIsPublished() {
    val service = SwipeIndexService(FakeDictionaries(listOf(dict("main_cs"))), cache(), blocked)
    service.refresh()
    assertEquals(SwipeBuildState.PREPARING, service.state())
}
```

`FailingOn` is a `DictionarySource` whose `wordsFrom` throws for one named file. `blocked` is an
`Executor` that never runs its task.

- [ ] **Step 2: Run them and watch them fail**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "helium314.keyboard.swipe.SwipeBuildStateTest"`
Expected: FAIL — `SwipeBuildState` unresolved; `aWalkThatCannotRunDoesNotLookLikeAnEmptyDictionary`
fails because the walk returns an empty list instead of throwing.

- [ ] **Step 3: Remove `fromDictionaryFile`'s outer `catch (Throwable)`**

Keep the `finally { dict.close() }`. The one production caller, `SwipeIndexService.loadOrBuild`,
already catches per file and sets `failed`. Update the KDoc to say the throw is deliberate — a walk
that cannot run must be distinguishable from a dictionary with nothing in it.

- [ ] **Step 4: Add `SwipeBuildState` and track it in `SwipeIndexService`**

`@Volatile private var state` starts at `PREPARING`. `refresh` sets `NOTHING_TO_INDEX` when
`source.files()` is empty; `loadOrBuild` sets `READY` on a clean build or a cache hit, and `FAILED`
when any file threw. The existing "do not cache a failed build" branch stays.

- [ ] **Step 5: Make `WordIndex.read` reject a short file**

Write the word count in the header and check it against what was read; return null on a mismatch.

- [ ] **Step 6: Run the swipe suite**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "helium314.keyboard.swipe.*"`
Expected: PASS, with `ReviewFixesTest` and `SwipeIndexServiceTest` still green.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/helium314/keyboard/swipe app/src/test/java/helium314/keyboard/swipe
git commit -m "fix(swipe): let a failed dictionary walk be seen as one"
```

---

### Task 3: The walk runs in the service

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/swipe/SwipeIndexBuildService.kt`
- Modify: `app/src/main/java/helium314/keyboard/swipe/SwipeTyping.kt`
- Test: `app/src/test/java/helium314/keyboard/swipe/SwipeIndexBuildServiceTest.kt`

**Interfaces:**
- Consumes: `SwipeIndexBuildService.requestBuild(context)`, `goForeground()` from Task 1;
  `SwipeBuildState` and `SwipeIndexService.state()` from Task 2.
- Produces: `SwipeTyping.buildNow(): Boolean` — runs one build synchronously on the caller's thread
  (the service's), returning false when there was nothing to do.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun theBuildIsAskedForOnceHoweverOftenTheKeyboardAppears() {
    val context = mock(Context::class.java)
    repeat(20) { SwipeTyping.onKeyboardShown(context) }
    verify(context, times(1)).startForegroundService(any())
}

@Test fun aBuildWithNothingToDoReportsSoSoTheServiceCanStop() {
    assertFalse(SwipeTyping.buildNowWith(SwipeIndexService(FakeDictionaries(emptyList()), cache(), now)))
}
```

- [ ] **Step 2: Run them and watch them fail**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "helium314.keyboard.swipe.SwipeIndexBuildServiceTest"`
Expected: FAIL — `buildNowWith` unresolved.

- [ ] **Step 3: Give `SwipeIndexService` a synchronous build entry**

`internal fun buildBlocking(): Boolean` — the body of `refresh`'s executor block, run on the calling
thread, returning whether a build happened. `refresh()` keeps its executor and calls it, so the two
paths share one implementation and only one of them can be running: guard both with a single
`AtomicBoolean` so the service and the executor cannot walk at once (spec anti-goal).

- [ ] **Step 4: Run the walk from the service**

`onStartCommand`: if `goForeground()` is false, log and `stopSelf()` without building — a background
build would be killed, and pretending otherwise is the current failure in a new hat. Otherwise run
`SwipeTyping.buildNow()` on a single background thread and `stopSelf()` in its `finally`.

- [ ] **Step 5: Run the swipe suite**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "helium314.keyboard.swipe.*"`
Expected: PASS.

- [ ] **Step 6: Verify on the device**

Install, open the keyboard in a text field, and watch:
```bash
adb logcat -d -s SwipeIndexBuildService:V SwipeIndexService:V
```
Expected: the service goes foreground, the walk logs its start, and the service stops after it. Note
the wall-clock time against the measured 275 s per dictionary.

- [ ] **Step 7: Commit**

---

### Task 4: The state where the user can see it

**The design says the suggestion strip; this puts it in settings instead.** Every strip item is a
`SuggestedWordInfo` that commits its text on tap — there is no non-committable kind — so a strip
message means editing `SuggestionStripView` and the click path, a shared upstream file, to add one.
The gesture settings screen is ours, the user who just enabled gesture typing is looking at it, and
it can show `FAILED` and `NOTHING_TO_INDEX`, which a strip hint never could. **Olda's call at plan
review; if he wants the strip, this task grows and `SuggestionStripView` joins the file list.**

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/settings/screens/GestureTypingScreen.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/test/java/helium314/keyboard/swipe/SwipeBuildStateTest.kt`

**Interfaces:**
- Consumes: `SwipeBuildState`, `SwipeTyping.state()`.
- Produces: `fun SwipeBuildState.messageRes(): Int`.

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun everyStateHasSomethingToSay() {
    SwipeBuildState.entries.forEach { assertNotEquals(0, it.messageRes()) }
}

@Test fun onlyPreparingPromisesThatGestureTypingIsComing() {
    assertEquals(R.string.swipe_index_preparing, SwipeBuildState.PREPARING.messageRes())
    assertNotEquals(R.string.swipe_index_preparing, SwipeBuildState.FAILED.messageRes())
}
```

- [ ] **Step 2: Run it and watch it fail**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "helium314.keyboard.swipe.SwipeBuildStateTest"`
Expected: FAIL — `messageRes` unresolved.

- [ ] **Step 3: Add the strings and `messageRes()`**

`swipe_index_preparing` "Preparing gesture typing" (already added in Task 1),
`swipe_index_ready` "Gesture typing is ready", `swipe_index_none` "No dictionaries to prepare from",
`swipe_index_failed` "Could not prepare gesture typing". No percentage, no estimate.

- [ ] **Step 4: Show it under the engine picker**

In `createGestureTypingSettings`, wrap the `PREF_SWIPE_ENGINE` `ListPreference` in a `Column` with a
`Text` below it reading `stringResource(SwipeTyping.state().messageRes())`.

- [ ] **Step 5: Run the swipe suite, then build**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "helium314.keyboard.swipe.*"` then
`./gradlew :app:assembleDebug`
Expected: PASS, then a successful build.

- [ ] **Step 6: Commit**

---

### Task 5: A reproducible cap

`BoundedTop` compares only on probability, and the Czech dictionary has 253 distinct probability
values across 3.15 M words — so which words survive the 100 000-word cut is decided by heap layout.

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/swipe/IndexBuilder.kt`
- Test: `app/src/test/java/helium314/keyboard/swipe/IndexBuilderTest.kt`

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun theSameWordsAtTheSameProbabilityAlwaysSurviveTheCap() {
    val words = (1..200).map { "w%03d".format(it) to 7 }      // every probability identical
    val forward = IndexBuilder.BoundedTop(10).apply { words.forEach { add(it.first, it.second) } }
    val backward = IndexBuilder.BoundedTop(10).apply { words.reversed().forEach { add(it.first, it.second) } }
    assertEquals(forward.result().map { it.word }, backward.result().map { it.word })
}
```

- [ ] **Step 2: Run it and watch it fail**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "helium314.keyboard.swipe.IndexBuilderTest"`
Expected: FAIL — the two orders keep different words.

- [ ] **Step 3: Make the tie-break explicit**

The heap's comparator becomes probability ascending, then word descending (so the word evicted is
the lexicographically last of the least probable); the eviction comparison in `add` and the sort in
`fromProbabilities` use the same order.

- [ ] **Step 4: Run the swipe suite**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "helium314.keyboard.swipe.*"`
Expected: PASS. `ScoreUnchangedTest`'s golden scores must still hold — the tie-break changes which
words are kept, not how any word scores.

- [ ] **Step 5: Re-measure recall on the device**

The cap table in `IndexBuilder`'s KDoc was measured with the old tie-break. Delete the stale
`real-index.bin` so it rebuilds, then:
```bash
MSYS_NO_PATHCONV=1 adb shell rm -f /data/data/cz.olda.keyboard.debug/files/swipe/real-index.bin
adb shell am instrument -w -e class helium314.keyboard.swipe.SwipeIndexOnDeviceTest \
  cz.olda.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner
```
Expected: top-1 and top-3 within a point of 0.557 / 0.719 at the 100 000 cap. **A larger move means
the tie-break changed the vocabulary materially — report it rather than editing the table.**

- [ ] **Step 6: Update the KDoc table with the measured figures and commit**

---

## Self-Review

**Spec coverage.** Goal 1 → Tasks 1 and 3. Goal 2 → Task 4, by a different route than the spec named,
flagged in the task and at handoff. Goal 3 → Task 2. The tie-break fix → Task 5. The spike the design
asks the plan to open with → Task 1. Non-goals respected: nothing here resumes a build, speeds up the
walk, or shows a percentage.

**Gap I am naming rather than fixing.** The spec's "once per session" strip message does not exist in
this plan; Task 4 substitutes a settings row and says why. That is the one place the plan departs
from the approved design.

**Type consistency.** `SwipeBuildState` is the same four-value enum in Tasks 2, 3 and 4;
`state()`, `buildBlocking()`, `buildNow()`, `requestBuild()` and `goForeground()` are each defined
once and referenced by the same name afterwards.

**Review Focus.** Items 1, 3, 4 and 5 have tests in Tasks 1–3. Item 2 (a truncated cache) has one in
Task 2. The device runs in Tasks 1, 3 and 5 are the only proof for anything involving the platform or
the native walk, which is inherent: neither runs on the JVM.
