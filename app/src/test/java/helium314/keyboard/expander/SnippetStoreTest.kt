// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class SnippetStoreTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    /** Robolectric does not reset HeliBoard's SharedPreferences between test methods. */
    @BeforeTest fun clearSnippets() {
        context.prefs().edit {
            remove("text_expander_snippets_json")
            remove("text_expander_snippets_json_unreadable")
            remove("text_expander_enabled")
        }
    }

    private fun writeRaw(json: String) {
        context.prefs().edit { putString("text_expander_snippets_json", json) }
    }

    /** Every snippet stored before this change has no mode field, and must keep behaving as it
     *  does today. The default on the field is the whole migration. */
    @Test fun aStoredSnippetWithNoModeReadsAsOnDelimiter() {
        writeRaw("""[{"trigger":";dk","expansion":"Děkuji"}]""")
        assertEquals(TriggerMode.ON_DELIMITER, SnippetStore.getAll(context).single().mode)
    }

    @Test fun theModeRoundTrips() {
        SnippetStore.upsert(context, null, Snippet(";dk", "Děkuji", TriggerMode.IMMEDIATE))
        assertEquals(TriggerMode.IMMEDIATE, SnippetStore.getAll(context).single().mode)
    }

    /** The gate: an immediate trigger can only complete on its own last character, so these are
     *  the only keystrokes that need to cost anything. */
    @Test fun immediateLastCharsHoldsOnlyTheFinalCharacterOfImmediateTriggers() {
        SnippetStore.upsert(context, null, Snippet(";dk", "a", TriggerMode.IMMEDIATE))
        SnippetStore.upsert(context, null, Snippet(";dnes", "b", TriggerMode.IMMEDIATE))
        SnippetStore.upsert(context, null, Snippet(";adr", "c", TriggerMode.ON_DELIMITER))
        assertEquals(setOf('k', 'K', 's', 'S'), SnippetStore.immediateLastChars(context))
    }

    /**
     * Matching ignores case, so the gate has to as well. A trigger stored as `;dK` typed in lower
     * case passes the word-boundary rule and would expand — but the gate sees `k`, and if only
     * `K` were in the set the snippet would never fire, with nothing said about why. That is the
     * "a trigger that can never be typed" problem arriving through a different door.
     */
    @Test fun immediateLastCharsHoldsBothCasesOfTheFinalCharacter() {
        SnippetStore.upsert(context, null, Snippet(";dK", "a", TriggerMode.IMMEDIATE))
        assertEquals(setOf('k', 'K'), SnippetStore.immediateLastChars(context))
    }

    @Test fun immediateLastCharsIsEmptyWithNoImmediateSnippets() {
        SnippetStore.upsert(context, null, Snippet(";adr", "c", TriggerMode.ON_DELIMITER))
        assertEquals(emptySet(), SnippetStore.immediateLastChars(context))
    }

    /** Reading per keystroke must not re-parse the stored JSON every time. */
    @Test fun getAllDoesNotReParseWhenTheStoredStringIsUnchanged() {
        writeRaw("""[{"trigger":";dk","expansion":"Děkuji"}]""")
        assertSame(SnippetStore.getAll(context), SnippetStore.getAll(context))
    }

    @Test fun getAllReParsesWhenTheStoredStringChanges() {
        writeRaw("""[{"trigger":";dk","expansion":"Děkuji"}]""")
        val first = SnippetStore.getAll(context)
        SnippetStore.upsert(context, null, Snippet(";adr", "my address"))
        val second = SnippetStore.getAll(context)
        assertNotSame(first, second)
        assertEquals(2, second.size)
    }

    @Test fun aTriggerDifferingOnlyInCaseReplacesTheExistingOne() {
        SnippetStore.upsert(context, null, Snippet(";adr", "lower"))
        SnippetStore.upsert(context, null, Snippet(";Adr", "upper"))
        val all = SnippetStore.getAll(context)
        assertEquals(1, all.size)
        assertEquals(";Adr", all.single().trigger)
    }

    /**
     * A store written before uniqueness became case-insensitive can already hold a collision.
     * Neither snippet may be silently dropped — that is the user's data — so the store reports it
     * and the settings screen says so.
     */
    @Test fun aCollisionAlreadyInTheStoreIsReportedAndNothingIsDropped() {
        writeRaw("""[{"trigger":";adr","expansion":"a"},{"trigger":";Adr","expansion":"b"}]""")
        assertEquals(2, SnippetStore.getAll(context).size)
        assertEquals(listOf(";adr"), SnippetStore.findCollisions(context))
    }

    @Test fun findCollisionsIsEmptyWhenEveryTriggerIsDistinct() {
        SnippetStore.upsert(context, null, Snippet(";adr", "a"))
        SnippetStore.upsert(context, null, Snippet(";dk", "b"))
        assertTrue(SnippetStore.findCollisions(context).isEmpty())
    }

    // --- An unreadable store must not be written over -------------------------------------
    //
    // Reading used to fall back to an empty list, and the next write persisted that empty list.
    // Every snippet the user had was then gone, with the only copy of them -- the string that
    // failed to parse -- overwritten by the one new snippet. These say it cannot happen again.

    private val truncated = """[{"trigger":";dk","expansion":"D"""

    @Test fun jsonThatDoesNotParseLeavesTheStoreUnreadable() {
        writeRaw(truncated)
        assertTrue(SnippetStore.isUnreadable(context))
    }

    /** `ignoreUnknownKeys` covers unknown *keys*, not unknown enum *values*, so a mode written by
     *  a later build is a hard parse failure and has to take the same route. */
    @Test fun anUnknownTriggerModeLeavesTheStoreUnreadable() {
        writeRaw("""[{"trigger":";dk","expansion":"a","mode":"ON_SECOND_TUESDAY"}]""")
        assertTrue(SnippetStore.isUnreadable(context))
    }

    @Test fun readableJsonLeavesTheStoreReadable() {
        writeRaw("""[{"trigger":";dk","expansion":"Děkuji"}]""")
        assertFalse(SnippetStore.isUnreadable(context))
    }

    @Test fun anEmptyStoreIsNotUnreadable() {
        assertFalse(SnippetStore.isUnreadable(context))
    }

    @Test fun upsertDoesNotOverwriteAStoreItCouldNotRead() {
        writeRaw(truncated)
        SnippetStore.upsert(context, null, Snippet(";new", "whatever"))
        assertEquals(truncated, context.prefs().getString("text_expander_snippets_json", null))
    }

    @Test fun deleteDoesNotOverwriteAStoreItCouldNotRead() {
        writeRaw(truncated)
        SnippetStore.delete(context, Snippet(";dk", "Děkuji"))
        assertEquals(truncated, context.prefs().getString("text_expander_snippets_json", null))
    }

    /** The string that failed is the user's only copy of their snippets, so it is kept where a
     *  later build, or a person with a text editor, can still get at it. */
    @Test fun unreadableJsonIsKeptUnderTheBackupKey() {
        writeRaw(truncated)
        SnippetStore.isUnreadable(context)
        assertEquals(truncated, context.prefs().getString("text_expander_snippets_json_unreadable", null))
    }

    /** Once the store reads again -- restored from a backup, say -- writing has to work, and the
     *  parked copy must not keep claiming otherwise. */
    @Test fun aStoreThatBecomesReadableAgainCanBeWritten() {
        writeRaw(truncated)
        assertTrue(SnippetStore.isUnreadable(context))
        writeRaw("""[{"trigger":";dk","expansion":"Děkuji"}]""")
        assertFalse(SnippetStore.isUnreadable(context))
        SnippetStore.upsert(context, null, Snippet(";adr", "my address"))
        assertEquals(2, SnippetStore.getAll(context).size)
    }

    /** The way out of an unreadable store that does not go through a backup. */
    @Test fun startingAgainMakesTheStoreWritableAndKeepsTheOldText() {
        writeRaw(truncated)
        assertEquals(truncated, SnippetStore.unreadableText(context))

        SnippetStore.startAgain(context)

        assertFalse(SnippetStore.isUnreadable(context))
        SnippetStore.upsert(context, null, Snippet(";new", "whatever"))
        assertEquals(listOf(Snippet(";new", "whatever")), SnippetStore.getAll(context))
        assertEquals(truncated, context.prefs().getString("text_expander_snippets_json_unreadable", null))
    }

    @Test fun startingAgainDoesNothingToAStoreThatReads() {
        writeRaw("""[{"trigger":";dk","expansion":"Děkuji"}]""")
        SnippetStore.startAgain(context)
        assertEquals(1, SnippetStore.getAll(context).size)
        assertEquals(null, SnippetStore.unreadableText(context))
    }

    /**
     * The constraint the whole of F6 is shaped around.
     *
     * Every snippet lives in one JSON string in one preference, so counting a use inside `Snippet`
     * would re-serialise all of them on every expansion -- and invalidate the snapshot cache the
     * immediate-trigger gate reads on every keystroke, and set off the change listener F1's
     * automatic backup schedules from. The key is spelled out rather than imported: what this
     * guards is the stored string, not a constant someone could rename alongside the bug.
     */
    @Test fun recordingUsageDoesNotWriteTheSnippetStore() {
        SnippetStore.upsert(context, null, Snippet(trigger = ";adr", expansion = "Nová 1"))
        val before = context.prefs().getString("text_expander_snippets_json", null)

        repeat(20) { SnippetUsage.onExpanded(";adr") }
        SnippetUsage.flushIfDue(context, now = 10_000_000)

        assertEquals(
            before,
            context.prefs().getString("text_expander_snippets_json", null),
            "using a snippet rewrote every snippet the user owns",
        )
        SnippetUsage.resetForTest()
    }

    // --- addAll: one write per import -----------------------------------------------------

    @Test fun `addAll adds every snippet in one write`() {
        SnippetStore.addAll(context, listOf(Snippet(";a", "1"), Snippet(";b", "2")))
        assertEquals(listOf(";a", ";b"), SnippetStore.getAll(context).map { it.trigger })
    }

    @Test fun `addAll keeps what is already stored`() {
        SnippetStore.upsert(context, null, Snippet(";adr", "Adresa"))
        SnippetStore.addAll(context, listOf(Snippet(";a", "1")))
        assertEquals(2, SnippetStore.getAll(context).size)
    }

    @Test fun `addAll sorts by trigger as the store does`() {
        SnippetStore.addAll(context, listOf(Snippet(";z", "1"), Snippet(";a", "2")))
        assertEquals(listOf(";a", ";z"), SnippetStore.getAll(context).map { it.trigger })
    }

    /** The unreadable store refuses every write, and an import must not be the exception that
     *  replaces snippets nobody has managed to parse with a list built from nothing. */
    @Test fun `addAll writes nothing while the store is unreadable`() {
        writeRaw("not json")
        SnippetStore.addAll(context, listOf(Snippet(";a", "1")))
        assertEquals(emptyList(), SnippetStore.getAll(context))
    }

    @Test fun `addAll with an empty list changes nothing`() {
        SnippetStore.upsert(context, null, Snippet(";adr", "Adresa"))
        SnippetStore.addAll(context, emptyList())
        assertEquals(";adr", SnippetStore.getAll(context).single().trigger)
    }
}
