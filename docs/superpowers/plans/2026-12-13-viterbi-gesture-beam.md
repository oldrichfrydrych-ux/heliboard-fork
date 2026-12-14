# The beam as the alignment table — implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make a beam node stand for a (prefix, frame) pair, so where each letter sits in the stroke
is decided by the search instead of committed greedily before the following letters are known.

**Architecture:** `alignLetter` stops returning an argmin and starts returning up to `K` ranked
placements. `suggest.cpp`'s match branch emits one child per placement, the ordinal riding in the
`DicNode_InputStateG` that is already passed to `getMatchedCost`. A dominance map drops a node whose
(prefix, input index) twin is already live at lower cost, without which the live node count per
L-letter prefix is `K^L` rather than `K`.

**Tech Stack:** C++11 under `ndk-build` (AOSP LatinIME decoder), gtest on the host, Kotlin
instrumentation on the phone.

**Spec:** [`docs/superpowers/specs/2026-12-13-viterbi-gesture-beam-design.md`](../specs/2026-12-13-viterbi-gesture-beam-design.md)

## Global Constraints

- No `INTERNET` permission. GPL-3.0 notices intact. `applicationId` stays `cz.olda.keyboard`.
- **Upstream native files that may change, and no others:** `suggest.cpp`, `suggest.h`,
  `weighting.h`, `weighting.cpp`, `traversal.h`, `dic_node.h`. Every change there is additive or
  defaulted; **no virtual signature changes**, so `typing_weighting.h` and `typing_traversal.h` stay
  untouched. Anything beyond this list stops and asks.
- **Never run `./gradlew connectedDebugNoMinifyAndroidTest`** — it uninstalls the keyboard in daily
  use. Drive instrumentation by hand with `adb shell am instrument`.
- Install `optimized` on the phone when finished; leave the phone as it was found.
- No constant is tuned on the 850-gesture set. Dials come from geometry or the latency budget.
- Latency figure to defend: **the slowest single beam**, not the harness's sum over dictionaries.
- Every probe is reverted before the task it belongs to is committed.
- **Out of scope, deliberately:** collapsing duplicate words inside the native output, and raising
  `MAX_RESULTS` above 18. Both reach the Java constant and the JNI output arrays, the design leaves
  them unsettled, and a builder who finds them necessary stops and asks rather than deciding.

## Review Focus

Five input classes the spec implies and no task's happy path exercises; each gets its test in the
task that owns the code.

1. **A one-frame stroke** (a tap routed here; `maxCacheSize` already special-cases `inputSize <= 1`)
   with `K > 1` — must yield at most one candidate and read no frame out of bounds. Task 3.
2. **A letter that is not a key on this layout** (`NOT_AN_INDEX`) with `K > 1` — zero candidates, and
   the probability source never consulted. Task 3.
3. **Fewer reachable frames in the window than `K`** — return what exists; never pad with a
   placement that was not found. Task 3.
4. **Two candidates at exactly equal cost** — the order must be deterministic, or the beam's output
   varies between builds for reasons no measurement can attribute. Task 3.
5. **Every candidate unreachable** — the fan-out must push no node at all, rather than one carrying
   `MAX_VALUE_FOR_WEIGHTING` that normalisation then divides into something that outranks a real
   node. Task 5.

---

### Task 1: Probe whether the comparison rule rewards overshoot

The design requires this before the build: `addDistance` divides by the post-jump frame index, so a
later placement divides by a larger number. If that is load-bearing, the fan-out cannot prefer a
conservative placement however its candidates are generated.

**Files:**
- Modify (probe, reverted): `app/src/main/jni/src/suggest/policyimpl/gesture/gesture_weighting.h`
- Modify: `docs/superpowers/notes/2026-12-13-native-gesture-recall.md`

**Interfaces:**
- Consumes: nothing.
- Produces: a recorded answer to "does unnormalised comparison change recall", which Task 7 reads
  when it argues for or against asking Olda for a divisor change in `dic_node_state_scoring.h`.

