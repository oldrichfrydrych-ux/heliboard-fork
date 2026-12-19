<!-- SPDX-License-Identifier: GPL-3.0-only -->
# Snippet from a clipboard entry (F8) — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A `+` at a clipboard history entry opens the new-snippet dialog with that entry's text
already in the expansion field.

**Architecture:** One fork-new object holds the text between the keyboard and the settings activity,
which share a process, and owns the rule for when the action is offered at all; every upstream file
gets a hook and no logic. The keyboard reuses `KeyCode.SETTINGS` to leave for settings, so
committing what is typed, hiding the keyboard and launching the activity are not re-implemented.

**Tech Stack:** Kotlin, Android views for the clipboard list, Compose for the settings screen,
Robolectric-free unit tests (`kotlin.test`).

**Spec:** `docs/superpowers/specs/2026-12-19-clip-to-snippet-design.md`

## Global Constraints

- No `INTERNET` permission, and nothing that needs the network.
- GPL-3.0 headers on new files; HeliBoard's notices untouched.
- New strings go to `values/strings.xml` and `values-en-rGB`, `-rAU`, `-rCA`, `-rIN` **only**. No
  Czech, no other locale, nothing in `fastlane/`.
- Upstream files take hooks, not logic (CLAUDE.md). The upstream files this touches are
  `clipboard_entry_key.xml`, `OnKeyEventListener.kt`, `ClipboardAdapter.kt`,
  `ClipboardHistoryView.kt`, `SettingsActivity.kt`, `SettingsNavHost.kt`.
- Clipboard text never travels in an `Intent` extra: `SettingsActivity` and `SettingsActivity2` are
  `exported="true"`.
- `./gradlew assembleDebug` and `./gradlew testRunTestsUnitTest -PtestBuildType=runTests
  -PskipNetworkTests` must both pass at the end of every task; the suite is 92 classes with zero
  failures before this plan starts.

## Review Focus

Inputs the spec implies and the obvious reading of it would not handle. Each is pinned by a test in
Task 1, which is why the rule and the holder are a pure object rather than code inside the adapter.

1. **A very long entry** (a pasted page) — handed over whole, not truncated; the user sees it in the
   field and decides.
2. **An entry that is only whitespace** — no action offered; a snippet of spaces is never wanted.
3. **An entry with a filename** (an image, with or without a label) — no action offered.
4. **The user opens the dialog and leaves without saving** — the next visit to settings must not
   find the text waiting; one read empties the holder.
5. **Two taps before settings opens** — the second text is the one that arrives, not both and not
   the first.

---

### Task 1: The holder and the offer rule

**Files:**
- Create: `app/src/main/java/helium314/keyboard/expander/ClipToSnippet.kt`
- Test: `app/src/test/java/helium314/keyboard/expander/ClipToSnippetTest.kt`

**Interfaces:**
- Consumes: nothing.
- Produces:
  - `object ClipToSnippet`
  - `fun offers(text: String?, filename: String?, expanderEnabled: Boolean): Boolean`
  - `fun offer(text: String)` — stores it for the next `take`; blank text is ignored
  - `fun take(): String?` — returns what was offered and empties the holder
  - `fun forget()` — empties the holder

- [ ] **Step 1: Write the failing tests**

```kotlin
class ClipToSnippetTest {
    @BeforeTest fun reset() = ClipToSnippet.forget()

    @Test fun `offers for a text entry when the expander is on`() =
        assertTrue(ClipToSnippet.offers("ahoj", null, true))

    @Test fun `does not offer when the expander is off`() =
        assertFalse(ClipToSnippet.offers("ahoj", null, false))

    @Test fun `does not offer for an entry with a filename`() =
        assertFalse(ClipToSnippet.offers("popisek", "clip_1.png", true))

    @Test fun `does not offer for an entry with no text`() =
        assertFalse(ClipToSnippet.offers(null, null, true))

    @Test fun `does not offer for an entry that is only whitespace`() =
        assertFalse(ClipToSnippet.offers("   \n ", null, true))

    @Test fun `take returns what was offered`() {
        ClipToSnippet.offer("ahoj")
        assertEquals("ahoj", ClipToSnippet.take())
    }

    @Test fun `take empties the holder`() {
        ClipToSnippet.offer("ahoj")
        ClipToSnippet.take()
        assertNull(ClipToSnippet.take())
    }

    @Test fun `take is null when nothing was offered`() = assertNull(ClipToSnippet.take())

    @Test fun `the second offer wins`() {
        ClipToSnippet.offer("první")
        ClipToSnippet.offer("druhý")
        assertEquals("druhý", ClipToSnippet.take())
        assertNull(ClipToSnippet.take())
    }

    @Test fun `a blank offer is ignored`() {
        ClipToSnippet.offer("   ")
        assertNull(ClipToSnippet.take())
    }

    @Test fun `a long entry is handed over whole`() {
        val long = "a".repeat(200_000)
        ClipToSnippet.offer(long)
        assertEquals(long, ClipToSnippet.take())
    }

    @Test fun `forget empties the holder`() {
        ClipToSnippet.offer("ahoj")
        ClipToSnippet.forget()
        assertNull(ClipToSnippet.take())
    }
}
```

