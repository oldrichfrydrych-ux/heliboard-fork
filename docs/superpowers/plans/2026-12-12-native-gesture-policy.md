# Native Gesture Policy Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Decode a swipe through AOSP's native `Suggest` beam over the real `.dict` trie, as a
`GestureSuggestPolicy` this fork supplies, selectable in settings beside the two existing engines.

**Architecture:** AOSP deleted only the gesture *policy* — the geometric spatial pipeline, the
per-frame key probabilities and the gesture node state all survive. So this fills in the three
interfaces (`Traversal`, `Weighting`, `Scoring`) plus a pure alignment function, and touches two
upstream native files, both append-only. `getMaxPointerCount()` returning `MAX_POINTER_COUNT_G` is
the switch that turns the geometric pipeline on.

**Tech Stack:** C++11 under ndk-build (NDK 28.0.13004108), Kotlin/Compose for the routing and
settings, gtest from the NDK's bundled googletest for host tests, Gradle `androidTest` for
on-device measurement.

**Spec:** `docs/superpowers/specs/2026-12-12-native-gesture-policy-design.md` — read it first; this
plan argues from it and does not restate its reasoning.

## Global Constraints

- **No `INTERNET` permission, ever.** Nothing here needs the network at runtime. The host harness
  takes googletest from the installed NDK, not from a download.
- Every new file starts with `// SPDX-License-Identifier: GPL-3.0-only` (`.kt`) or the equivalent
  C++ comment. HeliBoard's existing notices stay untouched.
- All new native files live under `app/src/main/jni/src/suggest/policyimpl/gesture/`. The only
  upstream native files that may change are `gesture_suggest_policy_factory.h` and
  `NativeFileList.mk`, both append-only. If a task needs a third, stop and say so.
- Do **not** define `FLAG_DBG` or `FLAG_DO_PROFILE` in the host build: that branch of `defines.h`
  includes `<execinfo.h>`, which does not exist on Windows. Without them `ASSERT` is a no-op and
  `defines.h` compiles clean.
- Any new user-visible English string goes in `values/strings.xml` **and** `values-en-rGB`,
  `values-en-rAU`, `values-en-rCA`, `values-en-rIN`, per `CLAUDE.md`.
- `./gradlew assembleOptimized` is the build that goes on the phone, never `debug`.
- **Never run `./gradlew connectedDebugNoMinifyAndroidTest`.** It uninstalls the app under test,
  which here is the keyboard in daily use, and takes its settings, snippets and dictionaries with
  it. It has done so once. Install by hand and drive the instrumentation directly; the commands are
  in `docs/superpowers/notes/2026-11-29-swipe-replay-signal.md`.
- The JVM test suite needs a Java 21 toolchain and a green run is **8 pre-existing failures**, not
  zero. Compare against that baseline, not against zero.
- No accuracy or latency claim without a number from a named harness, its sample size and its
  interval. Scoring constants are chosen on the tuning split and reported on held-out, split by
  batch.

## Review Focus

Input classes the spec implies but that no task's own deliverable would naturally exercise. Each
line's test is added to the task that owns the code.

1. **A tap, or a two-frame flick, routed to the gesture decoder.** `mSampledInputSize` is 1 or 2;
   the alignment must not read frame `-1` or past the end, and must return "cannot place" rather
   than a cheap cost. → Task 2.
2. **A gesture that leaves the keyboard and comes back.** Frames where no key has any probability,
   so every lookup is `MAX_VALUE_FOR_WEIGHTING`. Expected: no suggestions, no crash, not a garbage
   word. → Task 2.
3. **A word shorter than the stroke, and a word longer than it.** With
   `needsToTraverseAllUserInput` false, nothing forces a candidate to explain the whole gesture, so
   unconsumed frames and completion both have to cost something or the shortest word wins every
   decode. → Task 5.
4. **A layout switch mid-gesture.** The session's `ProximityInfo` changes under a beam that is being
   continued, so key indices from the old layout can reach the new one. Expected: the beam restarts
   rather than scoring against the wrong grid. **This one gets no unit test**: it needs a live
   session and two keyboards, neither of which exists on the host. It is covered by making Task 4's
   continuation predicate conservative enough that it cannot arise, and by the checklist in Task 7.
   → Task 4 (design), Task 7 (check).
5. **A scribble.** Thirty-odd frames becomes hundreds; the node cache saturates and the 50 ms budget
   is the first thing to go. Expected: bounded work and a truncated beam, not a wedged keyboard.
   → Task 8.

---

### Task 1: Host test harness and the constants file

The harness comes first because every later task's unit tests run in it. It covers the pure files
only — `ProximityInfo` needs a `JNIEnv` and the dictionary path needs POSIX `mmap`, so an
end-to-end host decode is not available (spec, Constraints).

