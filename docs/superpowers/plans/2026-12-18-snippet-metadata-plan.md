# F6 — plan

Design: `docs/superpowers/specs/2026-12-18-snippet-metadata-design.md`, approved 2026-12-18.
Branch `feat/snippet-metadata` from main. No upstream files.

## 1. `expander/Snippet.kt` — two fields

`name: String = ""` and `folder: String = ""`, both defaulted, which is what lets an old stored
string read back unchanged — the mechanism `mode` already relies on.

## 2. `expander/SnippetUsage.kt` — new

```kotlin
@Serializable data class Usage(val count: Int = 0, val lastUsed: Long = 0)
```

In memory while typing, written when the input finishes:

- `onExpanded(trigger)` — increments a pending delta, no I/O. Called from
  `TextExpanderController.remember`, the one point all three expansion paths go through.
- `flush(context)` — merges the pending deltas into the file and clears them.
- `read(context)` — the merged view for the panel.
- `rename(context, from, to)`, `forget(context, trigger)` — for `SnippetStore`.
- `merged(stored, delta)` — pure, so the merge is testable without a device.

A file in the device-protected files directory, not a preference: a preference write per expansion
would push F1's automatic backup back for as long as anyone kept using snippets.

Keys are triggers lowercased.

## 3. `expander/SnippetStore.kt` — usage follows the snippet

`upsert` carries the count across a renamed trigger; `delete` drops it. Both already have what they
need, so this is two calls, not new bookkeeping.

## 4. `expander/panel/SnippetPanel.kt` — order and folder

Two pure functions, so the ordering is testable on its own, and `rows` composes them:

- `ordered(snippets, usage)` — most used, then most recently used, then trigger. The tie-breaks are
  the point: a fresh install has every count at zero and the list would otherwise shuffle between
  openings.
- `inFolder(snippets, folder)` — empty folder means everything.
- `folders(snippets)` — what the chip row shows, sorted, blank excluded.

## 5. The view and the editor

- `panel/SnippetsPanelView.kt` — a row of folder chips above the list, "all" first. Untestable here;
  the project has no way to test a view, which is why everything above is pure.
- `settings/screens/ExpanderScreen.kt` — name and folder in the editor dialog.

## 6. Tests, red first

- **the assignment's explicit one**: a literal `[{"trigger":";adr","expansion":"Nová 1, Praha"}]`
  decodes to an on-delimiter snippet with no name and no folder
- a named, foldered snippet survives a round trip
- expanding does not touch the snippet store: the raw preference string is unchanged afterwards
- `merged` adds a delta to a stored count and keeps the later timestamp
- usage survives a renamed trigger, and is dropped by a delete
- `ordered`: by count, then last used, then trigger
- two unused snippets keep a stable order
- `inFolder`, and no folder meaning everything
- `folders` ignores the blank one
- a query and a folder together

## 7. Then

Suite, `assembleOptimized`, PR, Czech report, phone check on Olda's word.
