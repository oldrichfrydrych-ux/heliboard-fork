// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * That the version a person reads tells two builds apart.
 *
 * More than a dozen releases all said "4.3-beta2", in the About screen as in the name of the file,
 * and only the number Android compares told which was which.
 */
class VersionTest {
    @Test fun `the version says when the commit was made, as the version code does`() {
        val name = BuildConfig.VERSION_NAME
        val stamp = Regex(""".+-(\d{8}\.\d{4})""").matchEntire(name)?.groupValues?.get(1)
        assertTrue(stamp != null, "no date in \"$name\"")
        val format = SimpleDateFormat("yyyyMMdd.HHmm", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val named = format.parse(stamp)!!.time / 60_000
        val coded = 1_797_256_841L / 60 + BuildConfig.VERSION_CODE - 4301 // see app/build.gradle.kts
        assertTrue(abs(named - coded) <= 1, "$name is not the time in ${BuildConfig.VERSION_CODE}")
    }
}
