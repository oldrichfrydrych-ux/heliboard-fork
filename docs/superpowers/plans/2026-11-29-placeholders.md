# Remaining Placeholders Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `{date+7d}`, `{selection}` and `{snippet:abbr}` resolve, finishing the placeholder table except the two that need a form.

**Architecture:** All three are the one resolver's business. `resolvePlaceholders` gains two optional parameters — the selected text and the snippet list — so callers that have neither are unchanged, and the pattern gains one group for the offset. Nesting recurses through the same function with a depth limit.

**Tech Stack:** Kotlin, `java.util.Calendar` and `SimpleDateFormat` (minSdk 21), JUnit 4 + Robolectric 4.16.1.

**Spec:** `docs/superpowers/specs/2026-11-29-placeholders-design.md`.

## Global Constraints

- **No `INTERNET` permission, ever.** SPDX GPL-3.0 header on every new file.
- Work stays inside `helium314/keyboard/expander/`; no upstream file is touched by this plan.
- The resolver runs on the typing path: bounded work, no unbounded recursion.
- **Every literal brace in the pattern is escaped.** Android's regex engine rejects a bare `}`; the JVM's does not, and that cost this feature its entire working life once already.
- minSdk 21 — no `java.time`.

## Review Focus

- **A cycle** (`{snippet:a}` in snippet `a`) must terminate, on the typing path. (Test in Task 1.)
- **An unknown abbreviation or an unimplemented placeholder** must survive as written rather than vanish. (Test in Task 1.)
- **A malformed offset** (`{date+}`, `{date+xd}`, `{date+999999999999d}`) must not throw — the resolver is wrapped by a `Throwable` catch, but a placeholder that silently swallows the rest of the expansion would be worse than a visible literal. (Test in Task 1.)
- **`{selection}` with nothing selected** resolves to empty, so a snippet written for wrapping still inserts something sensible when typed. (Test in Task 1.)
- **The pattern still matches everything it matched before.** `PlaceholdersTest`'s existing seven tests are the regression net for that, and the brace rule is the reason they exist. (Run in Task 1.)

---

### Task 1: The resolution rules

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/expander/Placeholders.kt`
- Test: `app/src/test/java/helium314/keyboard/expander/PlaceholdersTest.kt`

**Interfaces:**
- Consumes: `Snippet` from `expander/Snippet.kt`.
- Produces: `fun resolvePlaceholders(template: String, context: Context, selection: CharSequence? = null, snippets: List<Snippet> = emptyList()): String` — the two new parameters default so every existing call site compiles unchanged.
- Produces: `internal const val MAX_SNIPPET_NESTING = 5`.

- [ ] **Step 1: Write the failing tests**

Added to the existing `PlaceholdersTest`, which is Robolectric for the `Context`.

```kotlin
@Test fun aDatePlaceholderTakesAPositiveDayOffset() {
    val expected = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        .format(Date(System.currentTimeMillis() + 7L * 24 * 60 * 60 * 1000))
    assertEquals(expected, resolvePlaceholders("{date+7d:yyyy-MM-dd}", context))
}

@Test fun aDatePlaceholderTakesANegativeOffsetAndOtherUnits() {
    val cal = Calendar.getInstance()
    cal.add(Calendar.WEEK_OF_YEAR, -1)
    val expected = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(cal.time)
    assertEquals(expected, resolvePlaceholders("{date-1w:yyyy-MM-dd}", context))
}

@Test fun anOffsetWithNoFormatUsesTheDefault() {
    val cal = Calendar.getInstance()
    cal.add(Calendar.YEAR, 1)
    val expected = SimpleDateFormat("d. M. yyyy", Locale.getDefault()).format(cal.time)
    assertEquals(expected, resolvePlaceholders("{date+1y}", context))
}

/** Review Focus: a malformed offset is a visible literal, not a crash and not a silent gap. */
@Test fun aMalformedOffsetIsLeftAlone() {
    assertEquals("{date+}", resolvePlaceholders("{date+}", context))
    assertEquals("{date+xd}", resolvePlaceholders("{date+xd}", context))
    assertEquals("{date+99999999999999d}", resolvePlaceholders("{date+99999999999999d}", context))
}