**Files:**
- Create: `app/src/main/jni/host/CMakeLists.txt`
- Create: `app/src/main/jni/host/README.md`
- Create: `app/src/main/jni/src/suggest/policyimpl/gesture/gesture_scoring_params.h`
- Create: `app/src/main/jni/src/suggest/policyimpl/gesture/gesture_scoring_params.cpp`
- Test: `app/src/main/jni/tests/suggest/policyimpl/gesture/gesture_scoring_params_test.cpp`

**Interfaces:**
- Consumes: nothing.
- Produces: `latinime::GestureScoringParams`, a class of `static const` members mirroring
  `ScoringParams`' shape (declared in the header, defined in the `.cpp`):
  `MAX_SPATIAL_DISTANCE` (float), `MAX_CACHE_DIC_NODE_SIZE` (int),
  `MAX_CACHE_DIC_NODE_SIZE_FOR_LOW_PROBABILITY_LOCALE` (int), `DISTANCE_WEIGHT_LANGUAGE` (float),
  `ALIGNMENT_LOOKAHEAD_FRAMES` (int), `COST_SKIPPED_FRAME` (float), `COST_UNCONSUMED_FRAME` (float),
  `COST_COMPLETION_PER_CHAR` (float), `FINAL_SCORE_BASE` (int), `FINAL_SCORE_PER_INPUT` (int).
  A CMake target named `gesture_host_tests`.

- [ ] **Step 1: Write the failing test that pins every constant**

```cpp
#include "suggest/policyimpl/gesture/gesture_scoring_params.h"
#include <gtest/gtest.h>
#include <cmath>

namespace latinime {
namespace {

// Pinned on purpose: a sweep must change this test deliberately, not by accident.
TEST(GestureScoringParamsTest, constantsHaveTheirChosenValues) {
    EXPECT_FLOAT_EQ(<chosen>, GestureScoringParams::MAX_SPATIAL_DISTANCE);
    EXPECT_EQ(<chosen>, GestureScoringParams::MAX_CACHE_DIC_NODE_SIZE);
    // ...one line per constant listed in Interfaces, no exceptions
}

TEST(GestureScoringParamsTest, costsAreFiniteAndNonNegative) {
    for (const float cost : { GestureScoringParams::COST_SKIPPED_FRAME,
                              GestureScoringParams::COST_UNCONSUMED_FRAME,
                              GestureScoringParams::COST_COMPLETION_PER_CHAR }) {
        EXPECT_TRUE(std::isfinite(cost));
        EXPECT_LE(0.0f, cost);
    }
}

} // namespace
} // namespace latinime
```

Choose each starting value in this step and write it into both the test and the `.cpp`, with a
one-line comment beside the definition saying what it is for and why that magnitude. The spec
delegates the values (What is left to the builder) and requires the reasoning to live next to them.
Where a gesture value has a tap analogue, say how it relates to `ScoringParams`' value.

- [ ] **Step 2: Run it and watch it fail to configure**

Run: `cmake -S app/src/main/jni/host -B build/host-gtest && cmake --build build/host-gtest`
Expected: CMake error — no `gesture_scoring_params.h`.

- [ ] **Step 3: Write `gesture_scoring_params.h` and `.cpp`**

Mirror `app/src/main/jni/src/suggest/policyimpl/typing/scoring_params.h`: `static const` members
declared in the header, defined in the `.cpp`. Include only `defines.h`.

- [ ] **Step 4: Write `host/CMakeLists.txt`**

A `gesture_host_tests` executable from the test files plus `gesture_scoring_params.cpp`, with
`app/src/main/jni/src` on the include path. Take googletest from the NDK:
`add_subdirectory($ENV{ANDROID_NDK_HOME}/sources/third_party/googletest)` — it ships a
`CMakeLists.txt`, verified present in NDK 28.0.13004108 — or let `GTEST_ROOT` be passed in. Do not
define `FLAG_DBG`. C++11, warnings on.

Keep the source list in this file explicit and minimal: it is a different and much shorter list than
`NativeFileList.mk`'s, for a different purpose, so the spec's "do not duplicate the list by hand"
does not bite — there is nothing to drift from. Widening the harness to files that include
`dic_traverse_session.h` means finding `jni.h` for the host; that is optional and out of scope here.

- [ ] **Step 5: Run the tests and watch them pass**

Run: `cmake --build build/host-gtest && ./build/host-gtest/gesture_host_tests`
Expected: all PASS.

- [ ] **Step 6: Write `host/README.md`**

