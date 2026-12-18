# Archiving the native gesture decoder — design

**Take this fork's own C++ gesture policy out of the build and keep it on a branch**, reverting the
eight upstream files it reaches into, so `suggest/core` matches upstream again and a swipe is
decoded by the Kotlin engine under `AUTO`.

Assignment item 6.1. It is marked **potvrdit**: nothing here is done until Olda says so. This
document exists so that what he is confirming is a measured list rather than a summary of mine.

It retires `2026-12-12-native-gesture-policy-design.md` and
`2026-12-13-viterbi-gesture-beam-design.md`. Both stay in the repository — a design that was tried
and set down is worth more than one that was never written.

## What the numbers say

Over the same 850 labelled gestures and the same two dictionaries, on an `instrumented` build:

| | native C++ policy | Kotlin engine |
|---|---|---|
| top-3 | **0.564** ± 0.033 | **0.824** |

The last iteration (a node becoming a `(prefix, frame)` pair, so the search chooses where each
letter sits) moved top-3 from 0.519 to 0.564 — real, just outside its own interval, and it closed
about **a seventh** of the gap. Dominance, which the design argued was a prerequisite, added +0.004,
inside the interval, and pushed the slowest single beam from 20.5 ms to 22.1 ms p95.

**The note's own verdict is that this is unfinished, not failed**:
*"By the design's own stop rule this is the second branch: an iteration, not an ending."*

I am not going to pretend that reads as "archive it". It is the honest difficulty of this decision,
and it belongs at the top rather than in a footnote:

- **For archiving.** At a seventh of the gap per iteration, six more iterations of the same size
  reach parity, and nothing promises the next one is the same size — the one just measured was
  mostly one of its four pieces. Meanwhile the policy is unreachable in normal use (`AUTO` does not
  route to it, deliberately), it reaches into eight upstream files in `suggest/core`, and the
  monthly `git merge upstream/main` pays for those eight files whether or not anyone is working on
  the decoder.
- **Against archiving.** It works, it decodes off the real `.dict` trie with no 275-second index
  build, and it is the scaffolding a CTC encoder plugs into at one virtual function. Archiving does
  not delete it, but it does mean the next person starts by reading a branch rather than running a
  build.

What tips it, for me: **the cost is paid monthly and the benefit is paid only when someone is
actively working on it.** That asymmetry is the argument, not the accuracy gap.

## What exists today, measured

### Fork-only, removed outright

Eleven files in `app/src/main/jni/src/suggest/policyimpl/gesture/` that upstream `10638635` does not
have at all:

`gesture_alignment.h`, `gesture_dominance.h`, `gesture_scoring.cpp/.h`,
`gesture_scoring_params.cpp/.h`, `gesture_suggest_policy.h`, `gesture_traversal.cpp/.h`,
`gesture_weighting.cpp/.h`

Six C++ test files in `app/src/main/jni/tests/suggest/policyimpl/gesture/`:
`gesture_alignment_test.cpp`, `gesture_dominance_test.cpp`, `gesture_scoring_params_test.cpp`,
`gesture_scoring_test.cpp`, `gesture_traversal_test.cpp`, `gesture_weighting_test.cpp`

> **These six have a gtest build of their own**, which is why they are in no `.mk` file:
> `app/src/main/jni/host/CMakeLists.txt` names all six, builds them for the **device** against the
> NDK's googletest, and `host/run-tests.sh` pushes the binary and runs it over `adb`.
> `LATIN_IME_CORE_TEST_FILES` is an explicit list and byte-identical to upstream, as are
> `HostUnitTests.mk` and `TargetUnitTests.mk` — but that says nothing about these tests, because
> they never went through that path.
>
> I had this backwards in the first version of this document and called it a finding. It was not;
> `jni/host/` is a whole fork-new directory I had not looked in. It changes the work: the three
> files in `app/src/main/jni/host/` (`CMakeLists.txt`, `README.md`, `run-tests.sh`) are fork-new and
> go with the archive, and the tests being removed are live ones, not dead weight.

Two Kotlin files in `app/src/androidTest/java/helium314/keyboard/swipe/`:
`GesturePolicyAbTest.kt` (590 lines) and `NativeGesturePolicyRunner.kt` (171 lines) — the
measurement harness that produced every figure above.

The three files in `app/src/main/jni/host/` — the gtest build that exists only for those six tests.

`SwipeDecodeOnDeviceTest.kt` and `SwipeIndexOnDeviceTest.kt` **stay**: neither mentions `POLICY`.

### Reverted to upstream `10638635`

