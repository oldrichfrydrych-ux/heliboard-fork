// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.textedit

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import helium314.keyboard.latin.R

/**
 * An app that takes a selected text and opens its own form with it (T8). It saves nothing by itself.
 *
 * Its key shows [icon], which popup keys know as [iconName]. [label] is what a screen reader says.
 */
enum class SendTo(
    val iconName: String,
    @DrawableRes val icon: Int,
    @StringRes val label: Int,
    private vararg val packages: String,
) {
    // the everyday version first, the debug one only where there is no other
    TASK("send_task", R.drawable.ic_send_task, R.string.text_edit_task, "cz.olda.tasks", "cz.olda.tasks.debug"),
    EVENT("send_event", R.drawable.ic_send_event, R.string.text_edit_event, "cz.olda.doday", "cz.olda.doday.debug");

    /**
     * What hands [text] to the app, and to no other, or null if the app is not installed.
     *
     * An empty [text] opens an empty form.
     */
    fun intent(context: Context, text: String): Intent? = packages.firstNotNullOfOrNull { name ->
        if (this == EVENT && text.isEmpty()) emptyEvent(context, name) else share(context, name, text)
    }?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun isInstalled(context: Context) = intent(context, "a") != null

    private fun share(context: Context, name: String, text: String) = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .setPackage(name)
        .putExtra(Intent.EXTRA_TEXT, text)
        .takeIf { it.resolveActivity(context.packageManager) != null }

    /**
     * Lente opens nothing on an empty share, so this is what its own widget asks for. It goes on the
     * launch intent, because Android 13 drops one that matches no filter of the activity.
     */
    private fun emptyEvent(context: Context, name: String) = context.packageManager.getLaunchIntentForPackage(name)
        ?.putExtra("cz.olda.doday.extra.OPEN_EDITOR", true)

    companion object {
        /** For the keyboard's icon set. */
        val icons = entries.associate { it.iconName to it.icon }
    }
}