- [ ] **Step 1: Record the phone's starting state**

Run: `adb shell settings get secure default_input_method; adb shell run-as cz.olda.keyboard.debug pwd; adb shell pm list packages | grep -c keyboard.debug.test`
Expected: Tactus is the IME, `run-as` refuses (`not debuggable`), test APK count 0.

- [ ] **Step 2: Flip `needsToNormalizeCompoundDistance()` to return false**

In `gesture_weighting.h`, with a `// PROBE ... revert` comment on the line.

- [ ] **Step 3: Build, install, push the fixture, run the recall measurement**

Run: `./gradlew assembleDebugNoMinify assembleDebugNoMinifyAndroidTest`, install both APKs, copy
`gestures.json` and `index.bin` from
`C:/Users/Oldas/AndroidStudioProjects/tactus-gesture-data/2026-11-29-swipe-decoder/device-cs/` into
`files/swipe` via `/data/local/tmp/swipe`, delete any stale `ab-report.txt`, then
`adb shell am instrument -w -e class 'helium314.keyboard.swipe.GesturePolicyAbTest#howDeepTheAnswerSitsWhenItComesBackAtAll' cz.olda.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner`
Expected: `OK (1 test)`, and a report whose per-length table can be compared against the baseline
0.895 / 0.718 / 0.655 / 0.622 / **0.434**.

- [ ] **Step 4: Revert the probe and prove the revert**

Run: `git checkout -- app/src/main/jni/src/suggest/policyimpl/gesture/gesture_weighting.h && git status --porcelain`
Expected: empty.

- [ ] **Step 5: Write the result into the recall note and commit**

A section stating the figures, the interval, and what it licenses. If recall moved past its
interval, say plainly that a divisor change is wanted and that it needs Olda, because
`addDistance` is outside the approved envelope.

```bash
git add docs/superpowers/notes/2026-12-13-native-gesture-recall.md
git commit -m "test(gesture): probe whether normalisation rewards overshoot"
```

---

### Task 2: Make latency measurable

Nothing downstream can claim a latency figure until this exists. Today the instrumentation runs on
`debugNoMinify`, which AGP builds with `NDK_DEBUG=1` at `-O0` because `isDebuggable` is true.

**Files:**
- Modify: `app/build.gradle.kts`
- Modify: `app/src/androidTest/java/helium314/keyboard/swipe/GesturePolicyAbTest.kt`
- Modify: `app/src/androidTest/java/helium314/keyboard/swipe/NativeGesturePolicyRunner.kt`

**Interfaces:**
- Consumes: nothing.
- Produces: an instrumentation run on an `-O2` build; a report line giving **per-dictionary** decode
  times (p50 and p95) rather than a per-gesture sum; a baseline p95 at `K = 1` that Tasks 5–7 compare
  against.

- [ ] **Step 1: Write the failing test**

In `GesturePolicyAbTest`, `@Test fun theLibraryUnderTestWasBuiltOptimised()` asserting
`BuildConfig.DEBUG` is false, so a latency run on a `-O0` build fails loudly instead of reporting a
meaningless number.

- [ ] **Step 2: Run it on the current setup to watch it fail**

Run: `adb shell am instrument -w -e class 'helium314.keyboard.swipe.GesturePolicyAbTest#theLibraryUnderTestWasBuiltOptimised' cz.olda.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner`
Expected: FAIL — `debugNoMinify` is debuggable.

- [ ] **Step 3: Give the instrumentation a non-debuggable, unminified, signed host**

Prefer a signing config on `runTests`; fall back to a new build type only if that breaks the skips.
The constraint the choice must satisfy: existing tests skip themselves on
`BuildConfig.BUILD_TYPE == "runTests"`, so reusing that name silently disables them. State the
choice and why in the commit message.

- [ ] **Step 4: Make the fixture reachable without `run-as`**