The two commands, the NDK path assumption, what the harness does and does not cover, and the
`FLAG_DBG` warning. One screen.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/jni/host app/src/main/jni/src/suggest/policyimpl/gesture app/src/main/jni/tests/suggest/policyimpl/gesture
git commit -m "build(gesture): a host gtest harness, and the gesture scoring constants"
```

---

### Task 2: The alignment search, as a pure function

This is the whole design in one function (spec, "How a letter is priced"). It is a template in a
header so the host test can drive it with hand-written probability maps and production can drive it
off the session, with no `ProximityInfo` in either.

**Files:**
- Create: `app/src/main/jni/src/suggest/policyimpl/gesture/gesture_alignment.h`
- Test: `app/src/main/jni/tests/suggest/policyimpl/gesture/gesture_alignment_test.cpp`
- Modify: `app/src/main/jni/host/CMakeLists.txt` (add the new test file)

**Header-only, and that is a change from the spec**, which lists this as `.h` / `.cpp`. A template on
the probability source costs nothing at runtime and lets the host test drive it with a plain lambda,
where a `.cpp` would force either `std::function` in the hot path or a `ProximityInfoState` the host
cannot build. If a non-template version turns out to be needed, the `.cpp` comes back and the tests
do not change.

**Interfaces:**
- Consumes: `GestureScoringParams` from Task 1.
- Produces:

```cpp
namespace latinime {
class GestureAlignment {
 public:
    struct Alignment {
        int frame;              // chosen frame, or NOT_AN_INDEX when the letter cannot be placed
        float cost;             // this letter's spatial cost
        float terminalDiffCost; // cost of ending the word at this frame
    };

    // probabilityAt(frame, keyIndex) returns the -log probability of that key at that frame, and
    // MAX_VALUE_FOR_WEIGHTING when the frame does not support it.
    template <typename ProbabilitySource>
    static Alignment alignLetter(const ProbabilitySource &probabilityAt,
            const int sampledInputSize, const int fromFrame, const int keyIndex);
};
} // namespace latinime
```

- [ ] **Step 1: Write the failing tests**

```cpp
namespace {
// A probability source over a hand-written table; frames not in the table support no key.
struct TableSource {
    std::vector<std::unordered_map<int, float>> frames;
    float operator()(const int frame, const int keyIndex) const {
        const auto it = frames[frame].find(keyIndex);
        return it == frames[frame].end()
                ? static_cast<float>(MAX_VALUE_FOR_WEIGHTING) : it->second;
    }
};

// Fails the test if it is ever consulted.
struct NeverCalledSource {
    mutable bool called = false;
    float operator()(const int, const int) const { called = true; return 0.0f; }
};
} // namespace

TEST(GestureAlignmentTest, picksTheCheapestFrameAtOrAfterTheStart)
// three frames, key 7 cheapest at frame 2 -> Alignment::frame == 2

TEST(GestureAlignmentTest, neverLooksBackBeforeTheStartingFrame)
// key 7 cheapest at frame 0, fromFrame 2 -> frame >= 2, and the frame-0 cost is not returned

TEST(GestureAlignmentTest, aKeyNotOnTheLayoutIsAHardMissAndIsNeverLookedUp) {
    NeverCalledSource source;
    const auto result = GestureAlignment::alignLetter(source, 8, 0, NOT_AN_INDEX);
    EXPECT_EQ(NOT_AN_INDEX, result.frame);
    EXPECT_FALSE(source.called);   // Review Focus: the NOT_AN_INDEX trap
}

TEST(GestureAlignmentTest, aFrameThatSupportsNoKeyYieldsNoPlacement)
// every lookup MAX_VALUE_FOR_WEIGHTING -> frame == NOT_AN_INDEX  (Review Focus 2)

TEST(GestureAlignmentTest, aSingleFrameStrokeStaysInBounds)
// sampledInputSize 1, fromFrame 0 -> no read of frame -1 or frame 1  (Review Focus 1)

TEST(GestureAlignmentTest, startingPastTheEndYieldsNoPlacement)
// fromFrame == sampledInputSize -> frame == NOT_AN_INDEX, source never called

TEST(GestureAlignmentTest, terminalDiffCostRisesWithFramesLeftUnconsumed)
// same letter placed at frame 2 of 4 and frame 2 of 20: the second terminalDiffCost is larger
```

- [ ] **Step 2: Run them and watch them fail**

Run: `./build/host-gtest/gesture_host_tests --gtest_filter=GestureAlignmentTest.*`
Expected: build failure — no `gesture_alignment.h`.

- [ ] **Step 3: Implement `alignLetter`**

The `keyIndex == NOT_AN_INDEX` and `fromFrame >= sampledInputSize` guards come first, before any
call to the source — the tests above fail otherwise. How far forward to look
(`ALIGNMENT_LOOKAHEAD_FRAMES`), whether frame advance must be monotonic, and how a skipped frame is
priced (`COST_SKIPPED_FRAME`) are the spec's explicit builder decisions; record the choice in a
comment at the top of the file, in two or three sentences, as the thing a later measurement will
argue with.

- [ ] **Step 4: Run them and watch them pass**

Run: `./build/host-gtest/gesture_host_tests --gtest_filter=GestureAlignmentTest.*`
Expected: all PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/jni/src/suggest/policyimpl/gesture/gesture_alignment.h app/src/main/jni/tests/suggest/policyimpl/gesture/gesture_alignment_test.cpp app/src/main/jni/host/CMakeLists.txt
git commit -m "feat(gesture): the alignment search, as a pure testable function"
```

