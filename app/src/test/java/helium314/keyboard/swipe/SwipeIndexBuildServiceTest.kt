// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The two things about the build service that can be tested without a device.
 *
 * Everything else about it — whether Android lets an IME start a foreground service at all, whether
 * the notification is visible, whether the walk survives — is a platform question, and the only
 * honest answer to those comes from `adb`. See
 * `docs/superpowers/notes/2026-11-30-swipe-service-spike.md`.
 *
 * Neither test mocks `Context`. A unit test here has no Android framework, so
 * `Intent(context, Service::class.java)` throws "not mocked" before any start call is reached — a
 * test built that way would pass because the mocking failed, not because the code caught what the
 * platform throws.
 */
class SwipeIndexBuildServiceTest {

    /**
     * An IME that crashes takes the keyboard with it. From API 34 `startForegroundService` throws
     * `ForegroundServiceStartNotAllowedException` when the app is not in a state allowed to start
     * one, and this is called from `onWindowShown` — on the main thread, every time the keyboard
     * appears.
     */
    @Test fun requestingABuildNeverThrowsWhenThePlatformRefuses() {
        var attempted = false
        SwipeIndexBuildService.requestBuild {
            attempted = true
            throw IllegalStateException("not allowed to start a foreground service")
        }
        assertTrue(attempted, "the start was never attempted, so nothing was proven")
    }

    /**
     * And it says so, because the caller falls back to building on its own thread when the ask did
     * not land. Without that, a device which refuses foreground services gets no vocabulary at all
     * — worse than the daemon thread this replaced, not better.
     */
    @Test fun aRefusedAskIsReportedSoTheCallerCanFallBack() {
        assertFalse(SwipeIndexBuildService.requestBuild { throw IllegalStateException("no") })
        assertTrue(SwipeIndexBuildService.requestBuild { })
    }

    /** `onWindowShown` fires on every keyboard appearance — dozens of times an hour. One build. */
    @Test fun theBuildIsAskedForOnceHoweverOftenTheKeyboardAppears() {
        val once = Once()
        var asked = 0
        repeat(20) { once.run { asked++ } }
        assertEquals(1, asked, "a build was asked for more than once")
    }

    /**
     * `onStartCommand` reports the spike's answer through [SwipeLog], and nothing above it catches.
     * The keyboard's own logger delegates to `android.util.Log`, which throws off a device — which
     * is where this test runs.
     */
    @Test fun reportingSuccessDoesNotThrowWhereThereIsNoAndroidLog() {
        SwipeLog.info("SwipeIndexBuildServiceTest", "running in the foreground")
    }

    /** A failure inside the action must not latch it open for a retry that never comes. */
    @Test fun anActionThatThrowsStillCountsAsHavingHappened() {
        val once = Once()
        var asked = 0
        runCatching { once.run { asked++; throw IllegalStateException("refused") } }
        once.run { asked++ }
        assertEquals(1, asked, "the latch reopened after a failure")
    }

    // ------- what a start does -------

    /**
     * `startForegroundService` creates an obligation: the service must enter the foreground within
     * a few seconds or the platform throws into the app's main thread and kills the process.
     * **Catching the refusal from `startForeground` does not discharge that obligation** — only
     * stopping the service does. Building unprotected while the obligation stands means the
     * keyboard vanishes from under the user's finger a few seconds later, and because the latch is
     * per process, it repeats on every appearance: a crash loop.
     */
    @Test fun aRefusedForegroundStartStopsTheServiceBeforeBuilding() {
        assertEquals(
            SwipeIndexBuildService.Start.BUILD_AFTER_STOPPING,
            SwipeIndexBuildService.startFor(foreground = false, alreadyBuilding = false),
        )
    }

    /**
     * And a start that arrives while a walk is in flight must leave the service alone. `stopSelf()`
     * stops it unconditionally, which would destroy the notification and the foreground status
     * while the walk carried on for minutes in a process Android may now kill — the exact thing
     * this service exists to prevent. Routine trigger: `refresh()` is unlatched, so importing a
     * second dictionary 40 seconds into the first build sends one.
     */
    @Test fun aStartWhileABuildIsRunningLeavesTheServiceAlone() {
        assertEquals(
            SwipeIndexBuildService.Start.LET_THE_RUNNING_BUILD_FINISH,
            SwipeIndexBuildService.startFor(foreground = true, alreadyBuilding = true),
        )
        assertEquals(
            SwipeIndexBuildService.Start.LET_THE_RUNNING_BUILD_FINISH,
            SwipeIndexBuildService.startFor(foreground = false, alreadyBuilding = true),
        )
    }

