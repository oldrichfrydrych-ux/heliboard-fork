// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.toolbar

import android.content.Context
import android.widget.ImageButton
import android.widget.ImageView
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.panel.PanelHeader

/** The last place on the toolbar. Not a [helium314.keyboard.latin.utils.ToolbarKey]: it cannot be moved or switched off. */
object MoreKey {
    fun create(context: Context, onClick: () -> Unit) = ImageButton(context, null, R.attr.suggestionWordStyle).apply {
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = context.getString(R.string.tactus_more)
        setImageResource(R.drawable.ic_more_grid)
        isActivated = true
        val colors = Settings.getValues().mColors
        colors.setColor(this, ColorType.TOOL_BAR_KEY)
        colors.setBackground(this, ColorType.STRIP_BACKGROUND)
        PanelHeader.onTap(this, onClick)
    }
}
