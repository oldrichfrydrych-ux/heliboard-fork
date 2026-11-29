# Snippet Suggestion Chip Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** While a trigger is being typed, the matching snippet appears in the suggestion strip with the snippets icon, and tapping it inserts the expansion.

**Architecture:** The chip is an *external suggestion view* — the mechanism `SuggestionStripView.setExternalSuggestionView` already provides and the clipboard suggestion already uses — so the suggestion and autocorrect pipeline is not touched at all. Which snippet to offer is decided by a pure object; the view is built the way `ClipboardHistoryManager.getClipboardSuggestionView` builds its own; tapping calls the `LatinIME.insertSnippet` that the snippets panel already established and tested.

**Tech Stack:** Kotlin, Android views, JUnit 4 + Robolectric 4.16.1.

**Spec:** `docs/superpowers/specs/2026-11-29-suggestion-chip-design.md`.

## Global Constraints

- **No `INTERNET` permission, ever.**
- **`// SPDX-License-Identifier: GPL-3.0-only` as the first line of every new file.**
- New code in `helium314/keyboard/expander/chip/`; the only upstream file edited is `LatinIME.java`, which gains one method and two call-site conditions.
- minSdk 21. No new dependencies.
- Nothing new runs on a keystroke that cannot produce a chip.

## Review Focus

