# Toolbar, panels and the snippet editor: implementation plan

**Goal:** Build the design approved on 2026-12-31.
**Architecture:** More is a mode of `KeyboardState` like the snippets panel. The strips of the panels
share `panel/PanelHeader`. Rules live in objects without Android types, views only draw.
**Tech stack:** Kotlin, Java, Android views, Compose Material 3, Robolectric.
**Spec:** `docs/superpowers/specs/2026-12-31-toolbar-panels-design.md`

## Global constraints

- No `INTERNET`; strings in `strings_tactus.xml` (`values`, `values-cs`); nothing is committed.
- Every tap target at least 48 dp wide.

## Review focus

- A toolbar with fewer than six keys, or none: More still shows, moving a key still works.
- Undo after the same text was copied again: no double entry.
- Retention saved as 121 still means "never"; any other saved number keeps its meaning in minutes.
- A sentence with "31. 12." or an abbreviation in it is not cut there.
- Backspace right after a chip removes the chip, not its last brace.

## Tasks

- [ ] **1 Toolbar.** `toolbar/ToolbarPlaces.kt`: `onStrip(enabled)`, `behindMore(pref)`,
  `moveToStrip(pref, key)`, `newOrderOnce(pref)`; `toolbar/MorePanelView.kt`; `panel/PanelHeader.kt`;
  `KeyCode.TOOLBAR_MORE`; icons. Tests: `toolbar/ToolbarPlacesTest`, `toolbar/MorePanelTest`.
- [ ] **2 Clipboard.** `clipboard/RemovedClips.kt`: `hold(entries)`, `putBack()`, `forget()`;
  `clipboard/UndoBar.kt`; `clipboard/ClipAge.kt`; `clipboard/ClipRetention.kt`. Tests: `RemovedClipsTest`,
  `ClipAgeTest`, `ClipRetentionTest`.
- [ ] **3 Snippets panel.** Strip, rows, pencil; `expander/SnippetRequest` in `ClipToSnippet`. Tests:
  `SnippetsPanelRowsTest`, `ClipToSnippetTest`.
- [ ] **4 Edit text.** `textedit/Sentence.kt`: `sentenceAt(text, cursor): IntRange?`. Tests:
  `SentenceTest`, `TextEditRowTest`.
- [ ] **5 Editor.** `expander/editor/`: `Chips.kt`, `ChipText.kt`, `SnippetPreview.kt`,
  `InsertDialogs.kt`, `SnippetEditor.kt`. Tests: `ChipsTest`, `SnippetPreviewTest`, `SnippetEditorTest`.
- [ ] **6 Whole suite, lint, build, emulator.**