Read it from the app's external files directory, which `adb push` can write and a non-debuggable
build can read; keep the existing `files/swipe` path working so earlier measurements stay
reproducible.

- [ ] **Step 5: Report per-dictionary timings**

In `NativeGesturePolicyRunner.decode`, time each `dictionary.getSuggestions` call separately; in the
report, print p50 and p95 per dictionary and name the slowest. Do not print a per-gesture sum.

- [ ] **Step 6: Run both tests to verify they pass**

Expected: `theLibraryUnderTestWasBuiltOptimised` passes, and the recall figures are unchanged from
the baseline per-length table — an optimisation level must not move accuracy.

- [ ] **Step 7: Commit**

```bash
git add app/build.gradle.kts app/src/androidTest/java/helium314/keyboard/swipe/
git commit -m "test(gesture): measure latency on a build where it means something"
```

---

### Task 3: `alignLetterCandidates`

**Files:**
- Modify: `app/src/main/jni/src/suggest/policyimpl/gesture/gesture_alignment.h`
- Modify: `app/src/main/jni/src/suggest/policyimpl/gesture/gesture_scoring_params.{h,cpp}`
- Test: `app/src/main/jni/tests/suggest/policyimpl/gesture/gesture_alignment_test.cpp`

**Interfaces:**
- Consumes: the existing `GestureAlignment::Alignment { int frame; float cost; float
  terminalDiffCost; }` and `terminalCostForUnconsumedFrames`.
- Produces:
  `static int GestureAlignment::alignLetterCandidates(const ProbabilitySource &probabilityAt, const int sampledInputSize, const int fromFrame, const int keyIndex, Alignment *out, const int maxCandidates)`
  — fills `out[0..n)` in increasing cost order and returns `n`, `0 <= n <= maxCandidates`. Also
  `GestureScoringParams::MAX_ALIGNMENT_CANDIDATES` (an `int`). `alignLetter` stays, implemented as
  the `maxCandidates == 1` call, so every existing caller and test is unchanged.

- [ ] **Step 1: Write the failing tests**

In `gesture_alignment_test.cpp`, using the existing `TableSource` / `strokeWithSkipCost` /
`NeverCalledSource` helpers:

```cpp
TEST(GestureAlignmentTest, oneCandidateIsTheOldAnswer)          // n==1, out[0] == alignLetter(...)
TEST(GestureAlignmentTest, candidatesComeBackCheapestFirst)     // out[i].cost <= out[i+1].cost
TEST(GestureAlignmentTest, candidatesSitAtDistinctFrames)       // no two out[i].frame are equal
TEST(GestureAlignmentTest, aTapYieldsAtMostOneCandidate)        // sampledInputSize 1, K 4 -> n <= 1
TEST(GestureAlignmentTest, aLetterOffTheLayoutYieldsNone)       // NOT_AN_INDEX -> n==0,
                                                                //   NeverCalledSource.called false
TEST(GestureAlignmentTest, fewerReachableFramesThanAskedFor)    // 2 reachable, K 5 -> n==2
TEST(GestureAlignmentTest, equalCostsAreOrderedByFrame)         // ties -> earlier frame first
TEST(GestureAlignmentTest, everyFrameUnreachableYieldsNone)     // n==0
TEST(GestureAlignmentTest, candidatesStayInsideTheWindow)       // queriedFrames max <
                                                                //   fromFrame + ALIGNMENT_LOOKAHEAD_FRAMES
```

The tie test pins Review Focus 4; `aTapYieldsAtMostOneCandidate` pins 1; `aLetterOffTheLayout...`
pins 2; `fewerReachableFramesThanAskedFor` pins 3.

- [ ] **Step 2: Run them to verify they fail**

Run: `bash app/src/main/jni/host/run-tests.sh`
Expected: compile error — `alignLetterCandidates` is not declared.

- [ ] **Step 3: Implement `alignLetterCandidates` and re-express `alignLetter` through it**

