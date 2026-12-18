| `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests` | same as main, which is **not** zero: 716 tests, **4** failures |# Archiving the native gesture decoder — plan

Carries out `specs/2026-12-18-native-decoder-archive-design.md`, confirmed by Olda on 2026-12-18.

The archive branch `archive/native-gesture-policy` was cut from main at `617fae8c` and pushed
**before any of the steps below**, carrying all 13 files in `suggest/policyimpl/gesture/` and all 3
in `jni/host/`. Nothing here is recoverable only from history.

## Order, and why this order

1. **The test first.** `SwipeEngineChoiceTest` gains the one case the design calls incidental: a
   stored `"policy"` reads as `AUTO`. It is **red now**, because `POLICY` is still in the enum and
   `from("policy")` returns it. That is the whole point — it goes green by the removal, so it
   records that the removal must not cost a phone its gesture typing.
2. **Kotlin before C++.** Take `POLICY` out of the enum, the settings screen and the strings. The
   build still compiles with the C++ present and unreferenced, so a failure here is a Kotlin
   failure and nothing else.
3. **Remove the fork-only files** — 11 sources, 6 tests, `jni/host/` (3), and the two androidTest
   files.
4. **Revert the shared files to upstream `10638635`** — the eight in `suggest/core`,
   `gesture_suggest_policy_factory.h`, `Android.mk`, `NativeFileList.mk`. Last, because until the
   references above are gone a revert here does not compile.

Steps 2–4 could be one commit. They are four, so that a bisect lands on which kind of thing broke.

## What is checked, and how

| | |
|---|---|
| `git diff 10638635 -- app/src/main/jni/src/suggest/core/` | must print **nothing** |
| `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests` | same count as the branch start, zero failures |
| `./gradlew assembleOptimized` | must build — the C++ still has to compile without the policy |
| swipe typing under `AUTO`, on the phone | by hand, and **only Olda can do this** |

The unit suite does not compile the C++ at all, so a green suite says nothing about whether the
revert left `suggest/core` in a buildable state. `assembleOptimized` is the step that does, and it
is not optional here.

## What is deliberately not done

- `policyPresent` stays as a parameter of `nativeMayBeCalled`, now never varied. Removing it is a
  tidy-up that makes the archive branch harder to bring back and buys nothing today.
- `feat/gesture-omission` is left alone. The design records that this strands it.
- The two retired design documents stay where they are.

## What the suite actually said

**716 tests, 4 failures — and that is main's own baseline, not this work.** All four are in
`ParserTest` (`canLoadKeyboard`, `dvorak has 4 rows`, `de_DE has extra keys`, `popup key count does
not depend on shift`), and main still carries the bug behind them:

```kotlin
val LayoutType.folder get() = "layouts${File.separator}${name.lowercase()}"
```

On Windows that asks `AssetManager` for `layouts\main`, which answers an empty array. The fix is
PR #28, unmerged. Measured rather than assumed: `ParserTest` on main alone is 46 tests, 4 failures —
the same four.

This plan originally said "zero failures", which was written from the phase 4/5 branches and is
wrong for anything based on main. Corrected rather than quietly met.