---

### Task 3: The spike — a registered policy that expands nothing

**This task answers the question the whole design rests on**, and reading cannot settle it: whether
a decade-dormant geometric path still runs. The spec names it as the first thing to build. Its
deliverable is deliberately useless as a feature: a gesture reaches our C++, the keyboard survives,
and no word comes out.

The routing and the settings row are in here rather than in a later task because without them the
policy cannot be reached at all: `nativeCanDecodeGestures()` is false on this phone (no sideloaded
library), so the native path is never called, and there is no visible engine row to select
`POLICY` with (spec, "There is no settings row today"). Scaffolding belongs to the deliverable that
needs it.

**Files:**
- Create: `app/src/main/jni/src/suggest/policyimpl/gesture/gesture_suggest_policy.h`
- Create: `gesture_traversal.h` / `.cpp`, `gesture_weighting.h` / `.cpp`, `gesture_scoring.h` /
  `.cpp` (all in the same directory, all stubs this task)
- Modify: `app/src/main/jni/src/suggest/policyimpl/gesture/gesture_suggest_policy_factory.h`
- Modify: `app/src/main/jni/NativeFileList.mk`
- Modify: `app/src/main/java/helium314/keyboard/swipe/GestureAvailability.kt`
- Modify: `app/src/main/java/helium314/keyboard/swipe/SwipeEngineChoice.kt`
- Modify: `app/src/main/java/helium314/keyboard/latin/suggestions/Suggest.kt`
- Modify: `app/src/main/java/helium314/keyboard/settings/screens/GestureTypingScreen.kt`
- Modify: `app/src/main/res/values/strings.xml` and `values-en-rGB`, `-rAU`, `-rCA`, `-rIN`
- Test: `app/src/test/java/helium314/keyboard/swipe/SwipeEngineChoiceTest.kt`

**Interfaces:**
- Consumes: `GestureScoringParams` (Task 1).
- Produces: `latinime::GestureSuggestPolicy::getInstance()`, and
  `GestureTraversal` / `GestureWeighting` / `GestureScoring`, each with a
  `static const X *getInstance()`, mirroring `typing_suggest_policy.h`.
  Kotlin: `SwipeEngineChoice.POLICY("policy")`;
  `SwipeEngineChoice.nativeMayBeCalled(policyPresent: Boolean, libraryPresent: Boolean): Boolean`;
  `GestureAvailability.builtInPolicyPresent` (`const val`, true).

- [ ] **Step 1: Write the failing routing tests**

```kotlin
// SwipeEngineChoiceTest.kt
@Test fun autoIsUnchangedByThePolicy()
// AUTO.nativeMayBeCalled(policyPresent = true, libraryPresent = false) == false
// AUTO.builtInAnswers(nativeAnswered = false) == true

@Test fun policyCallsNativeOnlyWhenThePolicyIsReallyInTheProcess()
// POLICY.nativeMayBeCalled(policyPresent = true,  libraryPresent = false) == true
// POLICY.nativeMayBeCalled(policyPresent = false, libraryPresent = false) == false

@Test fun policyRefusesWhenTheSideloadedLibraryReplacedOurs()
// POLICY.nativeMayBeCalled(policyPresent = true, libraryPresent = true) == false
// -- the two libraries never coexist, so with the blob loaded our policy is absent and POLICY
//    must not silently alias NATIVE

@Test fun policyNeverLetsTheKotlinDecoderAnswer()
// POLICY.builtInAnswers(nativeAnswered = false) == false

@Test fun anUnknownStoredValueStillFallsBackToAuto()
// SwipeEngineChoice.from("policy") == POLICY, from("nonsense") == AUTO
```

- [ ] **Step 2: Run them and watch them fail**

Run: `./gradlew testDebugNoMinifyUnitTest --tests '*SwipeEngineChoiceTest*'`
Expected: compile failure — no `POLICY`, no `nativeMayBeCalled`.

- [ ] **Step 3: Add `POLICY` and `nativeMayBeCalled` to `SwipeEngineChoice`, and `builtInPolicyPresent` to `GestureAvailability`**

`AUTO`'s behaviour must not change: library if present, else the Kotlin decoder (Olda's decision,
2026-12-12, recorded in the spec). Extend the enum's doc comment to say why `AUTO` does not route to
the policy, so the next reader does not "fix" it.

- [ ] **Step 4: Run them and watch them pass**

