// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.expander.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import helium314.keyboard.expander.form.SnippetFormParser
import helium314.keyboard.expander.form.SnippetFormParser.Problem
import helium314.keyboard.latin.R

/**
 * What is wrong with the form placeholders in [expansion], while it is being written.
 *
 * A warning and not an error: a half-written sum is what every sum looks like on the way, and a
 * placeholder that does not work stays visible in the text rather than losing anything.
 */
@Composable
fun SnippetFormProblems(expansion: String) {
    for (problem in remember(expansion) { SnippetFormParser.problems(expansion) }) {
        Text(
            when (problem) {
                is Problem.LinkedLengths -> stringResource(R.string.expander_problem_linked, problem.name)
                is Problem.UnknownLabel -> stringResource(R.string.expander_problem_label, problem.label)
                is Problem.BrokenSum -> stringResource(R.string.expander_problem_sum, problem.text)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}