- [ ] **Step 2: Run them and verify they fail**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests "*ClipToSnippetTest*"`
Expected: FAIL with "Unresolved reference 'ClipToSnippet'".

- [ ] **Step 3: Implement `ClipToSnippet`**

One `@Volatile private var pending: String?`, because it is written on the keyboard's thread and
read on the activity's. The KDoc says why the text does not go in an `Intent` (both settings
activities are `exported="true"`) and why `take` empties the holder (the clipboard text is held
only as long as it takes to open a dialog).

- [ ] **Step 4: Run them and verify they pass**

Run: the command from Step 2. Expected: PASS, 12 tests, 0 failures.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/expander/ClipToSnippet.kt \
        app/src/test/java/helium314/keyboard/expander/ClipToSnippetTest.kt
git commit -m "expander: hold a clipboard entry on its way to the snippet dialog"
```

---

### Task 2: The action at the entry

**Files:**
- Modify: `app/src/main/res/layout/clipboard_entry_key.xml`
- Modify: `app/src/main/java/helium314/keyboard/keyboard/clipboard/OnKeyEventListener.kt`
- Modify: `app/src/main/java/helium314/keyboard/keyboard/clipboard/ClipboardAdapter.kt`
- Modify: `app/src/main/java/helium314/keyboard/keyboard/clipboard/ClipboardHistoryView.kt`
- Modify: `app/src/main/res/values/strings.xml` and `values-en-rGB`, `-rAU`, `-rCA`, `-rIN`

**Interfaces:**
- Consumes: `ClipToSnippet.offers(text, filename, expanderEnabled)`, `ClipToSnippet.offer(text)`.
- Produces: `OnKeyEventListener.onSnippetFromClip(clipId: Long)`, and
  `ClipboardAdapter.snippetActionEnabled: Boolean` (default `false`), set by
  `ClipboardHistoryView.startClipboardHistory` from `SnippetStore.isEnabled(context)`.

- [ ] **Step 1: Add the icon to `clipboard_entry_key.xml`**

An `ImageView` with id `clipboard_entry_to_snippet`, last in the row, after the text column:
`layout_width="32dp"`, `layout_height="match_parent"`, `padding="7dp"`, `scaleType="fitCenter"`,
`contentDescription="@string/clipboard_entry_to_snippet"`, `visibility="gone"`.

- [ ] **Step 2: Add the string, in the five English files only**

`clipboard_entry_to_snippet` = `Save as snippet`.

- [ ] **Step 3: Add `onSnippetFromClip(clipId: Long)` to `OnKeyEventListener`**

- [ ] **Step 4: Wire the icon in `ClipboardAdapter`**

Add `var snippetActionEnabled = false`. In the view holder, find the icon, set its image to
`R.drawable.ic_plus` and its colour with `Settings.getValues().mColors.setColor(view,
ColorType.KEY_ICON)` beside the pin's own `setColor`, and give it an `OnClickListener` that calls
`keyEventListener.onSnippetFromClip(itemView.tag as Long)`. In `setContent`, its visibility is
`View.VISIBLE` when `ClipToSnippet.offers(entry.text, entry.filename, snippetActionEnabled)` and
`View.GONE` otherwise.

The listener goes on the icon, not the row, so the row's own click still pastes: a child that
handles a touch stops the parent's `OnTouchListener` from firing, which is also why tapping the
icon gives no key haptic.

- [ ] **Step 5: Implement the callback in `ClipboardHistoryView`**