Run: `./gradlew testDebugNoMinifyUnitTest --tests '*SwipeEngineChoiceTest*'`
Expected: PASS.

- [ ] **Step 5: Write the stub policy triple**

Every `Traversal` method returns the value that expands nothing and permits nothing:
`getMaxPointerCount()` returns `MAX_POINTER_COUNT_G` — **that one matters even in the stub**, since
it is what makes the session compute char probabilities at all — and everything else returns
`false`, `0`, or `MAX_VALUE_FOR_WEIGHTING`. Same for `Weighting` and `Scoring`: no cost is ever
cheap, `getMostProbableString` writes nothing. 16 `Traversal` methods, 16 `Weighting`, 6 `Scoring`;
the compiler lists any you miss.

- [ ] **Step 6: Register it, and add the sources to the build**

In `gesture_suggest_policy_factory.h`, return `GestureSuggestPolicy::getInstance()` when
`sGestureSuggestFactoryMethod` is null (spec, Registration — the exact three lines are there). Append
the new `.cpp` files to `LATIN_IME_CORE_SRC_FILES` in `NativeFileList.mk`, beside the existing
`suggest/policyimpl/gesture/gesture_suggest_policy_factory.cpp` entry at line 90.

- [ ] **Step 7: Route the native call, and surface the settings row**

In `Suggest.kt`, the condition at the `nativeResults` line becomes the engine's
`nativeMayBeCalled(GestureAvailability.builtInPolicyPresent, JniUtils.sHaveGestureLib)` rather than
`nativeCanDecodeGestures()`. `GestureAvailability.nativeCanDecodeGestures()` keeps its name, its
meaning and its SIGSEGV doc comment.

In `GestureTypingScreen.kt`, add `Settings.PREF_SWIPE_ENGINE` to the screen's `items` list — it is
absent today, which is why no engine row renders — and add the `swipe_engine_policy` option to the
existing `ListPreference`. Adding the row makes `NATIVE` selectable for the first time on a phone
with no library, where it can never answer: hide it or disable it with a reason. Silently selectable
is the one option the anti-goals rule out. New strings in all five locale files.

- [ ] **Step 8: Build and install**

Run: `./gradlew assembleOptimized` then install the APK by hand.
Expected: builds; the app starts; the Gesture Typing screen now shows an engine row with four
options.

- [ ] **Step 9: Walk the spike on the phone, and write down what happened**

Select the policy engine. Then, in a text field: swipe a short word, tap a single key, scribble, and
swipe off the edge of the keyboard. Capture `adb logcat` for the keyboard process throughout.

Expected: the keyboard survives all four, and the suggestion strip offers nothing from the gesture.
**If the process dies, stop here and report it** — that is the risk this task exists to find, and
the spec says to stop and say so rather than write the rest. Record the outcome, the logcat
evidence, and the four cases in
`docs/superpowers/notes/2026-12-12-native-gesture-spike.md`.

- [ ] **Step 10: Commit**

```bash
git add app/src/main/jni app/src/main/java app/src/main/res app/src/test docs/superpowers/notes
git commit -m "feat(gesture): register a do-nothing gesture policy, and make it selectable"
```

---

### Task 4: `GestureTraversal`

**Files:**
- Modify: `app/src/main/jni/src/suggest/policyimpl/gesture/gesture_traversal.h` / `.cpp`
- Test: `app/src/main/jni/tests/suggest/policyimpl/gesture/gesture_traversal_test.cpp`
- Modify: `app/src/main/jni/host/CMakeLists.txt`

**Interfaces:**
- Consumes: `GestureScoringParams` (Task 1).
- Produces: nothing new; fills in the stub from Task 3.

The per-method decisions are a table in the spec (`GestureTraversal`, method by method). Implement
that table. Five rows are flagged `[measure]`: they get a defensible starting value and a comment
saying what measurement would settle them, not an argument.

- [ ] **Step 1: Write the failing tests for the session-free methods**

Only the methods that take no `DicTraverseSession` can be tested on the host; the rest are covered
on the device in Task 8. That is six methods and they include the switch:

```cpp
TEST(GestureTraversalTest, asksForTwoPointersWhichIsWhatTurnsTheGeometricPipelineOn) {
    EXPECT_EQ(MAX_POINTER_COUNT_G, GestureTraversal::getInstance()->getMaxPointerCount());
}

TEST(GestureTraversalTest, doesNotRequireEveryFrameToBeConsumed) {
    EXPECT_FALSE(GestureTraversal::getInstance()->needsToTraverseAllUserInput());
}

TEST(GestureTraversalTest, keepsEighteenTerminals)
TEST(GestureTraversalTest, spatialDistanceComesFromTheGestureParams)
TEST(GestureTraversalTest, cacheSizeComesFromTheGestureParams)
TEST(GestureTraversalTest, aLowLocaleWeightShrinksTheCache)
// getMaxCacheSize(inputSize, weightForLocale = 0.1f) < getMaxCacheSize(inputSize, 1.0f)
```