Same single forward pass over `[fromFrame, fromFrame + ALIGNMENT_LOOKAHEAD_FRAMES)` accumulating
`skippedSoFar`; instead of keeping one best, keep the cheapest `maxCandidates` seen so far, ties
broken by the earlier frame. `terminalDiffCost` is computed per candidate from its own frame.

- [ ] **Step 4: Add `MAX_ALIGNMENT_CANDIDATES` with its reasoning comment**

Value chosen in Task 7 against measured latency; this step gives it the project's habit of a comment
that says what the number is derived from, and starts it at 1 so this task changes no behaviour.

- [ ] **Step 5: Run the host suite**

Run: `bash app/src/main/jni/host/run-tests.sh`
Expected: all tests pass, count = 47 + the new ones.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/jni/src/suggest/policyimpl/gesture/ app/src/main/jni/tests/
git commit -m "feat(gesture): return ranked placements instead of an argmin"
```

---

### Task 4: Thread the branch ordinal

Plumbing only. At `K = 1` the decoder must behave exactly as before, and the recall measurement is
what proves it.

**Files:**
- Modify: `app/src/main/jni/src/suggest/core/dicnode/dic_node.h` (one field on
  `DicNode_InputStateG`)
- Modify: `app/src/main/jni/src/suggest/core/policy/weighting.{h,cpp}`
- Modify: `app/src/main/jni/src/suggest/policyimpl/gesture/gesture_weighting.cpp`
- Test: `app/src/main/jni/tests/suggest/policyimpl/gesture/gesture_weighting_test.cpp`

**Interfaces:**
- Consumes: `alignLetterCandidates` from Task 3.
- Produces: `DicNode_InputStateG::mBranchIndex` (an `int`, default 0); a defaulted
  `const int branchIndex = 0` final parameter on
  `Weighting::addCostAndForwardInputIndex`, which writes it into the `inputStateG` it already
  builds before calling `getSpatialCost`. **`getMatchedCost`'s virtual signature does not change** —
  it reads `inputStateG->mBranchIndex`.

- [ ] **Step 1: Write the failing test**

`TEST(GestureWeightingTest, theBranchIndexSelectsWhichPlacementIsCharged)` — the same stroke and
letter, `mBranchIndex` 0 and 1, asserting the charged cost and the resulting `mInputIndex` differ
and match `alignLetterCandidates`' first and second entries.

- [ ] **Step 2: Run it to verify it fails**

Run: `bash app/src/main/jni/host/run-tests.sh`
Expected: compile error — `mBranchIndex` does not exist.

- [ ] **Step 3: Add the field, the defaulted parameter, and the read**

`getMatchedCost` asks for `branchIndex + 1` candidates and charges the last one, returning
`MAX_VALUE_FOR_WEIGHTING` when fewer came back than the ordinal asked for.

- [ ] **Step 4: Run the host suite**

Expected: all pass.

- [ ] **Step 5: Prove the phone is unchanged at `K = 1`**

Run the recall measurement as in Task 1 Step 3.
Expected: the per-length table identical to the baseline — 0.895 / 0.718 / 0.655 / 0.622 / 0.434.
A difference here is a plumbing bug, not a result.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/jni/src/
git commit -m "feat(gesture): carry a placement ordinal to the weighting"
```

---

### Task 5: Fan out the match branch

**Files:**
- Modify: `app/src/main/jni/src/suggest/core/suggest.{h,cpp}`
- Modify: `app/src/main/jni/src/suggest/core/policy/traversal.h`
- Modify: `app/src/main/jni/src/suggest/policyimpl/gesture/gesture_traversal.{h,cpp}`
- Test: `app/src/main/jni/tests/suggest/policyimpl/gesture/gesture_traversal_test.cpp`

**Interfaces:**
- Consumes: `DicNode_InputStateG::mBranchIndex` from Task 4.
- Produces: `virtual int Traversal::getMatchBranchCount(const DicTraverseSession *const, const DicNode *const) const { return 1; }` —
  **non-pure, defaulted**, so typing's traversal is untouched; and
  `GestureTraversalDials::matchBranchCount()` returning
  `GestureScoringParams::MAX_ALIGNMENT_CANDIDATES`.