@Test fun theSelectionPlaceholderInsertsTheSelectedText() {
    assertEquals("„ahoj“", resolvePlaceholders("„{selection}“", context, selection = "ahoj"))
}

/** Review Focus: written for wrapping, typed with nothing selected. */
@Test fun theSelectionPlaceholderIsEmptyWithNoSelection() {
    assertEquals("„“", resolvePlaceholders("„{selection}“", context))
}

@Test fun aNestedSnippetIsResolvedInPlace() {
    val sig = Snippet(";sig", "Jan Novák", TriggerMode.ON_DELIMITER)
    assertEquals("Bye, Jan Novák", resolvePlaceholders("Bye, {snippet:;sig}", context, snippets = listOf(sig)))
}

@Test fun aNestedSnippetMatchesItsTriggerIgnoringCase() {
    val sig = Snippet(";sig", "Jan Novák", TriggerMode.ON_DELIMITER)
    assertEquals("Jan Novák", resolvePlaceholders("{snippet:;SIG}", context, snippets = listOf(sig)))
}

@Test fun aNestedSnippetResolvesItsOwnPlaceholders() {
    val inner = Snippet(";y", "{date:yyyy}", TriggerMode.ON_DELIMITER)
    val year = SimpleDateFormat("yyyy", Locale.getDefault()).format(Date())
    assertEquals(year, resolvePlaceholders("{snippet:;y}", context, snippets = listOf(inner)))
}

/** Review Focus: an unknown abbreviation is a typo the user should be able to see. */
@Test fun anUnknownNestedSnippetIsLeftAlone() {
    assertEquals("{snippet:;nope}", resolvePlaceholders("{snippet:;nope}", context, snippets = emptyList()))
}

/** Review Focus: this runs on the typing path, so a cycle has to terminate. */
@Test fun aCycleOfNestedSnippetsTerminates() {
    val a = Snippet(";a", "x{snippet:;b}", TriggerMode.ON_DELIMITER)
    val b = Snippet(";b", "y{snippet:;a}", TriggerMode.ON_DELIMITER)
    val resolved = resolvePlaceholders("{snippet:;a}", context, snippets = listOf(a, b))
    assertTrue(resolved.length < 50, "a cycle should stop, got ${resolved.length} characters")
    assertFalse(resolved.contains("{snippet:"))
}
```

- [ ] **Step 2: Run the tests and watch them fail**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.expander.PlaceholdersTest' --rerun-tasks`
Expected: compilation failure — `resolvePlaceholders` has no `selection` or `snippets` parameter.

- [ ] **Step 3: Extend the pattern and the resolver**

The pattern gains `selection` and `snippet` as names and an optional offset group between the name and the format: `\{(date|time|clipboard|cursor|selection|snippet)([+\-]\d+[dwmy])?(?::([^\}]*))?\}`. Every literal brace stays escaped, and `PlaceholdersTest`'s brace test guards it. The offset is applied with `Calendar.add` mapping `d`/`w`/`m`/`y` to `DAY_OF_YEAR`/`WEEK_OF_YEAR`/`MONTH`/`YEAR`; an offset that does not parse as an `Int` leaves the whole match untouched. `snippet` looks its argument up by trigger ignoring case and recurses with `depth + 1`, returning the match's own text when the depth would exceed `MAX_SNIPPET_NESTING` or the abbreviation is unknown. `selection` resolves to `selection ?: ""`.