- **A password field** must get no chip, unlike a tap in the panel: a chip appears unasked. (Test in Task 1 via the guard's own inputs; device check in Task 2.)
- **An exact match on an immediate trigger** must not show a chip for an expansion that is about to happen by itself. (Test in Task 1.)
- **The expander switched off** must produce no chip at all. (Test in Task 2's guard, device check.)
- **A chip left on screen after the word stops matching** would be worse than no chip: it would insert something unrelated. The strip is rebuilt on every suggestion update, so this is about the chip not surviving its own condition. (Device check in Task 2.)
- **A long expansion or a long trigger** must not stretch the strip or push the icon off it. (Test in Task 1 for the text; device check for the layout.)

---

### Task 1: Which snippet the chip offers

**Files:**
- Create: `app/src/main/java/helium314/keyboard/expander/chip/SnippetChip.kt`
- Test: `app/src/test/java/helium314/keyboard/expander/chip/SnippetChipTest.kt`

**Interfaces:**
- Consumes: `Snippet`, `TriggerMode` from `expander/Snippet.kt`; `SnippetPanel.PREVIEW_MAX_CHARS` and the preview rule from `expander/panel/SnippetPanel.kt` — reuse it, do not write a second one.
- Produces:
  - `object SnippetChip` with `fun match(query: String, snippets: List<Snippet>): Snippet?`
  - `fun labelFor(snippet: Snippet, resolve: (String) -> String): String`

- [ ] **Step 1: Write the failing tests**

```kotlin
class SnippetChipTest {
    private val plain: (String) -> String = { it }
    private val dk = Snippet(";dk", "Děkuji", TriggerMode.ON_DELIMITER)
    private val dnes = Snippet(";dnes", "{date}", TriggerMode.ON_DELIMITER)
    private val imm = Snippet(";ok", "Dobře", TriggerMode.IMMEDIATE)

    @Test fun aPrefixOfATriggerOffersThatSnippet() {
        assertEquals(dk, SnippetChip.match(";d", listOf(dk)))
        assertEquals(dk, SnippetChip.match(";", listOf(dk)))
    }

    @Test fun matchingIgnoresCase() {
        assertEquals(dk, SnippetChip.match(";D", listOf(dk)))
    }

    /** A chip is a completion, not a search: the panel is where `contains` belongs. */
    @Test fun aQueryInsideTheTriggerOffersNothing() {
        assertNull(SnippetChip.match("dk", listOf(dk)))
    }

    @Test fun anEmptyQueryOffersNothing() {
        assertNull(SnippetChip.match("", listOf(dk)))
    }

    @Test fun aQueryMatchingNothingOffersNothing() {
        assertNull(SnippetChip.match(";z", listOf(dk, dnes)))
    }

    /** The shortest trigger is the one you are closest to finishing. */
    @Test fun theShortestMatchingTriggerWins() {
        assertEquals(dk, SnippetChip.match(";d", listOf(dnes, dk)))
    }

    /** Review Focus: an immediate trigger typed in full is about to fire on its own. */
    @Test fun anExactImmediateTriggerOffersNothing() {
        assertNull(SnippetChip.match(";ok", listOf(imm)))
    }

    @Test fun anExactDelimiterTriggerStillOffersItself() {
        assertEquals(dk, SnippetChip.match(";dk", listOf(dk)))
    }

    @Test fun theLabelShowsTheTriggerAndWhatItInserts() {
        assertEquals(";dk → Děkuji", SnippetChip.labelFor(dk, plain))
    }

    @Test fun theLabelResolvesPlaceholders() {
        assertEquals(";dnes → Monday", SnippetChip.labelFor(dnes, { "Monday" }))
    }

    /** Review Focus: the strip is one line and narrow. */
    @Test fun theLabelIsCapped() {
        val long = Snippet(";x", "y".repeat(200), TriggerMode.ON_DELIMITER)
        assertTrue(SnippetChip.labelFor(long, plain).length <= 4 + SnippetPanel.PREVIEW_MAX_CHARS)
    }
}
```

- [ ] **Step 2: Run the tests and watch them fail**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.expander.chip.*' --rerun-tasks`
Expected: compilation failure — `SnippetChip` does not exist.

- [ ] **Step 3: Implement `SnippetChip` in `expander/chip/SnippetChip.kt`**

`match` returns null for a blank query; otherwise the snippets whose trigger `startsWith(query, ignoreCase = true)`, minus any whose trigger equals the query and whose mode is `IMMEDIATE`, taking the shortest trigger and the first on a tie. `labelFor` is the trigger, `" → "`, and the snippet's preview built by the same rule `SnippetPanel` uses — extract that rule rather than copying it.

- [ ] **Step 4: Run the tests and watch them pass**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.expander.*' --rerun-tasks`
Expected: BUILD SUCCESSFUL, and every expander test that existed before this plan still passes.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/expander app/src/test/java/helium314/keyboard/expander
git commit -m "feat(expander): choose which snippet the suggestion chip offers"
```

---

### Task 2: The chip in the strip

**Files:**
- Create: `app/src/main/java/helium314/keyboard/expander/chip/SnippetChipView.kt`
- Create: `app/src/main/res/layout/snippet_suggestion.xml`
- Modify: `app/src/main/java/helium314/keyboard/latin/LatinIME.java` — add `trySnippetSuggestion()`, and call it before `tryShowClipboardSuggestion()` at `setNeutralSuggestionStrip()` and at the auto-show-toolbar condition (`:912`)
- Modify: `app/src/main/res/values/strings.xml` — the chip's content description

**Interfaces:**
- Consumes: `SnippetChip.match`, `SnippetChip.labelFor` (Task 1); `TextExpanderController.panelQuery` via the existing `InputLogic.snippetQuery()`; `LatinIME.insertSnippet`; `SnippetStore.isEnabled`/`getAll`; `InputTypeUtils` for the password check; `KeyboardIconsSet.instance.getIconDrawable(ToolbarKey.SNIPPETS.name.lowercase())`; `SuggestionStripView.setExternalSuggestionView`.
- Produces: `fun snippetChipView(latinIME: LatinIME, parent: ViewGroup): View?` — null when there is nothing to offer — and `LatinIME.trySnippetSuggestion(): boolean`.

- [ ] **Step 1: Build the chip's view**

`snippet_suggestion.xml` is `clipboard_suggestion.xml` without the image and close views: a horizontal `LinearLayout` with one single-line, ellipsized, bold `TextView`. `snippetChipView` returns null unless the expander is enabled, the field is not a password field, and `SnippetChip.match` finds a snippet; otherwise it inflates the layout, sets the label from `SnippetChip.labelFor` with `resolvePlaceholders`, puts the snippets icon on the text with `setCompoundDrawablesRelative` scaled to `textView.lineHeight` as the clipboard chip does, applies `KeyboardTypeface` and the strip's colours, and sets a click listener calling `latinIME.insertSnippet`.

- [ ] **Step 2: Offer it to the strip**

`LatinIME.trySnippetSuggestion()` mirrors `tryShowClipboardSuggestion()`: returns false without a suggestion strip view, otherwise builds the chip, and on a non-null view calls `mSuggestionStripView.setExternalSuggestionView(view, false)` and returns true. Call it before `tryShowClipboardSuggestion()` in both places that method is consulted from `LatinIME`. Leave `InputLogic.java:1908` alone — that site is about beginning-of-sentence predictions, where no trigger is being typed.

- [ ] **Step 3: Build and install**

Run: `./gradlew installDebug`
Expected: BUILD SUCCESSFUL, "Installed on 1 device".

- [ ] **Step 4: Check it on the device**

With `;dk` → `Děkuji` and `;ok` → `Dobře` (immediate) stored: type `;` and then `;d` — the chip appears in the strip with the snippets icon, reading `;dk → Děkuji`; tap it and the expansion replaces `;d`. Type on to `;dz` — the chip goes. Type `;ok` in full — no chip, because it fires by itself. Backspace right after a tap restores `;d`. Open a password field and type `;d` — no chip. Turn the expander off in settings and type `;d` — no chip. Type an ordinary word — the strip shows dictionary suggestions as before, with no chip and no flicker.

- [ ] **Step 5: Run the whole expander suite**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.expander.*' --rerun-tasks`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 6: Commit**

```bash
git add app/src/main app/src/test
git commit -m "feat(expander): show a matching snippet in the suggestion strip"
```

---

## Self-review notes

- **Spec coverage:** the one binding sentence is covered by both tasks; the icon comes from the panel work, and "without remembering the exact abbreviation" is the prefix match.
- **Interfaces:** `match`/`labelFor` are produced by Task 1 and consumed by Task 2; everything else Task 2 consumes already exists and is tested.
- **Proportion:** two tasks, one new package, one upstream file. The chip is small because the panel work already paid for the icon, the insertion path and the query rule.
- **Untested by design:** the view and the two call sites. The device checklist in Task 2 is specific for that reason — and the last check on that list, an ordinary word still getting ordinary suggestions, is the one that would catch the chip hijacking the strip.
