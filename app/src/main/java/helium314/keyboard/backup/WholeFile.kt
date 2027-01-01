// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.backup

import java.io.File

/**
 * Writes [text] in place of what the file holds, or throws and leaves the file as it was.
 *
 * Through a file beside it and a rename. The process of a keyboard is killed often and without
 * warning, and in the middle of a direct write that leaves half a JSON, which reads as empty; the
 * next write then makes the loss final.
 */
fun File.replaceText(text: String) {
    val temp = File(parentFile, "$name.tmp")
    temp.writeText(text)
    if (temp.renameTo(this)) return
    // Android replaces the file. Windows, where the tests run, does not.
    temp.copyTo(this, overwrite = true)
    temp.delete()
}