    @Test fun aForegroundStartJustBuilds() {
        assertEquals(
            SwipeIndexBuildService.Start.BUILD,
            SwipeIndexBuildService.startFor(foreground = true, alreadyBuilding = false),
        )
    }

    // ------- what the service runs, and what starting the keyboard runs -------

    private class CountingDictionaries(
        var files: List<File>,
        private val beforeEachWalk: () -> Unit = {},
    ) : DictionarySource {
        val walks = AtomicInteger(0)
        override fun files(): List<File> = files
        override fun wordsFrom(file: File): SourceWords {
            beforeEachWalk()
            walks.incrementAndGet()
            return SourceWords("cs", listOf(file.nameWithoutExtension to 100))
        }
    }

    private val now = Executor { it.run() }

    private fun dict(name: String): File =
        File.createTempFile(name, ".dict").apply { deleteOnExit(); writeText(name) }

    private fun cache(): File =
        File.createTempFile("swipe-index", ".bin").apply { delete(); deleteOnExit() }

    /**
     * The reason this task exists. `SwipeTyping.start()` used to call `refresh()`, which began the
     * 275-second walk on a daemon thread at `onCreate` — before `onWindowShown`, so by the time the
     * service could ask for the work, the unprotected walk already owned it and the service would
     * find nothing to do. Starting must load a cached index and nothing more.
     */
    @Test fun startingTheKeyboardLoadsTheCacheAndNeverWalks() {
        val source = CountingDictionaries(listOf(dict("main_cs")))
        val service = SwipeIndexService(source, cache(), now)
        service.loadCached()
        assertEquals(0, source.walks.get(), "starting the keyboard walked a dictionary")
        assertNull(service.index())
    }

    @Test fun aCachedIndexIsLoadedWithoutWalking() {
        val source = CountingDictionaries(listOf(dict("main_cs")))
        val cacheFile = cache()
        SwipeIndexService(source, cacheFile, now).buildBlocking()
        val walksAfterBuild = source.walks.get()

        val restarted = SwipeIndexService(source, cacheFile, now)
        restarted.loadCached()
        assertNotNull(restarted.index(), "the cache was not loaded")
        assertEquals(walksAfterBuild, source.walks.get(), "a cached index was walked again")
    }

    @Test fun aBuildWithNothingToDoReportsSoSoTheServiceCanStop() {
        val service = SwipeIndexService(CountingDictionaries(emptyList()), cache(), now)
        assertFalse(service.buildBlocking())
    }

    @Test fun aBuildWithWorkReportsThatItDidIt() {
        val service = SwipeIndexService(CountingDictionaries(listOf(dict("main_cs"))), cache(), now)
        assertTrue(service.buildBlocking())
    }

    @Test fun anIndexAlreadyBuiltIsNotWalkedAgain() {
        val source = CountingDictionaries(listOf(dict("main_cs")))
        val service = SwipeIndexService(source, cache(), now)
        service.buildBlocking()
        assertFalse(service.buildBlocking(), "a second build claimed to have work")
        assertEquals(1, source.walks.get())
    }

    /**
     * The design's anti-goal: two walks at once. The service and the existing executor are two
     * entry points to one 275-second job over a hundred thousand words, and running both would
     * double the memory and the time for no gain.
     */
    @Test fun aSecondBuildWhileOneIsRunningDoesNotWalkAgain() {
        val walkStarted = CountDownLatch(1)
        val releaseWalk = CountDownLatch(1)
        val source = CountingDictionaries(listOf(dict("main_cs"))) {
            walkStarted.countDown()
            releaseWalk.await(5, TimeUnit.SECONDS)
        }
        val service = SwipeIndexService(source, cache(), now)

        val first = Thread { service.buildBlocking() }.apply { start() }
        assertTrue(walkStarted.await(5, TimeUnit.SECONDS), "the first walk never started")
        val second = service.buildBlocking()
        releaseWalk.countDown()
        first.join(5_000)

        assertFalse(second, "a second walk ran while the first was still going")
        assertEquals(1, source.walks.get())
    }
}