- [ ] **Step 1: Write the failing test**

`TEST(GestureTraversalTest, theMatchBranchCountIsTheCandidateDial)` asserting
`GestureTraversalDials::matchBranchCount() == GestureScoringParams::MAX_ALIGNMENT_CANDIDATES`, in
the style of the existing `terminalCacheSize` test.

- [ ] **Step 2: Run it to verify it fails**

Run: `bash app/src/main/jni/host/run-tests.sh`
Expected: compile error.

- [ ] **Step 3: Add the traversal hook and the fan-out loop**

In `suggest.cpp`'s `MATCH_CHAR` / `PROXIMITY_CHAR` branch, loop `k` from 0 to
`getMatchBranchCount(...) - 1`, copying the child with `initByCopy` as the digraph and omission
paths already do, and calling the match path with `k`. **A branch whose cost comes back
`MAX_VALUE_FOR_WEIGHTING` is not pushed** — that is Review Focus 5. **This plan was wrong about why:**
it claimed `processExpandedDicNode` does not check the cost. It does, at `suggest.cpp:262`, and
`processTerminalDicNode` does at `:231`, both returning early on
`getCompoundDistance() >= MAX_VALUE_FOR_WEIGHTING`. The fan-out therefore adds no guard and relies on
those, which is what its comment says.

- [ ] **Step 4: Run the host suite, then the whole unit suite**

Run: `bash app/src/main/jni/host/run-tests.sh` then
`./gradlew :app:testInstrumentedUnitTest -PskipNetworkTests` (the task name follows `testBuildType`,
which Task 2 moved and Task 5 settled on `instrumented`)
Expected: host all pass; unit suite 8 failures, the known baseline, and no new ones.

- [ ] **Step 5: Measure at `K = 3`, without dominance**

Set `MAX_ALIGNMENT_CANDIDATES` to 3, run the recall measurement and record: the per-length table,
the per-dictionary p95 from Task 2, and **the candidates-returned line** — below 36 means duplicate
alignments are crowding words out of the 18 native terminal slots.

This measurement is expected to disappoint. The design says why: without Task 6 the live node count
per L-letter prefix is up to `K^L`, so width 170 holds few distinct prefixes. Record it anyway — it
is the before half of Task 6's evidence.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/jni/src/ app/src/main/jni/tests/
git commit -m "feat(gesture): emit one child per placement"
```

---

### Task 6: Dominance

**Files:**
- Create: `app/src/main/jni/src/suggest/policyimpl/gesture/gesture_dominance.h`
- Modify: `app/src/main/jni/src/suggest/core/suggest.{h,cpp}`
- Modify: `app/src/main/jni/NativeFileList.mk` (append only, if a `.cpp` is added)
- Test: `app/src/main/jni/tests/suggest/policyimpl/gesture/gesture_dominance_test.cpp`

**Interfaces:**
- Consumes: the fan-out from Task 5.
- Produces: a per-search map keyed on (prefix, input index). The owner is a local in
  `Suggest::getSuggestions`, threaded down the existing expansion call chain — all inside
  `suggest.cpp`/`suggest.h`, which the envelope already allows.

- [ ] **Step 1: Write the failing tests**

```cpp
TEST(GestureDominanceTest, aCostlierTwinIsRefused)        // same key, higher cost -> false
TEST(GestureDominanceTest, aCheaperTwinIsAdmitted)        // same key, lower cost -> true, and the
                                                          //   recorded best drops