If `gesture_traversal.cpp` will not compile on the host because `dic_traverse_session.h` wants
`jni.h`, put these six methods' bodies in the header as inline functions returning
`GestureScoringParams` values, and compile only the header into the test. Do not add a JNI include
path to the host build to make this work.

- [ ] **Step 2: Run them and watch them fail**

Run: `./build/host-gtest/gesture_host_tests --gtest_filter=GestureTraversalTest.*`
Expected: FAIL — the stub returns `MAX_POINTER_COUNT`, `true`, and zeros.

- [ ] **Step 3: Implement the table**

`getProximityType` delegates to `traverseSession->getProximityTypeG(dicNode, childCodePoint)`.
Error correction, omission, look-ahead, both space-terminal methods and depth-level caching are all
false, per the spec's reasons.

- [ ] **Step 4: Implement `shouldNodeLevelCache`, and write down the predicate**

This is what lets `isContinuousSuggestionPossible` continue a beam at the next sampled batch instead
of restarting at the root — goal 4's "decode during the gesture". The predicate is a builder
decision (spec, What is left to the builder) and **must be false once the stroke is final**.

Review Focus 4 lives here: a beam continued across a layout switch would score old key indices
against a new grid. `DicTraverseSession::init` is handed the `ProximityInfo` on every call, so the
predicate must not allow continuation when the proximity info is not the one the cached nodes were
built against. Say in a comment how that is detected, or make the predicate conservative enough that
it cannot happen, and say that instead.

- [ ] **Step 5: Run them and watch them pass**

Run: `./build/host-gtest/gesture_host_tests --gtest_filter=GestureTraversalTest.*`
Expected: all PASS.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/jni/src/suggest/policyimpl/gesture app/src/main/jni/tests app/src/main/jni/host
git commit -m "feat(gesture): the traversal, and the switch that turns the geometric path on"
```

---

### Task 5: `GestureWeighting`

**Files:**
- Modify: `app/src/main/jni/src/suggest/policyimpl/gesture/gesture_weighting.h` / `.cpp`
- Test: `app/src/main/jni/tests/suggest/policyimpl/gesture/gesture_weighting_test.cpp`

**Interfaces:**
- Consumes: `GestureAlignment::alignLetter` (Task 2), `GestureScoringParams` (Task 1).
- Produces: the stub from Task 3, filled in, plus two free functions in `gesture_weighting.h` so the
  arithmetic is host-testable:
  `float terminalCostForUnconsumedFrames(const int lastAlignedFrame, const int sampledInputSize)`
  and `float completionCost(const int charsBeyondStroke)`.

- [ ] **Step 1: Write the failing tests for the pure parts**

`getMatchedCost` takes a session, so it is not host-testable; the arithmetic it wraps is. Extract the
two costs that are functions of numbers alone into free functions in the header and test those:

```cpp
TEST(GestureWeightingTest, unconsumedFramesCostMoreTheMoreAreLeft)
// terminalCostForUnconsumedFrames(lastAligned = 5, sampledInputSize = 8) <
// terminalCostForUnconsumedFrames(lastAligned = 5, sampledInputSize = 30)   (Review Focus 3)

TEST(GestureWeightingTest, aWordThatEndsWithTheStrokeCostsNothingExtra)
// terminalCostForUnconsumedFrames(lastAligned = 7, sampledInputSize = 8) == 0.0f

