// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.stats

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.R
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.xmlpull.v1.XmlPullParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * That the typing statistics are not in Android's backup.
 *
 * F2 requires it, and the requirement is met by #23's rules rather than by anything in this feature:
 * both files are allow-lists naming only the preferences directory, so a file under
 * device-protected `filesDir` is excluded from the cloud backup and from a device transfer without
 * either file mentioning it.
 *
 * That is a guarantee by omission, which is exactly the kind that rots quietly. This reads the real
 * resources: adding an include for a file domain to either one fails it.
 */
@RunWith(RobolectricTestRunner::class)
class TypingStatsBackupTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    /** Every `include` in a rules file, as domain to path. */
    private fun includes(resId: Int): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        context.resources.getXml(resId).use { parser ->
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG || parser.name != "include") continue
                // By index and local name: in a compiled resource the android namespace does not
                // resolve through getAttributeValue(namespace, name), which returns null for both.
                var domain = ""
                var path = ""
                for (i in 0 until parser.attributeCount) {
                    when (parser.getAttributeName(i)) {
                        "domain" -> domain = parser.getAttributeValue(i)
                        "path" -> path = parser.getAttributeValue(i)
                    }
                }
                out.add(domain to path)
            }
        }
        return out
    }

    private fun assertOnlyPreferencesAreBackedUp(resId: Int, which: String) {
        val includes = includes(resId)
        assertTrue(includes.isNotEmpty(), "$which includes nothing at all, so it is not an allow-list")
        assertEquals(
            emptyList(),
            includes.filterNot { it.first == "device_sharedpref" },
            "$which backs up something other than the preferences, so the statistics file may be in it",
        )
    }

    @Test fun theCloudBackupTakesOnlyThePreferences() =
        assertOnlyPreferencesAreBackedUp(R.xml.data_extraction_rules, "data_extraction_rules.xml")

    @Test fun olderAndroidsTakeOnlyThePreferences() =
        assertOnlyPreferencesAreBackedUp(R.xml.backup_rules, "backup_rules.xml")
}