- [ ] **Step 4: Run the tests and watch them pass**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.expander.*' --rerun-tasks`
Expected: BUILD SUCCESSFUL — the new tests and every expander test that existed before.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/expander app/src/test/java/helium314/keyboard/expander docs/superpowers
git commit -m "feat(expander): resolve date offsets, the selection and nested snippets"
```

---

### Task 2: Give the resolver what it cannot read

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/expander/TextExpanderController.kt` — the three `resolvePlaceholders` call sites
- Modify: `app/src/main/java/helium314/keyboard/expander/panel/SnippetsPanelView.kt` — the preview call site
- Modify: `app/src/main/java/helium314/keyboard/expander/chip/SnippetChipView.kt` — the preview call site
- Test: `app/src/test/java/helium314/keyboard/expander/ExpanderInputLogicTest.kt`

**Interfaces:**
- Consumes: `resolvePlaceholders(template, context, selection, snippets)` (Task 1).
- Produces: nothing new; the expansion paths pass the store's snippets, and `panelInsertion` passes the selected text.

- [ ] **Step 1: Write the failing test**

```kotlin
/** The flow the design names for {selection}: select, open the panel, tap. */
@Test fun insertingFromThePanelWrapsTheSelection() {
    val s = Snippet(";q", "„{selection}“", TriggerMode.ON_DELIMITER)
    snippet(s.trigger, s.expansion, s.mode)
    setText("ahoj")
    setSelection(0, 4)
    insertSnippet(s)
    assertEquals("„ahoj“", text)
}

@Test fun aTypedExpansionResolvesANestedSnippet() {
    snippet(";sig", "Jan Novák", TriggerMode.ON_DELIMITER)
    snippet(";bye", "Bye, {snippet:;sig}", TriggerMode.IMMEDIATE)
    chainInput(";bye")
    assertEquals("Bye, Jan Novák", text)
}
```

A `setSelection(start, end)` helper goes in the test's helper section: set `ShadowInputMethodService.selectionStart`/`selectionEnd`, call `latinIME.onUpdateSelection` with the old and new values as `setCursorPosition` does, and `handleMessages()`.

- [ ] **Step 2: Run the tests and watch them fail**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.expander.ExpanderInputLogicTest' --rerun-tasks`
Expected: both fail — the selection resolves to empty and the nested placeholder is left as written, because no caller passes either parameter yet.

- [ ] **Step 3: Pass the snippets and the selection**

Every `resolvePlaceholders` call in `TextExpanderController` gains the snippet list it already has in hand (`tryExpand` and `findImmediate` both hold one; `panelInsertion` reads one). `panelInsertion` additionally reads `connection.getSelectedText(0)` and passes it, which is the only path where a selection can exist. The two preview call sites pass their snippet lists so a nested snippet shows resolved in the panel and the chip, and no selection.

- [ ] **Step 4: Run the tests and watch them pass**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.expander.*' --rerun-tasks`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Build and install**

Run: `./gradlew installDebug`
Expected: BUILD SUCCESSFUL, "Installed on 1 device".

- [ ] **Step 6: Check on the device**

With `;zitra` → `{date+1d}`, `;q` → `„{selection}“` and `;bye` → `Bye, {snippet:;sig}` stored: type `;zitra` and a space — tomorrow's date in the Czech format. Select a word, open the snippets panel, tap `;q` — the word comes back wrapped in Czech quotes and the selection is gone, not duplicated. Type `;bye` and a space — the nested signature is there. Open the panel with nothing selected — `;q`'s preview shows the quotes with nothing between them, and `;bye`'s shows the signature resolved rather than `{snippet:;sig}`.

- [ ] **Step 7: Commit**

```bash
git add app/src/main app/src/test
git commit -m "feat(expander): pass the selection and the snippet list to the resolver"
```

---

## Self-review notes

- **Spec coverage:** the three unimplemented rows of the placeholder table, each with tests; `{input:}` and `{choice:}` are explicitly out.
- **Interfaces:** Task 1 produces the signature Task 2 fills in; the defaults are what let the two tasks be separate commits that each compile.
- **Proportion:** two tasks, one file of real change plus five call sites. No upstream file is touched, which is the first plan in this feature's history that can say so.
- **Untested by design:** nothing. Both tasks are testable, Task 2 through the Robolectric input harness — which is why its device checklist is short and about appearance rather than correctness.
