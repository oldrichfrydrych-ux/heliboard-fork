// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.preferences

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState

/**
 * For a row that can be tapped and has a switch in it: one stop for a screen reader, instead of a
 * name without a state and then a switch without a name. The switch itself gets [saidByRow].
 */
fun Modifier.switchRow(on: Boolean) = semantics { role = Role.Switch; toggleableState = ToggleableState(on) }

fun Modifier.saidByRow() = this.clearAndSetSemantics { }
