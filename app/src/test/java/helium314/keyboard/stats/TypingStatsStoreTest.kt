// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.stats

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TypingStatsStoreTest {

    /**
     * Ninety distinct days: today and the eighty-nine before it.
     *
     * The dates are computed rather than written out, because a boundary this easy to get wrong by
     * one is not something a hand-typed date should be asked to pin down.
     */
    @Test fun ninetyDaysAreKeptAndTheNinetyFirstIsDropped() {
        val today = LocalDate.of(2026, 12, 18)
        val days = (0..119).map { DayCounts(today.minusDays(it.toLong()).toString()) }.reversed()

        val kept = TypingStatsStore.pruned(days, today = today.toString())

        assertEquals(90, kept.size, "ninety days back should keep ninety days")
        assertEquals(today.toString(), kept.last().day)
        assertEquals(today.minusDays(89).toString(), kept.first().day)
        assertTrue(
            kept.none { it.day == today.minusDays(90).toString() },
            "the day ninety-one back should have been dropped",
        )
    }

    /**
     * Month and year ends, where date arithmetic by hand goes wrong.
     *
     * The expected values come from `java.time` while the code under test uses `Calendar` -- two
     * independent implementations, which is the point of checking it this way rather than with
     * dates typed out by someone counting on their fingers. `java.time` is fine here and not in the
     * app: a unit test runs on a JVM, not at minSdk 24.
     */
    @Test fun countingBackCrossesMonthsAndYears() {
        for (from in listOf("2026-03-01", "2027-01-01", "2024-03-01", "2026-12-18")) {
            for (back in listOf(1, 28, 29, 89, 90, 365)) {
                assertEquals(
                    LocalDate.parse(from).minusDays(back.toLong()).toString(),
                    TypingStatsStore.dayBack(from, back),
                    "$back days before $from",
                )
            }
        }
    }

    @Test fun aDateThatIsNotOneCountsBackToNothing() {
        assertEquals(null, TypingStatsStore.dayBack("not-a-date", 1))
        assertEquals(null, TypingStatsStore.dayBack("", 1))
    }

    @Test fun mergingADayAddsRatherThanReplaces() {
        val days = listOf(DayCounts("2026-12-18", swipes = 3, wordsTyped = 10))
        val merged = TypingStatsStore.merged(days, DayCounts("2026-12-18", swipes = 2, wordsTyped = 5))
        assertEquals(1, merged.size, "merging today's counts should not add a second entry for today")
        assertEquals(5, merged.single().swipes)
        assertEquals(15, merged.single().wordsTyped)
    }

    @Test fun mergingANewDayAddsIt() {
        val days = listOf(DayCounts("2026-12-17", swipes = 3))
        val merged = TypingStatsStore.merged(days, DayCounts("2026-12-18", swipes = 1))
        assertEquals(listOf("2026-12-17", "2026-12-18"), merged.map { it.day })
    }

    /**
     * The one that guards the promise.
     *
     * The hooks this feature fills in are handed the committed word, the typed word and the
     * previous-words context. Nothing in the stored form can carry any of it, and this asserts that
     * from the serialised text rather than from the type -- a field added later would have to pass
     * here too.
     */
    @Test fun theStoredFormHoldsNoText() {
        val json = TypingStatsStore.encode(
            listOf(DayCounts("2026-12-18", swipes = 1, wordsTyped = 2, snippetsExpanded = 3))
        )
        val strings = Regex("\"[^\"]*\"\\s*:\\s*\"([^\"]*)\"").findAll(json).map { it.groupValues[1] }.toList()
        assertEquals(listOf("2026-12-18"), strings, "the only string in the file should be the date")
    }

    @Test fun aCorruptFileReadsAsEmpty() {
        assertTrue(TypingStatsStore.decode("{ not json at all").isEmpty())
        assertTrue(TypingStatsStore.decode("").isEmpty())
    }
}
