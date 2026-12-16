// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe

import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The scorer's rewrite, held to two promises: the same answers, and almost no garbage.
 *
 * On the phone, scoring was **77 % of the median decode and 80 % of the p95** at 66 µs per word.
 * That was never algorithmic. Each candidate built a fresh 64-point ideal path, then `shapeScore`
 * normalised *both* paths into `List<Pair<Float, Float>>` — boxing every coordinate, and redoing
 * the gesture's own normalisation for every word in the index. Roughly five hundred allocations per
 * candidate, a quarter of a million per decode, all of it charged to ART.
 *
 * Rewriting that is only safe if the answers do not move, so the expected scores below were
 * **captured from the implementation before the rewrite** and are asserted to 1e-4. They are
 * opaque on purpose: their job is to be the old code's verdict, not to be readable. The properties
 * those numbers embody — the right word scores best, shape ignores translation and scale, location
 * falls as the path misses — stay pinned by `SwipeScorerTest`, which is where behaviour is argued.
 */
class SwipeScorerGoldenTest {
    /** h e y o l in a row, ten wide. */
    private val map = KeyMap(listOf(
        KeyRect(0, 0, 10, 10) to listOf("h"),
        KeyRect(10, 0, 10, 10) to listOf("e"),
        KeyRect(20, 0, 10, 10) to listOf("y"),
        KeyRect(30, 0, 10, 10) to listOf("o"),
        KeyRect(40, 0, 10, 10) to listOf("l"),
    ))
    /** The weights the goldens below were captured at, named rather than defaulted. `ScoreWeights`
     *  has since been swept and its defaults moved; these numbers are the pre-rewrite code's
     *  verdict at the weights of the day, so following the defaults would quietly retire the only
     *  protection the allocation rewrite has. */
    private val weights = ScoreWeights(location = 1f, shape = 1f, prior = 0.3f)

    /** Pre-rewrite scores: the path's word, the scored word, the score. */
    private val golden = listOf(
        Triple("hey", "hey", 0.9217391f),
        Triple("hey", "hello", 0.5958138f),
        Triple("hey", "he", 0.77681166f),
        Triple("hey", "hoyelleyho", 0.44563252f),
        Triple("hello", "hey", 0.5958138f),
        Triple("hello", "hello", 0.9217391f),
        Triple("hello", "he", 0.5617126f),
        Triple("hello", "hoyelleyho", 0.43082118f),
        Triple("he", "hey", 0.77681166f),
        Triple("he", "hello", 0.5617126f),
        Triple("he", "he", 0.9217391f),
        Triple("he", "hoyelleyho", 0.42508054f),
        Triple("hoyelleyho", "hey", 0.44563252f),
        Triple("hoyelleyho", "hello", 0.43082118f),
        Triple("hoyelleyho", "he", 0.42508054f),
        Triple("hoyelleyho", "hoyelleyho", 0.9217391f),
    )

    @Test fun everyScoreIsWhatItWasBeforeTheRewrite() {
        for ((pathWord, word, expected) in golden) {
            val path = SwipeScorer.idealPath(pathWord, map)!!
            val actual = SwipeScorer.score(path, IndexedWord(word, 0.4f), map, weights)!!
            assertEquals(expected, actual, 1e-4f, "$pathWord against $word")
        }
    }

    /** A path compared with itself is a perfect location match whatever the rewrite does to the
     *  arithmetic, and that is the one score worth asserting exactly. */
    @Test fun aPathAgainstItselfStillScoresAPerfectLocation() {
        val path = SwipeScorer.idealPath("hello", map)!!
        assertEquals(1f, SwipeScorer.locationScore(path, path, 10f), 1e-6f)
    }

    /**
     * The point of the rewrite. One gesture, many candidates: the gesture's own resampling and
     * normalisation happen once, and each candidate reuses the same buffers instead of building
     * paths and boxed pairs.
     *
     * The ceiling is per *word* and generous — the old code spent thousands of bytes each, so the
     * two cannot be confused. Uses HotSpot's per-thread allocation counter and skips itself where
     * that is not available, since nothing else here depends on the JVM being HotSpot.
     */
    @Test fun scoringManyCandidatesAgainstOneGestureBarelyAllocates() {
        val bean = ManagementFactory.getThreadMXBean() as? com.sun.management.ThreadMXBean ?: return
        if (!bean.isThreadAllocatedMemorySupported) return

        val path = SwipeScorer.idealPath("hello", map)!!
        val words = List(WORDS) { IndexedWord(CANDIDATES[it % CANDIDATES.size], 0.4f) }
        val workspace = ScoreWorkspace()
        assertTrue(workspace.prepare(path))
        // Warm up, so one-time lazy initialisation is not charged to the measurement.
        for (word in words) SwipeScorer.scoreOrNaN(workspace, word, map, weights)

        // The function the decoder's hot loop calls, not the nullable convenience one: `Float?` is
        // a boxed Float, which is an allocation per candidate all by itself.
        val before = bean.currentThreadAllocatedBytes
        var sink = 0f
        for (word in words) sink += SwipeScorer.scoreOrNaN(workspace, word, map, weights)
        val perWord = (bean.currentThreadAllocatedBytes - before) / WORDS

        assertTrue(sink > 0f, "the scores were optimised away, so nothing was measured")
        assertTrue(perWord <= MAX_BYTES_PER_WORD, "$perWord bytes per word scored")
    }

    /** Same answers whether a candidate is scored through the workspace or on its own, or the fast
     *  path in [SwipeDecoder] and the convenience one in the tests have drifted apart. */
    @Test fun theWorkspaceGivesTheSameScoreAsScoringOneWordAlone() {
        val path = SwipeScorer.idealPath("hello", map)!!
        val workspace = ScoreWorkspace()
        assertTrue(workspace.prepare(path))
        for (candidate in CANDIDATES) {
            val word = IndexedWord(candidate, 0.4f)
            assertEquals(
                SwipeScorer.score(path, word, map, weights),
                SwipeScorer.score(workspace, word, map, weights),
                "$candidate",
            )
        }
    }

    private companion object {
        const val WORDS = 500
        val CANDIDATES = listOf("hey", "hello", "he", "hoyelleyho", "yell", "oh", "holy", "yolo")

        /**
         * The old code allocated thousands of bytes per candidate; this reads 1, which is rounding
         * on the JIT's own bookkeeping rather than anything the scorer did. The ceiling is set just
         * above that, low enough that a single boxed `Float` creeping back in — 17 bytes per word,
         * which is how `widthOf` and a nullable return were each caught — fails the test.
         */
        const val MAX_BYTES_PER_WORD = 4L
    }
}
