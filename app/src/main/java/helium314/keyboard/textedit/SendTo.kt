// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.textedit

import android.content.Context
import android.content.Intent

/** An app that takes a selected text and opens its own form with it (T8). It saves nothing by itself. */
enum class SendTo(private vararg val packages: String) {
    // the everyday version first, the debug one only where there is no other
    TASK("cz.olda.tasks", "cz.olda.tasks.debug"),
    EVENT("cz.olda.doday", "cz.olda.doday.debug");

    /** What hands [text] to the app, and to no other, or null if the app is not installed. */
    fun intent(context: Context, text: String): Intent? = packages.firstNotNullOfOrNull { name ->
        Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .setPackage(name)
            .putExtra(Intent.EXTRA_TEXT, text)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .takeIf { it.resolveActivity(context.packageManager) != null }
    }

    fun isInstalled(context: Context) = intent(context, "") != null
}
