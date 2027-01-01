// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.clipboard

import android.content.Context
import helium314.keyboard.latin.R

/**
 * How long clips are kept, in minutes.
 *
 * The setting used to be a slider that ended at two hours, with one step more for "no limit". That
 * step keeps its number, so nobody's choice changes its meaning.
 */
object ClipRetention {
    const val FOREVER = 121
    const val DAY = 24 * 60

    /** Names to numbers, with the one that is set among them even if it came from the slider. */
    fun options(context: Context, current: Int): List<Pair<String, Int>> {
        val offered = listOf(
            context.getString(R.string.abbreviation_unit_minutes, "10") to 10,
            context.getString(R.string.tactus_retention_hour) to 60,
            context.getString(R.string.tactus_retention_day) to DAY,
            context.getString(R.string.tactus_retention_week) to 7 * DAY,
            context.getString(R.string.settings_no_limit) to FOREVER,
        )
        if (offered.any { it.second == current }) return offered
        return listOf(context.getString(R.string.abbreviation_unit_minutes, current.toString()) to current) + offered
    }
}
