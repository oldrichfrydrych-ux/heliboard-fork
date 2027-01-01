// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import helium314.keyboard.expander.Snippet
import helium314.keyboard.expander.editor.SnippetPreview
import helium314.keyboard.latin.R

/** One snippet in the list in the settings. */
@Composable
fun SnippetRow(snippet: Snippet, all: List<Snippet>, onClick: () -> Unit) {
    val context = LocalContext.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 16.dp)
    ) {
        // The weight is what leaves room for the icon: without it a long text takes the whole row.
        Column(Modifier.weight(1f)) {
            Text(
                // the name beside the trigger, as in the panel
                if (snippet.name.isEmpty()) snippet.trigger else "${snippet.name}  ${snippet.trigger}",
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                remember(snippet, all) { SnippetPreview.text(context, snippet.expansion, all) },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (snippet.folder.isNotEmpty())
                Text(
                    snippet.folder,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
        }
        Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.expander_edit_snippet))
    }
}
