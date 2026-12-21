// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.sections

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

/**
 * A section's icon in its group's colour.
 *
 * The tinted circle is the one place the group colour does any work on the home screen: it is what
 * lets a row be recognised before it is read, which is the whole answer to thirteen rows that
 * differed in nothing but their text.
 *
 * The icon is tinted rather than drawn in colour, so the ten drawables stay one monochrome set and
 * regrouping a section is a one-line change rather than a redraw.
 */
@Composable
fun SectionIcon(@DrawableRes icon: Int, accent: Color) {
    Surface(
        modifier = Modifier.size(28.dp),
        shape = CircleShape,
        color = accent.copy(alpha = 0.12f),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = accent,
            )
        }
    }
}