TEST(GestureWeightingTest, completionCostsPerCharacterBeyondTheStroke)
// completionCost(charsBeyond = 3) == 3 * COST_COMPLETION_PER_CHAR, and is > completionCost(1)
//   (Review Focus 3, the other direction)
```

- [ ] **Step 2: Run them and watch them fail**

Run: `./build/host-gtest/gesture_host_tests --gtest_filter=GestureWeightingTest.*`
Expected: build failure — the free functions do not exist.

- [ ] **Step 3: Implement `getMatchedCost` as the adapter onto the alignment**

Fold with `CharUtils::toBaseLowerCase(dicNode->getNodeCodePoint())`, then
`proximityInfo->getKeyIndexOf(...)`, then `GestureAlignment::alignLetter` with a source that calls
`traverseSession->getProximityInfoState(0)->getProbability(frame, keyIndex)`.

**Two traps, both in the spec, both silent if you get them wrong.**
`getProbability`'s second parameter is a **key index**, even though the header declares it as
`charCode` — the definition names it `keyIndex` and looks it up directly in `mCharProbabilities`.
And `mCharProbabilities[frame][NOT_AN_INDEX]` is the *probability of skipping that frame*, so a
`NOT_AN_INDEX` lookup returns a cheap, plausible number for a letter it knows nothing about. Task 2's
guard is what stops this; do not route around it.

On success fill `inputStateG` — `mInputIndex` with the chosen frame, `mPrevCodePoint` with this
letter, `mTerminalDiffCost`, `mRawLength` — and set `mNeedsToUpdateInputStateG = true`, which is what
makes `Weighting::addCostAndForwardInputIndex` jump the frame index instead of advancing it by one.
When the alignment returns `NOT_AN_INDEX`, return `MAX_VALUE_FOR_WEIGHTING` and leave
`mNeedsToUpdateInputStateG` false.

- [ ] **Step 4: Implement the rest of the table**

`getTerminalSpatialCost`, `getTerminalLanguageCost`, `getCompletionCost`,
`needsToNormalizeCompoundDistance` (true), `getErrorType` (`NOT_AN_ERROR` for `CT_MATCH` and
`CT_TERMINAL`), `isProximityDicNode` (false), and every correction and space cost returning
`MAX_VALUE_FOR_WEIGHTING` — per the spec's `GestureWeighting` table, which gives the reason for each.

- [ ] **Step 5: Run them and watch them pass**

Run: `./build/host-gtest/gesture_host_tests --gtest_filter=GestureWeightingTest.*`
Expected: all PASS.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/jni/src/suggest/policyimpl/gesture app/src/main/jni/tests
git commit -m "feat(gesture): price a letter by aligning it to a frame"
```

---

### Task 6: `GestureScoring`

**Files:**
- Modify: `app/src/main/jni/src/suggest/policyimpl/gesture/gesture_scoring.h` / `.cpp`
- Test: `app/src/main/jni/tests/suggest/policyimpl/gesture/gesture_scoring_test.cpp`

**Interfaces:**
- Consumes: `GestureScoringParams` (Task 1).
- Produces: nothing new; fills in the stub from Task 3.

- [ ] **Step 1: Write the failing tests**

```cpp
TEST(GestureScoringTest, aCloserMatchScoresHigher)
// calculateFinalScore(compoundDistance = 1.0f, inputSize = 8, ...) >
// calculateFinalScore(compoundDistance = 4.0f, inputSize = 8, ...)

TEST(GestureScoringTest, scoresAreComparableAcrossBeamsOfDifferentInputSizes)
// the same compoundDistance at inputSize 6 and 24 lands within a stated tolerance of each other --
// the two locale groups are separate beams merged by score, so an inputSize artefact reorders
// languages

TEST(GestureScoringTest, langModelWeightMatchesTapTyping)
// getAdjustedWeightOfLangModelVsSpatialModel(...) == 1.0f
```

- [ ] **Step 2: Run them and watch them fail**

Run: `./build/host-gtest/gesture_host_tests --gtest_filter=GestureScoringTest.*`
Expected: FAIL — the stub returns 0.

- [ ] **Step 3: Implement the four live methods**

`calculateFinalScore` on typing's shape (`typing_scoring.h`) with gesture constants.
`getAdjustedWeightOfLangModelVsSpatialModel` returns `1.0f`, with a comment that it is the biggest
cross-language lever and is written into a `FloatArray` shared across locale groups.
`getDoubleLetterDemotionDistanceCost` from the node's `DoubleLetterLevel`.
`autoCorrectsToMultiWordSuggestionIfTop` and `sameAsTyped` return false. `getMostProbableString`
writes nothing — the spec explains why it cannot work in v1.

If `gesture_scoring.cpp` will not compile on the host, extract `calculateFinalScore`'s arithmetic
into a free function in the header, as in Task 5.

- [ ] **Step 4: Run them and watch them pass**

