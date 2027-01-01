// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.dialogs

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import helium314.keyboard.latin.R

/** Moving a row up and down for those who cannot drag it, in the menu of a screen reader. */
@Composable
fun Modifier.reorderActions(index: Int, size: Int, move: (from: Int, to: Int) -> Unit): Modifier {
    val up = stringResource(R.string.tactus_spoken_up)
    val down = stringResource(R.string.tactus_spoken_down)
    return semantics(mergeDescendants = true) {
        customActions = buildList {
            if (index > 0) add(CustomAccessibilityAction(up) { move(index, index - 1); true })
            if (index < size - 1) add(CustomAccessibilityAction(down) { move(index, index + 1); true })
        }
    }
}