`override fun onSnippetFromClip(clipId: Long)` reads the entry with
`clipboardHistoryManager.getHistoryEntryContent(clipId)`, returns if its `text` is null or blank,
otherwise calls `ClipToSnippet.offer(text)` and then
`keyboardActionListener.onCodeInput(KeyCode.SETTINGS, Constants.NOT_A_COORDINATE,
Constants.NOT_A_COORDINATE, false)` — the keyboard's own way out to settings
(`InputLogic.java:802`). In `startClipboardHistory`, set
`clipboardAdapter.snippetActionEnabled = SnippetStore.isEnabled(context)`, beside the other adapter
fields, so the flag is read once per opening rather than once per bound row.

- [ ] **Step 6: Build**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 7: Check the string landed in all five English files**

Run: `grep -c clipboard_entry_to_snippet app/src/main/res/values/strings.xml app/src/main/res/values-en-r{GB,AU,CA,IN}/strings.xml`
Expected: `1` for each of the five.

- [ ] **Step 8: Run the whole suite**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests`
Expected: every class `failures="0" errors="0"`.

- [ ] **Step 9: Commit**

```bash
git add app/src/main/res/layout/clipboard_entry_key.xml \
        app/src/main/java/helium314/keyboard/keyboard/clipboard/ \
        app/src/main/res/values/strings.xml app/src/main/res/values-en-rGB/strings.xml \
        app/src/main/res/values-en-rAU/strings.xml app/src/main/res/values-en-rCA/strings.xml \
        app/src/main/res/values-en-rIN/strings.xml
git commit -m "clipboard: offer a snippet at a text entry"
```

---

### Task 3: The dialog, pre-filled

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/settings/SettingsActivity.kt`
- Modify: `app/src/main/java/helium314/keyboard/settings/SettingsNavHost.kt`
- Modify: `app/src/main/java/helium314/keyboard/settings/screens/ExpanderScreen.kt`

**Interfaces:**
- Consumes: `ClipToSnippet.take(): String?`.
- Produces: `SettingsNavHost(onClickBack, startDestination, newSnippetText: String? = null)` and
  `ExpanderScreen(onClickBack, newSnippetText: String? = null)`.

- [ ] **Step 1: Take the text in `SettingsActivity.onCreate`**

Read it once into a local `val` beside `spellchecker`, before `cv.setContent`, so the holder is
empty from then on however the composition goes. Where `SettingsNavHost(onClickBack = ...)` is
called, pass `startDestination = SettingsDestination.Expander` and `newSnippetText = <that val>`
when it is not null, and nothing extra when it is.

Threading it through as a parameter rather than having `ExpanderScreen` read the holder itself:
two visible lines in an upstream file, against a side effect hidden inside a composable that runs
again on every activity rebuild.

- [ ] **Step 2: Thread it through `SettingsNavHost`**

Add the parameter and pass it to `ExpanderScreen` in the `SettingsDestination.Expander`
`composable`.

- [ ] **Step 3: Open the dialog pre-filled in `ExpanderScreen`**

Add the parameter; `showAdd` starts as `newSnippetText != null`, and the add dialog is built with
`Snippet("", newSnippetText ?: "")`. The dialog's own fields are already `rememberSaveable`, so a
rotation keeps what the user has typed even though the holder is long empty.

- [ ] **Step 4: Build**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Run the whole suite**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests`
Expected: every class `failures="0" errors="0"`.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/helium314/keyboard/settings/
git commit -m "settings: open the new-snippet dialog with a clipboard entry in it"
```

This task has no test of its own: the project has no Compose test dependencies
(`app/build.gradle.kts:319-329`), and these three changes are all Compose. Task 1 covers the rule
and the holder; the dialog itself is Task 4.

---

### Task 4: On the phone

Not runnable from a container: it needs the machine with the debug keystore. Build `optimized`,
install over the existing build, and check:

- [ ] A text entry in the clipboard history shows the `+`; an image entry does not.
- [ ] With the expander switched off (Text expander → menu → Disable), no entry shows it.
- [ ] Tapping it closes the keyboard and opens Text expander with the new-snippet dialog over it,
      the text already in the expansion field.
- [ ] Saving with a trigger creates a snippet that expands in a text field.
- [ ] Cancelling saves nothing, and the clipboard entry is still there.
- [ ] Leaving settings and opening them again from the toolbar shows no dialog.
- [ ] Tapping the row itself still pastes, and a long press still pins.
- [ ] A long entry (a pasted page) arrives whole and the dialog scrolls.