Run: `./build/host-gtest/gesture_host_tests`
Expected: the whole suite PASSes.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/jni/src/suggest/policyimpl/gesture app/src/main/jni/tests
git commit -m "feat(gesture): the final score"
```

---

### Task 7: First decode on the phone

The policy is complete but has never produced a word. This task is the first time it does, and the
first chance to find out whether the beam ranks Czech sensibly at all.

**Files:**
- Create: `docs/superpowers/notes/2026-12-12-native-gesture-first-decode.md`
- Modify: whichever constants in `gesture_scoring_params.cpp` the run shows to be wrong (and their
  pinned values in `gesture_scoring_params_test.cpp`)

- [ ] **Step 1: Build, install, select the policy engine**

Run: `./gradlew assembleOptimized`, install by hand.

- [ ] **Step 2: Swipe the checklist and record every outcome**

A Czech word with diacritics; `c-e-s-k-y` and whether `česky` is offered; an English word in a Czech
sentence; a tap; a scribble; a gesture off the edge; a layout switch mid-gesture (Review Focus 4).
For each: what the strip offered, in order.

**This is the implementer walking the list once, not the spec's measurement run 3.** Run 3 is Olda's
own thumb in daily use, and it is his to walk; it decides whether the feature is good, and no number
here substitutes for it.

- [ ] **Step 3: Write the note**

What the policy offers, where it is obviously wrong, and which constant each wrongness points at.
No accuracy claim here — this is a handful of gestures, not a measurement, and the note says so.

- [ ] **Step 4: Fix only what is plainly broken, and re-pin the constants**

A constant three orders of magnitude out, or a cost with the wrong sign, is a bug and gets fixed
here. Anything that needs a comparison to judge waits for Task 8. Update both the value and its test.

- [ ] **Step 5: Run the host suite**

Run: `./build/host-gtest/gesture_host_tests`
Expected: PASS, with any changed constant's pin updated deliberately.

- [ ] **Step 6: Commit**

```bash
git add docs/superpowers/notes app/src/main/jni
git commit -m "docs(gesture): what the policy offered on its first real swipes"
```

---

### Task 8: The measurement that decides this

Goal 3 is a number against engine 2 **over the same gestures in the same run**. The 0.557 / 0.719 on
record is not that number: it came from 850 Czech gestures on the phone with the index capped at
100 000, and engine 2 cannot be re-run on a host set at all (spec, Measurement).

**Files:**
- Create: `app/src/androidTest/java/helium314/keyboard/swipe/GesturePolicyAbTest.kt`
- Create: `docs/superpowers/notes/2026-12-12-native-gesture-measurement.md`

**Interfaces:**
- Consumes: the registered policy, and `SwipeHarness.parse` / `SwipeHarness.run` from
  `app/src/test/java/helium314/keyboard/swipe/harness/`, as `SwipeDecodeOnDeviceTest` already uses
  them.

- [ ] **Step 1: Write the failing A/B test**

Skips cleanly when the fixtures are absent, as the existing on-device tests do, so a bare device
still passes. Fixtures in the app's own files directory: the recorded gestures, and a real
`main_cs.dict`.

```kotlin
@Test fun policyAndKotlinEngineOverTheSameGestures()
// decode every recorded gesture twice -- once through the native policy, once through the Kotlin
// decoder -- against the same main_cs.dict, and report for each engine:
//   top-1, top-3, n, and a 95% interval
// assert only that both engines answered the same number of gestures; the numbers are the output,
// not the assertion

@Test fun latencyPerGestureWithBothLocalesLive()
// p50, p95, max wall-clock from sampled batch to suggestions, with cs and en both loaded, after a
// warm-up run -- ART interprets before it JITs, and the first decodes are several times slower
// assert p95 < 50 ms, the spec's budget

@Test fun aScribbleIsBoundedWork()
// a synthetic 300-frame stroke: it returns, within a stated multiple of the p95 above, and the
// process survives   (Review Focus 5)
```

- [ ] **Step 2: Run it and watch it fail**

Install by hand, then drive the instrumentation directly — **not** via
`connectedDebugNoMinifyAndroidTest`, which would uninstall the keyboard and destroy its data.
Expected: compile failure, then a failing latency assertion or a skip if fixtures are missing.

- [ ] **Step 3: Push the fixtures and implement the test**

Gestures come from `tactus-gesture-data` (outside the repo, and it stays outside). The native side
needs a real `BinaryDictionary` and a `ProximityInfo`, which means building a `Keyboard` in the
instrumented process; `SwipeIndexOnDeviceTest` is the precedent for reading a pushed `.dict`.

- [ ] **Step 4: Run it and record the numbers**

Expected: both engines report top-1, top-3, n and an interval; p95 under 50 ms or a clear statement
of by how much it misses.

- [ ] **Step 5: Write the note**

The table, the sample size, the interval, and the corpus caveat in the first paragraph rather than a
footnote: these are other people's thumbs, biased toward gestures another decoder already accepted,
and the fork's own harness calls that corpus a development signal, not a baseline. Say plainly
whether the policy beats engine 2, and if it does not, say that too.

- [ ] **Step 6: Commit**

```bash
git add app/src/androidTest docs/superpowers/notes
git commit -m "test(gesture): measure the policy against engine 2 over one gesture set"
```

---

## What this plan does not do

- No neural encoder. The alignment function is the seam for one (spec, "the seam for the neural
  branch"), and nothing here constrains it.
- No tuning sweep. Task 7 fixes what is plainly broken; a sweep on a tuning split with held-out
  reporting is its own piece of work, and `androidTest` is where it belongs.
- No multi-word gestures, no missing-accent penalty, no literally-traced-string fallback. All three
  are non-goals in the spec, with reasons.
- Engine 1 is not benchmarked. It is not installed on this phone, and installing it would remove our
  library and the policy with it (spec, Registration). That belongs to the task brief's Phase 1.
