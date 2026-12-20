<!-- SPDX-License-Identifier: GPL-3.0-only -->
# Snippet import and export (F9) — design

**Date:** 2026-12-19  **Size:** small change (short design; no builder check — the plan follows in
the same session and carries its own self-review)

## Intent

Assignment item F9, in full: *"Import a export snippetů. Vlastní soubor JSON tam i zpět; při importu
řešit duplicitní zkratky stejně jako v položce 2.2 a vypsat přeskočené záznamy. Import z espanso jen
pro základní dvojice zkratka a text. Knihovna pro YAML potřebuje souhlas."*

Snippets are already carried by the settings backup, because they live in the preferences. What is
missing is a file a person can move between devices, hand to someone else, or open in a text editor
and edit — and a way in for a library someone already wrote for espanso.

## Goals

- Export every snippet to one JSON file, with name, folder and mode, readable and editable by hand.
- Import such a file back, **merging** into what is there.
- A trigger another snippet already holds is **not** overwritten: it is skipped and reported, the
  rule item 2.2 fixed in the dialog (`ExpanderEngine.duplicateTriggerIn`).
- Report what was skipped and why, per record, after both kinds of import.
- Import the basic trigger/text pairs of an espanso file.

## Non-goals

- Export to espanso's format. The assignment asks for import only, and writing YAML for a program
  that then has to accept it is a much larger promise than reading two of its fields.
- espanso's variables, forms, images, HTML, markdown, multi-trigger entries and block scalars. Those
  are not "basic pairs"; they are skipped and counted.
- Replacing the store wholesale on import, or any "overwrite everything" option. Snippets are the
  user's own writing and the store is their only copy.
- A second file format for the automatic backup. That already carries the preferences.

## Anti-goals

What would make this a failure even if it worked:

- **An import that half-finishes.** Half a library imported and a crash is worse than nothing: the
  user cannot tell what landed, and re-importing then collides with itself.
- **An import that silently drops records.** A file that is 80% readable must say which 20% was not.
- **A snippet quietly overwritten by one from a file.** The whole point of 2.2.
- **A new dependency.** CLAUDE.md: no new libraries without explicit consent. Olda chose the
  library-free route on 2026-12-19, which bounds the espanso reader to the shape below.

## Constraints

- **No new library**, so the espanso reader is hand-written and reads exactly one shape (below).
  This is the decision Olda made; a full YAML parser is out of scope, not merely unbuilt.
- **The unreadable-store state refuses every write** (`SnippetStore.saveAll`, `SnippetStore.kt:130`).
  Import must not appear to work there.
- `settings/screens/ExpanderScreen.kt` is fork-new, as is everything under `expander/`; the file
  picker (`settings/FilePicker.kt`) and `InfoDialog` are upstream and are used as they are, not
  changed. `SearchScreen`'s `menu` is `List<Pair<String, () -> Unit>>` with no disabled state.
- New strings go to `values/strings.xml` and `values-en-rGB`, `-rAU`, `-rCA`, `-rIN` **only**.
- No `INTERNET` permission; everything is a local file through the system file picker.

## Approaches

| | how espanso is read | why not |
|---|---|---|
| **A — a hand-written reader for the basic shape** *(chosen)* | reads `matches:` entries with a scalar `trigger:` and a scalar `replace:`; everything else is skipped and counted | — |
| B — add a YAML library | snakeyaml or kaml, the whole format | a new dependency against CLAUDE.md's rule, ~300 kB in a 9 MB APK, and a general deserializer, for a one-off import of two fields |
| C — JSON only, no espanso import | — | the assignment asks for the espanso import; dropping it is not ours to drop |

The line the assignment draws — "jen pro základní dvojice zkratka a text" — is exactly the line a
hand-written reader can hold. Its cost is that an espanso file using YAML beyond that shape is
partly read, which is why reporting what was skipped is a goal and not a nicety.

## The file format

```json
{
  "version": 1,
  "snippets": [
    {
      "trigger": ";zj",
      "expansion": "Zjištění č. {input:Číslo}: ",
      "mode": "ON_DELIMITER",
      "name": "Zjištění",
      "folder": "Audit"
    }
  ]
}
```

- Field names are `Snippet`'s own, so the file is the stored shape plus a version. `mode`, `name`
  and `folder` are omitted by the writer when they are the default, and may be absent in a file.
- **Pretty-printed**, two spaces, because being editable by hand is half the point.
- `version` is the format's, not the app's. A file whose version is **higher** than this build knows
  is refused with a message saying so, rather than read with its unknown fields dropped — dropping
  them silently would turn a newer export into a lossy import.
- A **bare JSON array** of snippets is also accepted, as version 1. That is what the preference
  holds and what someone pasting by hand is most likely to produce. My call, not asked for.
- Suggested file name: `tactus-snippets-YYYY-MM-DD.json`, following the gesture-data screen's own
  `ACTION_CREATE_DOCUMENT` pattern (`screens/gesturedata/Share.kt:131-133`).

## What import does

1. Read the whole file, parse it, and build the list of records. **A file that does not parse
   imports nothing** — not one snippet — and says so.
2. For each record, in file order, decide: **added**, or **skipped with a reason**. The reasons are
   a duplicate trigger (which snippet holds it), a blank trigger or expansion, and a record that
   does not parse as a snippet.
3. A trigger that collides is decided against **what is in the store plus what this import has
   already added**, so two records in one file carrying the same trigger do not both land.
4. Write once, at the end, with the snippets that were added.
5. Show a report: how many were added, how many skipped, and the skipped ones one per line with
   their reason, in `InfoDialog` with `scrollContent = true` (an existing upstream dialog, so no new
   dialog file).

## What the espanso reader reads

From a file's `matches:` list, an entry contributes a snippet when it has a scalar `trigger:` and a
scalar `replace:`. Scalars may be double-quoted (with `\n`, `\t`, `\\` and `\"` understood, because
espanso signatures are full of `\n`), single-quoted (with `''` for a quote), or bare.

Everything else is skipped and counted, by reason: an entry with `triggers:` (a list), one with
`vars:`, `form:`, `image_path:`, `html:` or `markdown:`, one whose `replace:` is a block scalar
(`|` or `>`), and anything the reader does not recognise. An imported snippet gets
`TriggerMode.ON_DELIMITER` and no name or folder.

A `replace` containing `{{` is imported **as written** and counted in the report as using espanso
variables, which mean nothing here — the user is told rather than having them silently become
literal text.

## Where it lives in the UI

Three items in the Text expander screen's existing menu: **Export snippets**, **Import snippets**,
**Import from espanso**. While the store is unreadable the two import items are left out of the menu
(the screen already shows the warning that says why); `SearchScreen`'s menu has no disabled state, so
leaving them out is the honest version of greying them.

## Left to the builder

- Exact wording of the three menu items and the report, within the string rules.
- Whether the espanso reader is one function or a small object beside the JSON one.
- Whether the report's lines are built by the caller or by the result type.

## Verification

Everything in "What import does" and "What the espanso reader reads" is pure Kotlin on strings and is
unit-tested, including the malformed and partial files. What needs the phone is the two file pickers,
the menu items, and the report dialog — Compose and the system file picker, neither reachable from a
container.
