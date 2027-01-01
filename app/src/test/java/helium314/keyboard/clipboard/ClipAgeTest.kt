// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.clipboard

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.database.ClipboardDao
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** How old a clip is said to be, and how old it may get. */
@RunWith(RobolectricTestRunner::class)
class ClipAgeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val now = 1_800_000_000_000L
    private val minute = 60_000L

    @AfterTest fun clear() = context.prefs().edit { clear() }

    @Test fun `the age is said in words`() {
        assertEquals(context.getString(R.string.tactus_clip_now), ClipAge.of(context, now - 20_000, false, now))
        assertEquals("5 minutes ago", ClipAge.of(context, now - 5 * minute, false, now))
        assertEquals("2 hours ago", ClipAge.of(context, now - 125 * minute, false, now))
        assertEquals(context.getString(R.string.tactus_clip_now), ClipAge.of(context, now + minute, false, now), "a clock that was moved")
    }

    @Test fun `a pinned clip has no age`() =
        assertEquals(context.getString(R.string.tactus_clip_pinned), ClipAge.of(context, now - 5 * minute, true, now))

    @Test fun `clips are kept for a day`() {
        assertEquals(24 * 60, Defaults.PREF_CLIPBOARD_HISTORY_RETENTION_TIME)
        assertEquals(listOf<String?>("young"), keptOf("young" to 23 * 60, "old" to 25 * 60))
    }

    @Test fun `a time that was chosen before keeps its meaning`() {
        assertEquals(listOf<String?>("young"), keptOf("young" to 40, "old" to 50, retention = 45))
        assertEquals(listOf<String?>("young", "old"), keptOf("young" to 40, "old" to 500_000, retention = ClipRetention.FOREVER))
        assertEquals(121, ClipRetention.FOREVER)
    }

    @Test fun `the times to choose from include the one that is set`() {
        assertEquals(listOf(10, 60, 1440, 10080, 121), ClipRetention.options(context, 1440).map { it.second })
        assertTrue(45 in ClipRetention.options(context, 45).map { it.second })
        assertFalse(ClipRetention.options(context, 45).any { it.first.isBlank() })
    }

    private fun keptOf(vararg clips: Pair<String, Int>, retention: Int? = null): List<String?> {
        val latinIME = Robolectric.setupService(LatinIME::class.java)
        retention?.let { latinIME.prefs().edit { putInt(Settings.PREF_CLIPBOARD_HISTORY_RETENTION_TIME, it) } }
        Settings.getInstance().onSharedPreferenceChanged(latinIME.prefs(), Settings.PREF_CLIPBOARD_HISTORY_RETENTION_TIME)
        val dao = ClipboardDao.getInstance(latinIME)!!
        dao.listener = null
        dao.clear()
        val time = System.currentTimeMillis()
        clips.forEach { (text, minutes) -> dao.insertNewEntry(time - minutes * minute, false, text, null, null, null) }
        dao.clearOldClips(true)
        return dao.getAll().map { it.text }.also { dao.clear() }
    }
}