| file | diff |
|---|---|
| `suggest/core/dicnode/dic_node.h` | +6 / −1 |
| `suggest/core/layout/proximity_info_state.cpp` | +61 / −7 |
| `suggest/core/layout/proximity_info_state.h` | +38 / −2 |
| `suggest/core/policy/traversal.h` | +12 / −0 |
| `suggest/core/policy/weighting.cpp` | +2 / −1 |
| `suggest/core/policy/weighting.h` | +6 / −1 |
| `suggest/core/suggest.cpp` | +45 / −6 |
| `suggest/core/suggest.h` | +6 / −2 |
| **`suggest/core` total** | **+176 / −20** |
| `suggest/policyimpl/gesture/gesture_suggest_policy_factory.h` | +8 / −1 |
| `jni/Android.mk` | +7 / −0 |
| `jni/NativeFileList.mk` | +5 / −0 |

`gesture_suggest_policy_factory.cpp` is **already byte-identical to upstream** and needs no revert,
though the assignment lists the pair. Worth saying out loud so nobody reverts a file that has no
diff and reports it as work.

`Android.mk`'s seven lines are the unconditional `-llog`, which exists because `AKLOGI` is the only
evidence that a gesture ever reached the C++. Reverting it is right once nothing is there to log.

### Settings

- `swipe/SwipeEngineChoice.kt` — the `POLICY("policy")` entry (line 39) and its branches in
  `builtInAnswers` (line 49) and `nativeMayBeCalled` (line 69).
- `settings/screens/GestureTypingScreen.kt:97–99` — the menu entry.
- `res/values/strings.xml:195–196` — `swipe_engine_policy` and `swipe_engine_policy_unavailable`.

## What stays, and why

**`nativeMayBeCalled` stays.** The assignment insists on it, and checking why shows the insistence
is right for a reason that has nothing to do with `POLICY`:

```kotlin
fun nativeMayBeCalled(policyPresent: Boolean, libraryPresent: Boolean): Boolean = when (this) {
    AUTO -> libraryPresent
    NATIVE -> libraryPresent
    BUILT_IN -> false
    POLICY -> policyPresent && !libraryPresent   // ← only this branch goes
}
```

`AUTO` and `NATIVE` still ask it about the **sideloaded** `libjni_latinimegoogle.so`. The guard is
not POLICY scaffolding that survives out of caution; it answers a question that outlives POLICY
entirely. `Suggest.kt:310` keeps calling it.

`policyPresent` becomes an argument nobody varies. I would **keep the parameter** rather than tidy
it away: it is one word, and removing it is the kind of cleanup that makes the archive branch
harder to bring back for no gain today.

## What needs a test

**Reading a stored `policy` as `AUTO` needs no new code.** `SwipeEngineChoice.from` already does it:

```kotlin
fun from(value: String?): SwipeEngineChoice =
    entries.firstOrNull { it.stored == value } ?: AUTO
```

Once `POLICY` leaves the enum, a stored `"policy"` stops matching and falls to `AUTO` by the path
that already handles a preference written by a newer build. So this item is **a test, not an
implementation** — and it needs one precisely because the behaviour is incidental: nothing in the
code says "a phone that had POLICY selected must not lose gesture typing", and the next person to
touch `from` would not know they must not break it.

Three tests, red before the removal:

1. A stored `"policy"` reads as `AUTO` — the upgrade path for a phone that had it selected.
2. `AUTO.nativeMayBeCalled` still tracks `libraryPresent`, both ways.
3. `Suggest.kt`'s call still reaches the native path when the library is loaded.

`SwipeEngineChoiceTest.kt` (140 lines) mentions `POLICY` seven times; those tests are **reworked,
not deleted**, since what they pin down about `AUTO` and `NATIVE` is unaffected.

## What this does to `feat/gesture-omission`

The assignment says not to touch that branch and to report on it, so: **archiving strands it.**

Every file it changes is one the archive removes or reverts — `gesture_omission.h` (new),
`gesture_scoring_params.cpp/.h`, `gesture_traversal.cpp`, `gesture_weighting.cpp/.h`,
`gesture_omission_test.cpp` and `host/CMakeLists.txt`. After this lands it can only ever be merged
into the archive branch, not into main, and a later `git merge main` into it would try to delete the
very files it is built on.

Nothing to do about that, and I am **not** deleting the branch. But it is a consequence worth
knowing before rather than after: its own note already records CT_OMISSION as *six times over the
latency budget*, so the branch was unlikely to land as it stands. The archive makes that permanent
rather than merely likely.

## Done when

- `git diff 10638635 -- app/src/main/jni/src/suggest/core/` is **empty**.
- The unit suite is in the same state as the branch this starts from, zero failures. That count
  depends on what has merged by then (732 tests once phases 4 and 5 are in, fewer before), so it is
  measured at the start and compared, not written down here as a constant.
- An archive branch exists, pushed, cut from main as it stands.
- Swipe typing works on the phone under `AUTO`, checked by hand.

## Answered

Archive, confirmed by Olda on 2026-12-18. The branch is `archive/native-gesture-policy`, cut from
main before anything is removed, pushed to `origin` and never merged. The two retired design
documents stay where they are.
