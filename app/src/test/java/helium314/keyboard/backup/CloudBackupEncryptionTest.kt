// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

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
 * That the snippets only leave the phone encrypted with something Google does not hold.
 *
 * Android encrypts a cloud backup with the screen lock, and without one it uploads all the same,
 * unless the app says not to. The snippets are where addresses and account numbers live.
 */
@RunWith(RobolectricTestRunner::class)
class CloudBackupEncryptionTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    /** Every [tag] in the file, as its attributes. */
    private fun tags(resId: Int, tag: String): List<Map<String, String>> {
        val out = mutableListOf<Map<String, String>>()
        context.resources.getXml(resId).use { parser ->
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG || parser.name != tag) continue
                out.add((0 until parser.attributeCount).associate {
                    parser.getAttributeName(it) to parser.getAttributeValue(it)
                })
            }
        }
        return out
    }

    @Test fun android12AndAboveSkipsTheCloudWithoutEncryption() {
        val cloud = tags(R.xml.data_extraction_rules, "cloud-backup").single()
        assertEquals("true", cloud["disableIfNoEncryptionCapabilities"])
    }

    @Test fun android9To11AsksForClientSideEncryption() {
        val includes = tags(R.xml.backup_rules, "include")
        assertTrue(includes.isNotEmpty())
        // A cable transfer to a new phone has to keep working, and it is not encrypted this way, so
        // each path is there twice: once for either. Android takes an include when any flag matches.
        assertEquals(
            setOf("clientSideEncryption", "deviceToDeviceTransfer"),
            includes.map { it["requireFlags"] }.toSet(),
        )
    }
}
