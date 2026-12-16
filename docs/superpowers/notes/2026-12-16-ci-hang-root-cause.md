# Why CI hung for six hours, and what actually caused it

2026-12-16. Supersedes the conclusion of
[2026-12-07-unit-suite-hang.md](2026-12-07-unit-suite-hang.md), which found the right symptom and
the right workaround but named the wrong cause.

## What was happening

Every `Test build` run since the workflow started passing `-PtestBuildType=runTests` went like
this: Gradle compiles, `:app:testRunTestsUnitTest` starts, about seventy seconds later four lines
appear —

```
Exception: java.lang.NullPointerException thrown from the UncaughtExceptionHandler
    in thread "DefaultDispatcher-worker-1"
    ... worker-2, worker-3, worker-4
```

— and then nothing at all for **five hours and fifty-four minutes**, until GitHub's six-hour job
timeout cancels it and the runner reports `Terminate orphan process: pid (…) (java)` three times.

Run `49579385806` is the one that went the whole distance: started 15:42:15, last output
15:47:51, cancelled 21:42:31.

`forkEvery = 1` did not fix this. It was already in place, and it fixed a different hang.

## The cause

`App.onCreate` builds `CoroutineScope(Dispatchers.Default)`, launches six init jobs, and blocks
on `runBlocking { jobs.joinAll() }`. It then launches a seventh, un-joined job for "uncritical"
work that outlives `onCreate` — and, under Robolectric, outlives the sandbox that created it.

When one of those coroutines throws, the scope has no `CoroutineExceptionHandler`, so the
exception goes to the **worker thread's** `UncaughtExceptionHandler`. Robolectric's handler
belongs to a sandbox that may already be gone, so it throws `NullPointerException` itself — which
is the line in the log — and the worker thread dies.

`Dispatchers.Default` sizes its pool from `availableProcessors`. A GitHub runner has **four**. Four
deaths empty the pool, nothing runs on it again, and every later `App.onCreate` blocks in
`joinAll()` forever. The suite stops dead with no output, because a test worker that never returns
never reports.

## Why it was invisible on the development machine

That machine has **22 cores**. The same NPEs appear there — fifteen distinct workers died in one
run, numbered up to `worker-17` — but the pool keeps replacing them, so the suite finishes in
8 m 32 s and nobody looks at the noise.

## How it was reproduced and confirmed

`-PfourCores` (in `app/build.gradle.kts`) passes `-XX:ActiveProcessorCount=4` to the test JVM.

| run | result |
|---|---|
| suite, normal | 720 tests, 0 failures, 8 m 32 s |
| suite, `-PfourCores`, before the fix | **no output after `worker-4`; killed at 20 minutes** |

A thread dump of the stuck JVM, taken while it hung:

```
"SDK 36 Main Thread" #27 ... cpu=5468.75ms elapsed=584.35s waiting on condition
	at java.util.concurrent.locks.LockSupport.parkNanos(...)
	at kotlinx.coroutines.BlockingCoroutine.joinBlocking(Builders.kt:98)
	at kotlinx.coroutines.BuildersKt.runBlocking(...)
	at helium314.keyboard.latin.App.onCreate(App.kt:46)
```

and **zero** threads named `DefaultDispatcher-worker` anywhere in the dump. The pool was gone and
the join could never return.

## The fix

One line in `App.onCreate`: give the scope a `CoroutineExceptionHandler`. An exception from an
init job is then handled by the coroutine machinery and logged, instead of reaching the thread's
handler and killing the worker.

This is right on a device too, not only under test. Today a throw in any of those seven jobs
permanently kills one of the process's shared `Dispatchers.Default` workers, and nothing wants
that: `launch` + `join` never rethrew the exception in the first place, so the failure was always
meant to be survivable.

The deeper design point from the 2026-12-07 note still stands — `runBlocking` inside
`Application.onCreate` is what turns a dead pool into a hang rather than a slow start — and
`forkEvery = 1` still earns its place. Neither is what made CI sit for six hours.
