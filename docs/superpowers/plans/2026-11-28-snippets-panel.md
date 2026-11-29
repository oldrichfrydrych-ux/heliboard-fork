# Snippets Panel Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A keyboard panel, opened from a toolbar key beside the clipboard one, that lists the user's snippets and inserts one when tapped.

**Architecture:** A third `LayoutDirective.Utility` panel, built from the same parts as the clipboard panel — a `ViewStub` in `main_keyboard_frame.xml`, a `LinearLayout` subclass holding a `RecyclerView` and the shared bottom row — so it inherits the keyboard's sizing, the theme's panel colours, one-handed mode and the sheet-raise animation. All decisions (which snippets to show, what an insertion replaces) live in a pure object in `expander/panel/`; the insertion itself is performed by `InputLogic`, through the same code the immediate-trigger path uses, so there is exactly one way a snippet reaches the field.

**Tech Stack:** Kotlin, Android views (not Compose — this is inside the keyboard window), `RecyclerView` with `StaggeredGridLayoutManager`, JUnit 4 + Robolectric 4.16.1.

**Spec:** `docs/superpowers/specs/2026-11-28-snippets-panel-design.md` (which quotes the feature spec's one binding sentence and records the calls made for everything it leaves open).

## Global Constraints

- **No `INTERNET` permission, ever.** Snippets stay on the device.
- **Every new file carries `// SPDX-License-Identifier: GPL-3.0-only` as its first line.**
- **New code lives in `helium314/keyboard/expander/panel/`.** Edits to upstream files are registration only — a constant, an enum case, a `when` branch, a `ViewStub` — so `git merge upstream/main` stays mergeable.
- minSdk 21. No new dependencies.
- The panel costs nothing while closed: no keystroke-time work, no listener, no extra read.
- `applicationId` is `cz.olda.keyboard`, display name "Olda Keyboard". Never revert these.

## Review Focus

- **The panel opened on a locked device** would show the user's personal text on a lock screen. `KeyCode.isIsBlockedWhenLocked` is how the clipboard panel prevents exactly this; snippets need the same. (Test in Task 3.)
- **An empty store, or a query matching nothing** must say so rather than show an empty box. (Logic tested in Task 1, copy on the device checklist.)
- **A snippet whose expansion is long or spans several lines** must not stretch a row to fill the panel. The preview is one line and capped. (Test in Task 1.)
- **A tap in a password field** inserts, unlike an automatic expansion, which is refused. A deliberate tap is not the mistake the refusal exists to prevent, and refusing it silently would look broken. (Test in Task 2.)
- **`{clipboard}` in a preview with an empty clipboard** must render as empty, not crash or show a placeholder literal. (Test in Task 1.)

---

### Task 1: The decision layer

**Files:**
- Create: `app/src/main/java/helium314/keyboard/expander/panel/SnippetPanel.kt`
- Test: `app/src/test/java/helium314/keyboard/expander/panel/SnippetPanelTest.kt`

**Interfaces:**
- Consumes: `Snippet`, `TriggerMode` from `expander/Snippet.kt`; `ImmediateExpansion` and `ExpanderEngine.expansionOf` from `expander/ExpanderEngine.kt`; `CURSOR_MARKER` from `expander/Placeholders.kt`.
- Produces:
  - `data class PanelRow(val snippet: Snippet, val preview: String)`
  - `object SnippetPanel` with
    `fun query(textBeforeCursor: CharSequence): String`,
    `fun rows(snippets: List<Snippet>, query: String, resolve: (String) -> String): List<PanelRow>`,
    `fun insertionFor(snippet: Snippet, query: String, composingLength: Int, resolve: (String) -> String): ImmediateExpansion`
  - `const val PREVIEW_MAX_CHARS = 80`, `const val QUERY_MAX_CHARS = 32`

- [ ] **Step 1: Write the failing tests**

```kotlin
class SnippetPanelTest {
    private val plain: (String) -> String = { it }
    private val dk = Snippet(";dk", "Děkuji", TriggerMode.IMMEDIATE)
    private val adr = Snippet(";adr", "my address", TriggerMode.ON_DELIMITER)

    @Test fun theQueryIsTheWordBeforeTheCursor() {
        assertEquals(";d", SnippetPanel.query("hello ;d"))
    }

    @Test fun thereIsNoQueryAfterASpace() {
        assertEquals("", SnippetPanel.query("hello "))
        assertEquals("", SnippetPanel.query(""))
    }

    @Test fun theQueryStopsAtAnyWhitespace() {
        assertEquals(";d", SnippetPanel.query("line\n;d"))
        assertEquals(";d", SnippetPanel.query("a\t;d"))
    }

    /** A long run of non-whitespace is not a trigger anybody typed; it is a URL or a paste. */
    @Test fun theQueryIsCapped() {
        assertEquals(SnippetPanel.QUERY_MAX_CHARS, SnippetPanel.query("x".repeat(100)).length)
    }

    @Test fun anEmptyQueryShowsEverySnippet() {
        assertEquals(listOf(dk, adr), SnippetPanel.rows(listOf(dk, adr), "", plain).map { it.snippet })
    }

    @Test fun aQueryMatchesTheTriggerOrTheExpansionIgnoringCase() {
        assertEquals(listOf(dk), SnippetPanel.rows(listOf(dk, adr), ";D", plain).map { it.snippet })
        assertEquals(listOf(adr), SnippetPanel.rows(listOf(dk, adr), "ADDRESS", plain).map { it.snippet })
    }

    @Test fun aQueryMatchingNothingGivesNoRows() {
        assertEquals(emptyList(), SnippetPanel.rows(listOf(dk, adr), "zzz", plain))
    }

    @Test fun rowsKeepTheStoreOrder() {
        assertEquals(listOf(adr, dk), SnippetPanel.rows(listOf(adr, dk), "", plain).map { it.snippet })
    }

    @Test fun aPreviewHasItsPlaceholdersResolved() {
        val s = Snippet(";d", "on {date}", TriggerMode.ON_DELIMITER)
        assertEquals("on Monday", SnippetPanel.rows(listOf(s), "", { it.replace("{date}", "Monday") }).single().preview)
    }

    /** Review Focus: an empty clipboard resolves to nothing, and the row still renders. */
    @Test fun aPreviewOfAnEmptyPlaceholderIsEmpty() {
        val s = Snippet(";c", "{clipboard}", TriggerMode.ON_DELIMITER)
        assertEquals("", SnippetPanel.rows(listOf(s), "", { "" }).single().preview)
    }

    /** Review Focus: a long or multi-line expansion must not stretch a row. */
    @Test fun aPreviewIsOneLineAndCapped() {
        val s = Snippet(";l", "first\nsecond", TriggerMode.ON_DELIMITER)
        assertEquals("first second", SnippetPanel.rows(listOf(s), "", plain).single().preview)
        val long = Snippet(";x", "y".repeat(200), TriggerMode.ON_DELIMITER)
        assertEquals(SnippetPanel.PREVIEW_MAX_CHARS, SnippetPanel.rows(listOf(long), "", plain).single().preview.length)
    }

    @Test fun aPreviewNeverShowsTheCursorMarker() {
        val s = Snippet(";z", "Dear {cursor}, bye", TriggerMode.ON_DELIMITER)
        assertFalse(SnippetPanel.rows(listOf(s), "", { it.replace("{cursor}", CURSOR_MARKER) })
            .single().preview.contains(CURSOR_MARKER))
    }

    @Test fun anInsertionReplacesExactlyTheQuery() {
        val i = SnippetPanel.insertionFor(dk, ";d", composingLength = 0, plain)
        assertEquals("Děkuji", i.text)
        assertEquals(2, i.committedToReplace)
        assertEquals(0, i.composingToReplace)
    }

    @Test fun anInsertionSplitsTheQueryIntoComposingAndCommitted() {
        // ";d" with "d" still composing: one committed character, one composing
        val i = SnippetPanel.insertionFor(dk, ";d", composingLength = 1, plain)
        assertEquals(1, i.composingToReplace)
        assertEquals(1, i.committedToReplace)
    }

    @Test fun anInsertionWithNoQueryReplacesNothing() {
        val i = SnippetPanel.insertionFor(dk, "", composingLength = 0, plain)
        assertEquals(0, i.committedToReplace)
        assertEquals(0, i.composingToReplace)
    }

    @Test fun anInsertionCarriesTheCursorOffset() {
        val s = Snippet(";z", "Dear {cursor}, bye", TriggerMode.ON_DELIMITER)
        val i = SnippetPanel.insertionFor(s, "", 0, { it.replace("{cursor}", CURSOR_MARKER) })
        assertEquals("Dear , bye", i.text)
        assertEquals(5, i.cursorOffsetFromEnd)
    }
}
```

- [ ] **Step 2: Run the tests and watch them fail**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.expander.panel.*' --rerun-tasks`
Expected: compilation failure — `SnippetPanel` does not exist.

- [ ] **Step 3: Implement `SnippetPanel` in `expander/panel/SnippetPanel.kt`**

`query` takes the trailing run of non-whitespace characters, capped to the last `QUERY_MAX_CHARS`. `rows` filters on `trigger.contains(query, true) || expansion.contains(query, true)` — the same rule `ExpanderScreen`'s search uses — keeping the given order, and builds each preview by resolving, stripping `CURSOR_MARKER`, replacing any whitespace run with a single space, and taking the first `PREVIEW_MAX_CHARS`. `insertionFor` resolves, splits the result with `ExpanderEngine.expansionOf`, and sets `composingToReplace = minOf(query.length, composingLength)` with `committedToReplace = query.length - composingToReplace`, exactly as `immediateMatch` does.

- [ ] **Step 4: Run the tests and watch them pass**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.expander.panel.*' --rerun-tasks`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/expander/panel app/src/test/java/helium314/keyboard/expander/panel
git commit -m "feat(expander): decide what the snippets panel shows and inserts"
```

---

### Task 2: Inserting a snippet through the input pipeline

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/expander/TextExpanderController.kt`
- Modify: `app/src/main/java/helium314/keyboard/latin/inputlogic/InputLogic.java`
- Modify: `app/src/main/java/helium314/keyboard/latin/LatinIME.java`
- Test: `app/src/test/java/helium314/keyboard/expander/ExpanderInputLogicTest.kt`

**Interfaces:**
- Consumes: `SnippetPanel.query`, `SnippetPanel.insertionFor` (Task 1); `TextExpanderController`'s existing private `remember`, `resolvePlaceholders`, and `InputLogic`'s existing `tryImmediateExpansion` as the model to follow.
- Produces:
  - `TextExpanderController.panelInsertion(connection: RichInputConnection, composingWord: String, snippet: Snippet, context: Context): ImmediateExpansion?` — `@JvmStatic`
  - `InputLogic.insertSnippet(Snippet snippet)` — public
  - `LatinIME.insertSnippet(Snippet snippet)` — public, forwards to `mInputLogic`
- Deliberately **not** guarded by `isPasswordField`: see Review Focus.

- [ ] **Step 1: Write the failing tests**

Added to the existing `ExpanderInputLogicTest`, which already drives real input through `LatinIME` and checks the connection's caches and the personal dictionary after every keystroke.

```kotlin
@Test fun insertingFromThePanelWithNothingTypedAppendsTheExpansion() {
    val s = Snippet(";dk", "Děkuji", TriggerMode.IMMEDIATE)
    snippet(s.trigger, s.expansion, s.mode)
    insertSnippet(s)
    assertEquals("Děkuji", text)
    assertEquals(6, cursor)
}

@Test fun insertingFromThePanelReplacesTheHalfTypedTrigger() {
    val s = Snippet(";dkx", "Děkuji", TriggerMode.ON_DELIMITER)
    snippet(s.trigger, s.expansion, s.mode)
    chainInput(";d")
    insertSnippet(s)
    assertEquals("Děkuji", text)
}

@Test fun insertingFromThePanelKeepsTheTextBeforeTheQuery() {
    val s = Snippet(";dkx", "Děkuji", TriggerMode.ON_DELIMITER)
    snippet(s.trigger, s.expansion, s.mode)
    chainInput("ahoj ;d")
    insertSnippet(s)
    assertEquals("ahoj Děkuji", text)
}

@Test fun insertingFromThePanelHonoursTheCursorPlaceholder() {
    val s = Snippet(";zj", "Dear {cursor}, bye", TriggerMode.ON_DELIMITER)
    snippet(s.trigger, s.expansion, s.mode)
    insertSnippet(s)
    assertEquals("Dear , bye", text)
    assertEquals(5, cursor)
}

@Test fun backspaceAfterAPanelInsertionRestoresWhatWasTyped() {
    val s = Snippet(";dkx", "Děkuji", TriggerMode.ON_DELIMITER)
    snippet(s.trigger, s.expansion, s.mode)
    chainInput(";d")
    insertSnippet(s)
    functionalKeyPress(KeyCode.DELETE)
    assertEquals(";d", text)
}

@Test fun aPanelInsertionDoesNotLearnAnything() {
    val s = Snippet(";dk", "Děkuji", TriggerMode.IMMEDIATE)
    snippet(s.trigger, s.expansion, s.mode)
    insertSnippet(s)
    input(' ')
    assertEquals("", lastAddedWord)
}

/** Review Focus: an automatic expansion is refused in a password field; a tap is not. */
@Test fun insertingFromThePanelWorksInAPasswordField() {
    val s = Snippet(";dk", "Děkuji", TriggerMode.IMMEDIATE)
    snippet(s.trigger, s.expansion, s.mode)
    setInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
    insertSnippet(s)
    assertEquals("Děkuji", text)
}
```

Two helpers go in the test's helper section: `insertSnippet(s: Snippet)` calls `latinIME.insertSnippet(s)` then `handleMessages()` and `checkConnectionConsistency()`; `setInputType(inputType: Int)` sets `ShadowInputMethodService.currentInputType` and calls `setText(text)` to apply it, as `InputLogicTest` does.

- [ ] **Step 2: Run the tests and watch them fail**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.expander.ExpanderInputLogicTest' --rerun-tasks`
Expected: compilation failure — `LatinIME.insertSnippet` does not exist.

- [ ] **Step 3: Implement the three methods**

`panelInsertion` reads the text before the cursor (the controller's existing `MAX_LOOKBACK`), derives the query with `SnippetPanel.query`, calls `SnippetPanel.insertionFor` with `composingWord.length` and `resolvePlaceholders`, records the result for revert with the query as the trigger, and returns it; it returns null only when the store is disabled, and swallows any `Throwable` after logging, as its neighbours do. `InputLogic.insertSnippet` performs the returned value through exactly the same sequence `tryImmediateExpansion` uses — discard the composing text, reset the composer, delete the committed part, commit, place the cursor, call `TextExpanderController.expansionApplied` — and requests a shift update. Extract that sequence into one private method used by both rather than writing it twice. `LatinIME.insertSnippet` forwards to `mInputLogic.insertSnippet`.

- [ ] **Step 4: Run the tests and watch them pass**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.expander.*' --rerun-tasks`
Expected: BUILD SUCCESSFUL, and the expander tests that existed before this plan still pass.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/expander app/src/main/java/helium314/keyboard/latin app/src/test/java/helium314/keyboard/expander
git commit -m "feat(expander): insert a snippet chosen from the panel"
```

---

### Task 3: The panel, and registering it as a keyboard layout

**Files:**
- Create: `app/src/main/java/helium314/keyboard/expander/panel/SnippetsPanelView.kt`
- Create: `app/src/main/java/helium314/keyboard/expander/panel/SnippetsAdapter.kt`
- Create: `app/src/main/res/layout/snippets_panel_view.xml`
- Create: `app/src/main/res/layout/snippet_entry_key.xml`
- Modify: `app/src/main/java/helium314/keyboard/keyboard/internal/keyboard_parser/floris/KeyCode.kt`
- Modify: `app/src/main/java/helium314/keyboard/keyboard/internal/LayoutDirective.java:32-39`
- Modify: `app/src/main/java/helium314/keyboard/keyboard/internal/KeyboardState.kt`
- Modify: `app/src/main/java/helium314/keyboard/keyboard/KeyboardSwitcher.kt`
- Modify: `app/src/main/java/helium314/keyboard/keyboard/internal/KeyboardIconsSet.kt:120-145`
- Modify: `app/src/main/java/helium314/keyboard/latin/utils/ToolbarUtils.kt:64-99,121-138`
- Modify: `app/src/main/res/layout/main_keyboard_frame.xml`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/test/java/helium314/keyboard/expander/panel/SnippetPanelKeyCodeTest.kt`

**Interfaces:**
- Consumes: `SnippetPanel.rows` (Task 1); `SnippetStore.getAll`; `resolvePlaceholders`.
- Produces:
  - `KeyCode.SNIPPETS = -214`
  - `ToolbarKey.SNIPPETS`
  - `LayoutDirective.Utility.SNIPPETS`, `KeyboardState.Mode.SNIPPETS`
  - `KeyboardState.SwitchActions.setSnippetsKeyboard()`
  - `KeyboardSwitcher.setSnippetsKeyboard()`, `KeyboardSwitcher.isShowingSnippetsPanel`
  - `SnippetsPanelView.start(keyVisualAttr: KeyVisualAttributes?, editorInfo: EditorInfo, listener: KeyboardActionListener)` and `SnippetsPanelView.stop()`
  - `SnippetsAdapter(onTapped: (Snippet) -> Unit)` with `var rows: List<PanelRow>`

- [ ] **Step 1: Write the failing test**

```kotlin
/** Review Focus: snippets are personal text, so the panel must not open on a lock screen —
 *  the same reason the clipboard panel is blocked there. */
class SnippetPanelKeyCodeTest {
    @Test fun thePanelIsBlockedWhenTheDeviceIsLocked() {
        assertTrue(KeyCode.isIsBlockedWhenLocked(KeyCode.SNIPPETS))
    }
}
```

- [ ] **Step 2: Run it and watch it fail**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.expander.panel.*' --rerun-tasks`
Expected: compilation failure — `KeyCode.SNIPPETS` does not exist.

- [ ] **Step 3: Add the key code and the layout directive**

`SNIPPETS = -214` in the `IME_UI_MODE_*` block beside `CLIPBOARD`; add it to `checkAndConvertCode`'s working list so it can be put on a custom layout, and to `isIsBlockedWhenLocked`. Add `Mode.SNIPPETS` with its `directive()` branch returning `Utility.SNIPPETS`, and `Utility.SNIPPETS(KeyboardState.Mode.SNIPPETS)`.

- [ ] **Step 4: Run the test and watch it pass**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.expander.panel.*' --rerun-tasks`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Wire the toolbar key**

Add `SNIPPETS` to the `ToolbarKey` enum, `SNIPPETS -> KeyCode.SNIPPETS` to `getCodeForToolbarKey`, a branch to `getCodeForToolbarKeyLongClick` (`KeyCode.SETTINGS`, so a long press opens the snippet settings), `SNIPPETS` to `defaultToolbarPref`'s enabled list so it appears without the user hunting for it, `ToolbarKey.SNIPPETS -> R.drawable.ic_edit` in `KeyboardIconsSet` (a dedicated icon is a follow-up, not this plan), and a `snippets` string for the content description. The `when` in `getCodeForToolbarKey` is exhaustive, so the compiler finds every site that needs a branch.

- [ ] **Step 6: Add the panel's view, adapter and layouts**

`SnippetsPanelView` mirrors `ClipboardHistoryView`: a `LinearLayout` with the clipboard view's style attribute, `onMeasure` returning `ResourceUtils.getKeyboardWidth`/`getSecondaryKeyboardHeight`, a `RecyclerView` sized by a `ClipboardLayoutParams`, a placeholder `TextView` shown when there are no rows, and a bottom row built with `KeyboardLayoutSet.Builder.buildEmojiClipBottomRow` and `KeyboardElement.CLIPBOARD_BOTTOM_ROW`. `start` reads `SnippetStore.getAll`, builds rows with an empty query for now, and applies `KeyDrawParams` colours and typeface as the clipboard view does. Row layout and spacing are the builder's to choose; the row shows the trigger and the preview.

- [ ] **Step 7: Register the panel in the switcher**

A `ViewStub` named `snippets_panel` in `main_keyboard_frame.xml` pointing at `@layout/snippets_panel_view`; the matching inflating getter and backing field in `KeyboardSwitcher` beside `clipboardHistoryView`; `isShowingSnippetsPanel`; the panel added to the `currentUtilityView` and `KeyboardSwitchState` expressions at `KeyboardSwitcher.kt:106-120`; `isGone = true` and `stop()` alongside every place the clipboard panel is hidden or deallocated; `setSnippetsKeyboard()` as a public function delegating to `state.setLayout(LayoutDirective.Utility.SNIPPETS)` and as the `SwitchActions` implementation, which shows the view and calls `raiseSheet`. Change `raiseSheet`'s `strip` parameter to `View?` — it was added by the motion work, so it is ours — and pass `null` for this panel, which has no strip.

- [ ] **Step 8: Build, install and check on the device**

Run: `./gradlew installDebug`
Expected: BUILD SUCCESSFUL, "Installed on 1 device".

Then, on the phone: the snippets key is in the toolbar; tapping it opens a panel listing every snippet with its expansion; the panel's colours match the clipboard panel's in both light and dark; it slides in like the other sheets; the `ALPHA` key in the bottom row returns to typing; with no snippets stored the placeholder shows instead of an empty box; the panel is the same height as the clipboard panel in one-handed mode and after a rotation; and the key does nothing on the lock screen.

- [ ] **Step 9: Commit**

```bash
git add app/src/main app/src/test
git commit -m "feat(expander): add the snippets panel as a keyboard layout"
```

---

### Task 4: Tapping a row, and narrowing the list to what was typed

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/expander/panel/SnippetsPanelView.kt`
- Modify: `app/src/main/java/helium314/keyboard/expander/panel/SnippetsAdapter.kt`
- Modify: `app/src/main/java/helium314/keyboard/keyboard/KeyboardSwitcher.kt`

**Interfaces:**
- Consumes: `SnippetPanel.query`, `SnippetPanel.rows` (Task 1); `LatinIME.insertSnippet` (Task 2); `SnippetsPanelView.start`, `SnippetsAdapter` (Task 3).
- Produces: `SnippetsPanelView.start` gains a `latinIME: LatinIME` parameter, passed from `KeyboardSwitcher.setSnippetsKeyboard` the way the clipboard panel is passed `latinIME.clipboardHistoryManager`.

- [ ] **Step 1: Filter the list by the word before the cursor**

`start` reads the text before the cursor from the input connection, derives the query with `SnippetPanel.query`, and builds its rows with it. The panel's header shows the query when there is one, and the placeholder says nothing matched when the query excluded everything — distinct from the empty-store copy from Task 3.

- [ ] **Step 2: Insert on tap**

The adapter's tap callback calls `latinIME.insertSnippet(snippet)`, then returns to the alpha keyboard by the same route the clipboard panel takes after inserting an entry (`keyboardActionListener.onCodeInput(KeyCode.ALPHA, …)`), so the user is back where they type.

- [ ] **Step 3: Build and install**

Run: `./gradlew installDebug`
Expected: BUILD SUCCESSFUL, "Installed on 1 device".

- [ ] **Step 4: Check the whole feature on the device**

With `;dk` → `Děkuji` and `;zj` → `Dear {cursor}, bye` stored: open the panel with nothing typed and tap `;dk` — `Děkuji` appears and the keyboard returns to letters; backspace once restores nothing typed, i.e. removes it. Type `;d`, open the panel — only matching snippets show and the header says `;d`; tap one and `;d` is replaced, not appended. Type `zzz`, open the panel — the no-match copy shows. Tap `;zj` — the cursor lands inside the inserted text. Type a word, open the panel, tap a snippet, then type on: no stray text and no crash. Open the panel in a password field and tap a snippet: it inserts.

- [ ] **Step 5: Run the whole expander suite**

Run: `./gradlew testDebugUnitTest --tests 'helium314.keyboard.expander.*' --rerun-tasks`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 6: Commit**

```bash
git add app/src/main
git commit -m "feat(expander): tap a snippet to insert it, filtered by what was typed"
```

---

## Self-review notes

- **Spec coverage:** the one binding sentence is covered by Tasks 3 (panel, toolbar, tap-insert surface) and 4 (search, insertion). The design doc's non-goals are deliberately absent.
- **Interfaces:** `ImmediateExpansion` is produced by Task 1 and performed by Task 2; `SnippetPanel.rows`/`query` by Task 1 and consumed by Task 4; `insertSnippet` by Task 2 and called by Task 4. Names match across tasks.
- **Proportion:** the plan is longer than the design doc because the registration points are many and small; every one of them is named rather than described, and no task carries a function body the signature and tests already determine.
- **Untested by design:** everything inside a view. The project has no instrumentation or Compose UI test setup, so the panel's appearance and behaviour are verified by the device checklists in Tasks 3 and 4. That is the weakest part of this plan, and the reason the checklists are specific.