TEST(GestureDominanceTest, differentWordsAtOneFrameBothLive)  // the key is not the frame alone
TEST(GestureDominanceTest, differentFramesOfOneWordBothLive)  // nor the word alone
```

The third is the one that matters: a key of input index alone would collapse every word at a frame
into one, which is a silent accuracy bug rather than a crash.

- [ ] **Step 2: Run them to verify they fail**

Run: `bash app/src/main/jni/host/run-tests.sh`
Expected: compile error — the header does not exist.

- [ ] **Step 3: Implement the map and wire it into the fan-out**

Keyed on the node's code points and `getInputIndex(0)`; consulted before a fanned-out node is
pushed. Count refusals so Step 5 can report them.

- [ ] **Step 4: Run the host suite**

Expected: all pass.

- [ ] **Step 5: Measure at `K = 3`, with dominance**

Record the per-length table, the per-dictionary p95, the candidates-returned line and the refusal
count, against Task 5 Step 5's figures. **The 10+ bucket against 0.434 is the number this whole plan
exists to move.**

- [ ] **Step 6: Commit**

```bash
git add app/src/main/jni/src/ app/src/main/jni/tests/ app/src/main/jni/NativeFileList.mk
git commit -m "feat(gesture): drop a node its twin already dominates"
```

---

### Task 7: Choose `K` and the width, and write it down

**Files:**
- Modify: `app/src/main/jni/src/suggest/policyimpl/gesture/gesture_scoring_params.cpp`
- Create: `docs/superpowers/notes/<the day it is written>-viterbi-gesture-beam.md`

**Interfaces:**
- Consumes: every measurement from Tasks 1–6.
- Produces: committed values for `MAX_ALIGNMENT_CANDIDATES` and `MAX_CACHE_DIC_NODE_SIZE`, each with
  a comment saying what it is derived from; and the note that reports the result against the stop
  rule in the design.

- [ ] **Step 1: Sweep width × `K` for latency only**

At least `(170, 1)`, `(170, 3)`, `(512, 3)`, `(170, 5)`, reading the per-dictionary p95. Latency is
measurable on this gesture set; accuracy is not tunable on it.

- [ ] **Step 2: Pick the pair and write its comment**

The argument is latency against the 50 ms p95 of the slowest single beam, plus the geometry argument
for `K` — not the recall these 850 gestures showed at each setting.

- [ ] **Step 3: Run the recall measurement once at the chosen pair**

The reported result, not a search step.

- [ ] **Step 4: Write the note**

Lead with what moved and what did not. Give the per-length table, the before/after of Task 5 against
Task 6, the latency figures, and the duplicate-rate line. Close against the design's stop rule:
which of its four branches this run landed in.

- [ ] **Step 5: Restore the phone and prove it**

Run: `./gradlew assembleOptimized`, uninstall the test APK, install `optimized`, delete
`files/swipe` and `/data/local/tmp/swipe` while `run-as` still works.
Expected: `run-as` refuses, Tactus is still the default IME, test APK count 0.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/jni/src/suggest/policyimpl/gesture/gesture_scoring_params.cpp docs/superpowers/notes/
git commit -m "feat(gesture): set the candidate and width dials, with the measurement behind them"
```

## Closing checks

- [ ] `git status --porcelain -uall` is empty; no probe value survives in any file.
- [ ] `bash app/src/main/jni/host/run-tests.sh` passes.
- [x] `./gradlew :app:testInstrumentedUnitTest -PskipNetworkTests` shows the known 8 failures and
      no new ones. **The task name is not what this plan first wrote.** Task 2 moved `testBuildType`,
      and this AGP creates unit tests only for the `testBuildType`, so the suite moved with it; Task 5
      gave instrumentation a build type of its own, `instrumented`, after `runTests` turned out to
      make its known-failure skips the only unit suite there is. Verified 2026-12-14: 749 tests, the
      documented 8 failures, no skips, identical names under `debugNoMinify`.
- [ ] `git diff main --stat -- app/src/main/jni/src/suggest/core/ app/src/main/jni/src/suggest/policyimpl/typing/`
      names only the six approved upstream files, and no typing file at all.
- [ ] The phone is on `optimized` with Tactus as the default IME.
