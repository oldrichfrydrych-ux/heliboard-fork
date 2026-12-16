# The unit suite hung, and `forkEvery = 1` is why it no longer does

2026-12-07.

## What happened

`./gradlew testDebugUnitTest` stopped finishing. Not slowly — it stopped. After 24 minutes the
test JVM had 73 seconds of CPU and had written nothing since minute one.

## What the thread dump said

`jstack` on the test JVM found **four** threads named `SDK 36 Main Thread`, each alive for the
whole run, each parked here:

```
at kotlinx.coroutines.BlockingCoroutine.joinBlocking(Builders.kt:98)
at kotlinx.coroutines.BuildersKt.runBlocking(...)
at helium314.keyboard.latin.App.onCreate(App.kt:46)
at android.app.Instrumentation.callApplicationOnCreate(...)
at org.robolectric.android.internal.AndroidTestEnvironment.installAndCreateApplication(...)
```

`App.onCreate` launches six jobs on `Dispatchers.Default` and then blocks on
`runBlocking { jobs.joinAll() }`. Every `DefaultDispatcher-worker-*` in the dump was idle
(`cpu=0.00ms`, parked in `tryPark`), yet the join never returned. Four Robolectric sandboxes had
each stood up their own `App` in the same JVM, and all four were stuck in that same join.

## What it is not

- **Not the settings-UI work.** The `theming` package hangs identically on `fa800387`, the commit
  before any of it. Checked by restoring those six files and re-running.
- **Not the Material 3 1.5.0 bump**, which does drag `kotlinx-coroutines` from 1.8.1 to 1.9.0 —
  the hang predates that bump.
- **Not one bad test class.** Every class in the `theming` package passes on its own in 8–9
  seconds. It is the shared JVM that breaks them.
- **Not `XLinkTest`'s network sockets.** Every run here used `-PskipNetworkTests`.

## The fix

`forkEvery = 1` on the `Test` task in `app/build.gradle.kts`: one JVM per test class, so no two
Robolectric sandboxes ever share an `App`. The `theming` package goes from hanging to 1m49s; the
whole suite runs in **3m23s**.

This treats the symptom. The cause is `runBlocking` in `Application.onCreate` — upstream code,
and reasonable on a real device where there is exactly one `Application` per process. Fixing it
properly would mean giving `App` a seam the tests can use instead of blocking, which is a change
to a shared upstream file and so is work of its own.

> **2026-12-16:** the root cause was found, and it is not the one named below. See
> [2026-12-16-ci-hang-root-cause.md](2026-12-16-ci-hang-root-cause.md).

## The baseline, as of today

`./gradlew testDebugUnitTest -PskipNetworkTests` → **431 tests, 8 failed, 3m23s.**

All eight fail the same way without the settings-UI work:

| test | note |
|---|---|
| `CharacterIteratorTest.firstGraphemeFails` | name says it: a known-failing test upstream keeps |
| `CharacterIteratorTest.lastGraphemeFails` | same |
| `InputLogicTest.insertLetterIntoWordHangulFails` | same |
| `StringUtilsTest.detectEmojiAtStartFails` | same |
| `ParserTest.canLoadKeyboard` | `NoSuchElementException` in `LayoutUtils.getContent` |
| `ParserTest.dvorak has 4 rows` | same |
| `ParserTest.de_DE has extra keys` | same |
| `ParserTest.popup key count does not depend on shift for (for simple layout)` | same |

The four `ParserTest` failures are a layout asset the test cannot find; they reproduce on
`fa800387` too, and nothing here has looked into why yet.
