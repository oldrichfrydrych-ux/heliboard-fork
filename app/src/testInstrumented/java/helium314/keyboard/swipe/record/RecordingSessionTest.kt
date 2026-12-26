// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.record

import helium314.keyboard.swipe.KeyRect
import helium314.keyboard.swipe.SwipePoint
import helium314.keyboard.swipe.harness.RecordedGesture
import helium314.keyboard.swipe.harness.keyMap
import helium314.keyboard.swipe.harness.points
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class RecordingSessionTest {

    private val prompts = PromptSentence.parse(
        """
        # a comment
        mixed|pošli mi feedback k tomu

        cs|dobrý den
        """.trimIndent()
    )

    private fun swipe(session: RecordingSession, times: Int = 1) = repeat(times) { session.recorded() }

    @Test fun aSentenceIsReadWithItsCategory() {
        assertEquals(listOf("mixed", "cs"), prompts.map { it.category })
        assertEquals(listOf("pošli", "mi", "feedback", "k", "tomu"), prompts[0].words)
    }

    @Test fun anUnknownCategoryOrARepeatedSentenceIsRefused() {
        assertFailsWith<IllegalArgumentException> { PromptSentence.parse("de|guten Tag") }
        assertFailsWith<IllegalArgumentException> { PromptSentence.parse("cs|dobrý den\ncs|dobrý den") }
    }

    /** One letter is a tap, not a swipe: it is shown and kept as context, never asked for. */
    @Test fun aOneLetterWordIsSkippedAndNotCounted() {
        val session = RecordingSession(prompts, emptySet())
        assertEquals(6, session.total)
        swipe(session, 3)
        assertEquals("tomu", session.current?.word)
    }

    @Test fun theWordsRunOnIntoTheNextSentenceAndThenEnd() {
        val session = RecordingSession(prompts, emptySet())
        swipe(session, 4)
        assertEquals("dobrý", session.current?.word)
        swipe(session, 2)
        assertNull(session.current)
        assertEquals(6, session.done)
    }

    @Test fun repeatingGoesBackOneWordAndThenOnToWhereItWas() {
        val session = RecordingSession(prompts, emptySet())
        swipe(session, 2)
        session.repeatLast()
        assertEquals("mi", session.current?.word)
        assertEquals(1, session.done)
        swipe(session)
        assertEquals("feedback", session.current?.word)
    }

    @Test fun repeatingBeforeAnythingWasSwipedDoesNothing() {
        val session = RecordingSession(prompts, emptySet())
        session.repeatLast()
        assertEquals("pošli", session.current?.word)
    }

    @Test fun aNewSittingStartsWhereTheLastOneStopped() {
        val first = RecordingSession(prompts, emptySet())
        val lines = (1..3).map { SwipeRecord.of(first.recorded()!!, points, keys, 30, 10).toLine() }

        // The app was killed half way through writing the fourth.
        val done = SwipeRecord.wordsIn(lines + lines[0].take(40))

        val second = RecordingSession(prompts, done)
        assertEquals("tomu", second.current?.word)
        assertEquals(3, second.done)
    }

    private val points = listOf(SwipePoint(5f, 5f, 0), SwipePoint(25f, 5f, 50))
    private val keys = listOf(KeyRect(0, 0, 10, 10) to listOf("m"), KeyRect(20, 0, 10, 10) to listOf("i", "í"))

    /** What the measuring harness reads back must be the stroke and the layout that were recorded. */
    @Test fun theHarnessReadsBackTheStrokeAndTheLayout() {
        val session = RecordingSession(prompts, emptySet())
        swipe(session)
        val line = SwipeRecord.of(session.current!!, points, keys, 30, 10).toLine()

        assertEquals(1, line.lines().size)
        val read = Json { ignoreUnknownKeys = true }.decodeFromString<RecordedGesture>(line)
        assertEquals("mi", read.targetWord)
        assertEquals(points, read.points())
        assertEquals(25f to 5f, read.keyMap().centreOf('í'))
        assertEquals(5f to 5f, read.keyMap().centreOf('m'))
    }
}
