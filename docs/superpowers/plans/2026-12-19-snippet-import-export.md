<!-- SPDX-License-Identifier: GPL-3.0-only -->
# Snippet import and export (F9) — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Export every snippet to one editable JSON file, import such a file back without ever
overwriting a snippet, and import the basic trigger/text pairs of an espanso file — saying in both
cases exactly what was skipped.

**Architecture:** Three pure-Kotlin pieces in a new `expander/io/` package, one responsibility each:
the file format, the merge rule, and the espanso reader. None of them touches storage or the UI, so
all three are unit-tested whole. `SnippetStore` gains one bulk write, so an import is a single
write. The Text expander screen adds three menu items that wire these to the system file picker and
an existing dialog.

**Tech Stack:** Kotlin, kotlinx.serialization (already used by `SnippetStore`), Compose for the
three menu items, `kotlin.test`, Robolectric for the store test. No new dependency.

**Spec:** `docs/superpowers/specs/2026-12-19-snippet-import-export-design.md`

## Global Constraints

- **No new library.** The espanso reader is hand-written; a YAML dependency is out of scope by
  Olda's decision of 2026-12-19, not merely unbuilt.
- No `INTERNET` permission; every file goes through the system file picker.
- GPL-3.0 headers on new files; HeliBoard's notices untouched.
- New strings go to `values/strings.xml` and `values-en-rGB`, `-rAU`, `-rCA`, `-rIN` **only**. No
  Czech, no other locale, nothing in `fastlane/`.
- This plan touches **no upstream file**: `ExpanderScreen.kt`, `SnippetStore.kt` and everything
  under `expander/` are fork-new.
- A file that does not parse imports **nothing** — not one snippet.
- `./gradlew assembleDebug` and `./gradlew testRunTestsUnitTest -PtestBuildType=runTests
  -PskipNetworkTests` must both pass at the end of every task; the suite is 93 classes with zero
  failures before this plan starts.

## Review Focus

Inputs the spec implies and an obvious reading would get wrong. Each is pinned by a test in the task
that owns the code.

1. **A file whose `mode` is a value this build does not know** — the whole file is refused, with the
   same message as any unreadable file, rather than the record being dropped. (Task 1)
2. **A trigger differing from an existing one only in case** (`;ADR` against a stored `;adr`) — a
   duplicate, because matching ignores case. (Task 2)
3. **Two records in one file carrying the same trigger** — the first is added, the second skipped as
   a duplicate of it. (Task 2)
4. **An espanso file with CRLF line endings** — read exactly as the LF one. (Task 3)
5. **An espanso `replace` containing `{{`** — imported as written and counted, since espanso's
   variables mean nothing here. (Task 3)

---

### Task 1: The file format

**Files:**
- Create: `app/src/main/java/helium314/keyboard/expander/io/SnippetFile.kt`
- Test: `app/src/test/java/helium314/keyboard/expander/io/SnippetFileTest.kt`

**Interfaces:**
- Consumes: `helium314.keyboard.expander.Snippet`, `TriggerMode`.
- Produces:
  ```kotlin
  object SnippetFile {
      const val VERSION = 1
      fun encode(snippets: List<Snippet>): String
      fun decode(text: String): SnippetFileRead
  }
  sealed interface SnippetFileRead {
      data class Snippets(val snippets: List<Snippet>) : SnippetFileRead
      data class TooNew(val version: Int) : SnippetFileRead
      data object Unreadable : SnippetFileRead
  }
  ```

- [ ] **Step 1: Write the failing tests**

Three on `encode`, with `one = Snippet(";zj", "Zjištění: ", TriggerMode.IMMEDIATE, "Zjištění", "Audit")`:

```kotlin
@Test fun `a round trip keeps every field`() =
    assertEquals(listOf(one), (SnippetFile.decode(SnippetFile.encode(listOf(one)))
        as SnippetFileRead.Snippets).snippets)

@Test fun `the file names its version and is pretty-printed`() {
    val text = SnippetFile.encode(listOf(one))
    assertTrue(text.contains("\"version\": 1"))
    assertTrue(text.contains("\n  "))
}

@Test fun `defaults are left out of the file`() {
    val text = SnippetFile.encode(listOf(Snippet(";a", "b")))
    assertFalse(text.contains("mode"))
    assertFalse(text.contains("folder"))
}
```

Seven on `decode`, each `assertEquals(<expected>, SnippetFile.decode(<input>))`, unwrapping
`.snippets` where the expectation is a list:

| test name | input | expected |
|---|---|---|
| `a bare array is read as version 1` | `[{"trigger":";a","expansion":"b"}]` | `listOf(Snippet(";a", "b"))` |
| `a newer version is refused and says which` | `{"version":2,"snippets":[]}` | `SnippetFileRead.TooNew(2)` |
| `an unknown field in a version 1 file is ignored` | `{"version":1,"colour":"red","snippets":[{"trigger":";a","expansion":"b"}]}` | `listOf(Snippet(";a", "b"))` |
| `an unknown mode refuses the whole file` *(Review Focus 1)* | `{"version":1,"snippets":[{"trigger":";a","expansion":"b","mode":"ON_SHRUG"}]}` | `SnippetFileRead.Unreadable` |
| `text that is not json is unreadable` | `ahoj` | `SnippetFileRead.Unreadable` |
| `an empty file is unreadable` | `"   \n "` | `SnippetFileRead.Unreadable` |
| `a file with no snippets reads as an empty list` | `{"version":1,"snippets":[]}` | `emptyList<Snippet>()` |

Review Focus 1 earns a comment in the test: a build that added a mode would raise `version`, which
gives the clearer message, so anything else carrying an unknown mode is a damaged file.

- [ ] **Step 2: Run them and verify they fail**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests "*SnippetFileTest*"`
Expected: FAIL with "Unresolved reference 'SnippetFile'".

- [ ] **Step 3: Implement `SnippetFile`**

A private `@Serializable data class Wrapper(val version: Int = VERSION, val snippets: List<Snippet>)`
and one `Json { prettyPrint = true; prettyPrintIndent = "  "; ignoreUnknownKeys = true;
explicitNulls = false; encodeDefaults = false }`. `decode` tries the wrapper, then — only if that
fails — a bare `List<Snippet>`, and answers `Unreadable` when both throw; it checks `version` before
reading `snippets`, so a newer file is `TooNew` rather than whatever its records happen to parse as.

- [ ] **Step 4: Run them and verify they pass**

Run: the command from Step 2. Expected: PASS, 10 tests, 0 failures.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/expander/io/SnippetFile.kt \
        app/src/test/java/helium314/keyboard/expander/io/SnippetFileTest.kt
git commit -m "expander: a versioned JSON file for snippets"
```

---

### Task 2: The merge rule

**Files:**
- Create: `app/src/main/java/helium314/keyboard/expander/io/SnippetImport.kt`
- Test: `app/src/test/java/helium314/keyboard/expander/io/SnippetImportTest.kt`

**Interfaces:**
- Consumes: `Snippet`, and `ExpanderEngine.duplicateTriggerIn(trigger: String, others: List<Snippet>): Snippet?`
  — the rule item 2.2 put in the dialog, used here so there is one rule and not two.
- Produces:
  ```kotlin
  enum class SkipReason { DUPLICATE_TRIGGER, BLANK_TRIGGER, BLANK_EXPANSION }
  data class Skipped(val label: String, val reason: SkipReason, val heldBy: String = "")
  data class ImportResult(val added: List<Snippet>, val skipped: List<Skipped>)
  object SnippetImport { fun merge(existing: List<Snippet>, incoming: List<Snippet>): ImportResult }
  ```
  `label` is what the report names the record by: its trimmed trigger, or — when that is blank — the
  first 20 characters of its expansion, or `"…"` when both are blank. The report has nothing else to
  call a record by, and a bare dash on a line tells the user nothing.

- [ ] **Step 1: Write the failing tests**

`existing` is `listOf(Snippet(";adr", "Adresa"))` throughout, except where the table says otherwise.

| test name | incoming | expected |
|---|---|---|
| `a new trigger is added` | `Snippet(";zj", "Z")` | `added == listOf(Snippet(";zj", "Z"))` |
| `a duplicate is skipped and names what holds it` | `Snippet(";adr", "jiná")` | `added` empty, `skipped == listOf(Skipped(";adr", DUPLICATE_TRIGGER, "Adresa"))` |
| `a duplicate differing only in case is skipped` *(Review Focus 2)* | `Snippet(";ADR", "jiná")` | `skipped == listOf(Skipped(";ADR", DUPLICATE_TRIGGER, "Adresa"))` |
| `the same trigger twice in one file lands once` *(Review Focus 3)* | existing empty; `Snippet(";a", "první")`, `Snippet(";a", "druhá")` | `added == listOf(Snippet(";a", "první"))`, `skipped == listOf(Skipped(";a", DUPLICATE_TRIGGER, "první"))` |
| `a blank trigger is skipped and labelled by its text` | `Snippet("  ", "nějaký text")` | `skipped == listOf(Skipped("nějaký text", BLANK_TRIGGER))` |
| `a record blank in both is labelled with an ellipsis` | `Snippet(" ", " ")` | `skipped == listOf(Skipped("…", BLANK_TRIGGER))` |
| `a blank expansion is skipped` | `Snippet(";x", " ")` | `skipped == listOf(Skipped(";x", BLANK_EXPANSION))` |
| `file order is kept` | existing empty; `;a`, `;b`, `;c` | `added.map { it.trigger } == listOf(";a", ";b", ";c")` |
| `an empty file adds and skips nothing` | `emptyList()` | `ImportResult(emptyList(), emptyList())` |
| `existing snippets are not in the added list` | `Snippet(";zj", "Z")` | `added.size == 1` |

A blank trigger is judged before a blank expansion, which is what the sixth row pins.

- [ ] **Step 2: Run them and verify they fail**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests "*SnippetImportTest*"`
Expected: FAIL with "Unresolved reference 'SnippetImport'".

- [ ] **Step 3: Implement `SnippetImport.merge`**

It folds over `incoming` in order, carrying `existing + what has been added so far` as the list
`duplicateTriggerIn` is asked against — that carry is what makes Review Focus 3 work. `heldBy` is
the colliding snippet's `expansion`, which is what the report shows; blank is judged on the trimmed
value, and an added snippet's trigger is stored trimmed, as `ExpanderScreen`'s own save does.

- [ ] **Step 4: Run them and verify they pass**

Run: the command from Step 2. Expected: PASS, 10 tests, 0 failures.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/expander/io/SnippetImport.kt \
        app/src/test/java/helium314/keyboard/expander/io/SnippetImportTest.kt
git commit -m "expander: merge imported snippets without overwriting any"
```

---

### Task 3: The espanso reader

**Files:**
- Create: `app/src/main/java/helium314/keyboard/expander/io/EspansoImport.kt`
- Test: `app/src/test/java/helium314/keyboard/expander/io/EspansoImportTest.kt`

**Interfaces:**
- Consumes: `Snippet`, `TriggerMode.ON_DELIMITER`.
- Produces:
  ```kotlin
  enum class EspansoSkipReason { MULTIPLE_TRIGGERS, NOT_PLAIN_TEXT, UNRECOGNISED }
  data class EspansoSkip(val label: String, val reason: EspansoSkipReason)
  data class EspansoResult(
      val snippets: List<Snippet>, val skipped: List<EspansoSkip>, val withVariables: Int)
  object EspansoImport { fun read(text: String): EspansoResult }
  ```

Three reasons, not the spec's seven categories: `NOT_PLAIN_TEXT` covers `vars:`, `form:`,
`image_path:`, `html:`, `markdown:` and a block scalar, because what the user does about all six is
the same — open that entry and write it out by hand. My call; the spec left the shape to the builder.

`label` is the entry's trigger when it had a readable one, else `triggers:`' first element, else
`entry N` counting from 1 within `matches:`.

- [ ] **Step 1: Write the failing tests**

`private fun read(yaml: String) = EspansoImport.read(yaml.trimIndent())`. The fixtures are the
decision here — which YAML shapes the reader accepts — so they are written out rather than tabulated.

```kotlin
@Test fun `a basic pair becomes a snippet on delimiter`() =
    assertEquals(
        listOf(Snippet(":sig", "Olda", TriggerMode.ON_DELIMITER)),
        read("""
            matches:
              - trigger: ":sig"
                replace: "Olda"
        """).snippets)

@Test fun `a double-quoted replace understands escapes`() =
    assertEquals("S pozdravem,\nOlda",
        read("""
            matches:
              - trigger: ":sig"
                replace: "S pozdravem,\nOlda"
        """).snippets.single().expansion)

@Test fun `a single-quoted replace keeps backslashes and doubles quotes`() =
    assertEquals("""it's a \n""",
        read("""
            matches:
              - trigger: ":x"
                replace: 'it''s a \n'
        """).snippets.single().expansion)

@Test fun `a bare scalar is read and a comment is not part of it`() =
    assertEquals("ahoj",
        read("""
            matches:
              - trigger: :x
                replace: ahoj   # pozdrav
        """).snippets.single().expansion)

@Test fun `an entry with a list of triggers is skipped`() =
    assertEquals(
        listOf(EspansoSkip(":a", EspansoSkipReason.MULTIPLE_TRIGGERS)),
        read("""
            matches:
              - triggers: [":a", ":b"]
                replace: "x"
        """).skipped)

@Test fun `an entry with variables is skipped as not plain text`() =
    assertEquals(
        listOf(EspansoSkip(":date", EspansoSkipReason.NOT_PLAIN_TEXT)),
        read("""
            matches:
              - trigger: ":date"
                replace: "{{d}}"
                vars:
                  - name: d
                    type: date
        """).skipped)

@Test fun `a block scalar is skipped as not plain text`() =
    assertEquals(
        listOf(EspansoSkip(":long", EspansoSkipReason.NOT_PLAIN_TEXT)),
        read("""
            matches:
              - trigger: ":long"
                replace: |
                  first
                  second
        """).skipped)

// Review Focus 5: espanso's variables mean nothing here, so the user is told rather than left to
// find braces in their text weeks later.
@Test fun `a replace with braces is imported and counted`() {
    val result = read("""
        matches:
          - trigger: ":x"
            replace: "ahoj {{name}}"
    """)
    assertEquals("ahoj {{name}}", result.snippets.single().expansion)
    assertEquals(1, result.withVariables)
}

// Review Focus 4
@Test fun `CRLF line endings read the same as LF`() =
    assertEquals(
        listOf(Snippet(":sig", "Olda", TriggerMode.ON_DELIMITER)),
        EspansoImport.read("matches:\r\n  - trigger: \":sig\"\r\n    replace: \"Olda\"\r\n").snippets)

@Test fun `a file with no matches section reads as nothing`() {
    val result = EspansoImport.read("version: 2\nlabel: moje\n")
    assertEquals(emptyList<Snippet>(), result.snippets)
    assertEquals(emptyList<EspansoSkip>(), result.skipped)
}

@Test fun `an entry with no replace is unrecognised`() =
    assertEquals(
        listOf(EspansoSkip(":x", EspansoSkipReason.UNRECOGNISED)),
        read("""
            matches:
              - trigger: ":x"
        """).skipped)

@Test fun `several entries are read in order and blank lines are ignored`() =
    assertEquals(listOf(":a", ":b"),
        read("""
            matches:
              - trigger: ":a"
                replace: "1"

              - trigger: ":b"
                replace: "2"
        """).snippets.map { it.trigger })

@Test fun `an entry that is not under matches is ignored`() =
    assertEquals(emptyList<Snippet>(),
        read("""
            global_vars:
              - trigger: ":x"
                replace: "y"
        """).snippets)
```

- [ ] **Step 2: Run them and verify they fail**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests "*EspansoImportTest*"`
Expected: FAIL with "Unresolved reference 'EspansoImport'".

- [ ] **Step 3: Implement `EspansoImport.read`**

A line scan, not a regex, for the reason `Placeholders.kt` gives at length: Android's regex engine
and the JVM's do not agree on everything, and a parser that only fails on the phone is the worst
kind. Normalise `\r\n` first, find the line whose content is `matches:`, then take the lines indented
under it until a line at that indent or less; each `- ` starts an entry, and an entry's keys are read
by splitting on the first `:` outside quotes. A value's quoting decides how it is unescaped:
double-quoted understands `\n`, `\t`, `\\` and `\"`; single-quoted turns `''` into `'` and keeps
everything else; bare ends at the first ` #` or the line's end and is trimmed.

- [ ] **Step 4: Run them and verify they pass**

Run: the command from Step 2. Expected: PASS, 13 tests, 0 failures.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/expander/io/EspansoImport.kt \
        app/src/test/java/helium314/keyboard/expander/io/EspansoImportTest.kt
git commit -m "expander: read the basic trigger and text pairs of an espanso file"
```

---

### Task 4: One write per import

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/expander/SnippetStore.kt`
- Test: `app/src/test/java/helium314/keyboard/expander/SnippetStoreTest.kt` (add to the existing class)

**Interfaces:**
- Produces: `fun addAll(context: Context, snippets: List<Snippet>)` on `SnippetStore`.

Why this exists: the spec's import "writes once, at the end", and its first anti-goal is an import
that half-finishes. `upsert` is one read, one encode and one preference write per snippet, and it
*removes* a same-trigger snippet — correct for the dialog, but exactly the overwrite the merge rule
exists to prevent, so an import must not reach for it a hundred times and hope the merge got
everything. `addAll` appends the already-merged list in one `saveAll`, which keeps the
unreadable-store refusal in `saveAll` as the single gate it already is.

- [ ] **Step 1: Write the failing tests**

| test name | body | expected |
|---|---|---|
| `addAll adds every snippet in one write` | `addAll(context, listOf(Snippet(";a","1"), Snippet(";b","2")))` | `getAll(context).map { it.trigger } == listOf(";a", ";b")` |
| `addAll keeps what is already stored` | `upsert(ctx, null, Snippet(";adr","Adresa"))` then `addAll(ctx, listOf(Snippet(";a","1")))` | `getAll(context).size == 2` |
| `addAll sorts by trigger as the store does` | `addAll(ctx, listOf(Snippet(";z","1"), Snippet(";a","2")))` | `getAll(context).map { it.trigger } == listOf(";a", ";z")` |
| `addAll writes nothing while the store is unreadable` | `writeRaw("not json")` then `addAll(ctx, listOf(Snippet(";a","1")))` | `getAll(context)` is empty |
| `addAll with an empty list changes nothing` | `upsert(ctx, null, Snippet(";adr","Adresa"))` then `addAll(ctx, emptyList())` | `getAll(context).single().trigger == ";adr"` |

- [ ] **Step 2: Run them and verify they fail**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests "*SnippetStoreTest*"`
Expected: FAIL with "Unresolved reference 'addAll'".

- [ ] **Step 3: Implement `addAll`**

`saveAll(context, (getAll(context) + snippets).sortedBy { it.trigger.lowercase() })`, with a KDoc
saying it appends and does not replace, and that the caller has already decided which snippets may
be added. No `SnippetUsage` call: a new snippet has no history to carry.

- [ ] **Step 4: Run them and verify they pass**

Run: the command from Step 2. Expected: PASS, the class's existing tests plus 5, 0 failures.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/expander/SnippetStore.kt \
        app/src/test/java/helium314/keyboard/expander/SnippetStoreTest.kt
git commit -m "expander: add many snippets in one write"
```

---

### Task 5: The three menu items

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/settings/screens/ExpanderScreen.kt`
- Modify: `app/src/main/res/values/strings.xml` and `values-en-rGB`, `-rAU`, `-rCA`, `-rIN`
- Modify: `app/src/main/java/helium314/keyboard/expander/Snippet.kt` (its KDoc still calls four
  built features unbuilt, espanso import among them)

**Interfaces:**
- Consumes: `SnippetFile.encode/decode`, `SnippetFileRead`, `SnippetImport.merge`, `ImportResult`,
  `Skipped`, `SkipReason`, `EspansoImport.read`, `EspansoResult`, `EspansoSkip`,
  `EspansoSkipReason`, `SnippetStore.getAll/addAll/isUnreadable`.
- Produces: nothing other tasks use.

- [ ] **Step 1: Add the strings, in the five English files only**

| key | value |
|---|---|
| `expander_export` | `Export snippets` |
| `expander_import` | `Import snippets` |
| `expander_import_espanso` | `Import from espanso` |
| `expander_import_added` | `%d snippets added.` |
| `expander_import_none` | `Nothing was imported. The file could not be read.` |
| `expander_import_too_new` | `This file was written by a newer version (format %d) and cannot be read.` |
| `expander_import_skipped` | `Skipped:` |
| `expander_import_skipped_duplicate` | `%1$s — a snippet with this abbreviation already exists (%2$s)` |
| `expander_import_skipped_blank` | `%s — the abbreviation or the text is empty` |
| `expander_import_skipped_triggers` | `%s — more than one abbreviation in one entry` |
| `expander_import_skipped_not_text` | `%s — not plain text (variables, a form, an image or markup)` |
| `expander_import_skipped_unreadable` | `%s — could not be read` |
| `expander_import_variables` | `%d of the imported snippets use espanso variables, which do nothing here.` |
| `expander_export_failed` | `The file could not be written.` |

- [ ] **Step 2: Add the menu items**

Three entries in `SearchScreen`'s `menu`, after the enable/disable one. Export launches
`IntentUtils.getResolvableTypeIntent(ctx, "application/json")` with `ACTION_CREATE_DOCUMENT` and
`EXTRA_TITLE` `tactus-snippets-<yyyy-MM-dd>.json` (`SimpleDateFormat`, `Locale.US`, as
`screens/gesturedata/Share.kt:131-133` does) and writes `SnippetFile.encode(SnippetStore.getAll(ctx))`
through `contentResolver.openOutputStream`. The two imports use the existing `filePicker` with
`layoutIntent`, read the stream's text, and run it through Task 1 or Task 3 and then Task 2.
**The two import items are left out of the menu when `SnippetStore.isUnreadable(ctx)`** — the store
refuses every write in that state, and `SearchScreen`'s menu has no disabled entry.

- [ ] **Step 3: Write the result and show the report**

One `SnippetStore.addAll(ctx, result.added)`. The report is a string built from `ImportResult` (and,
for espanso, its `withVariables` and its own skip reasons), shown in `InfoDialog(message) { … }`,
which already scrolls. `refresh()` afterwards, as the add dialog's dismiss does, so the list redraws.

- [ ] **Step 4: Correct `Snippet`'s KDoc**

Its closing sentence still says the spec's remaining expander features "are not built" and lists the
placeholders, the suggestion chip, the snippets panel and espanso import. All four are built once
this task lands, so the sentence goes rather than being trimmed to the last survivor.

- [ ] **Step 5: Build**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 6: Check the strings landed in all five English files**

Run: `for f in app/src/main/res/values/strings.xml app/src/main/res/values-en-r{GB,AU,CA,IN}/strings.xml; do echo "$f $(grep -c 'name="expander_\(export\|import\)' $f)"; done`
Expected: `14` for each of the five.

- [ ] **Step 7: Run the whole suite**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests`
Expected: every class `failures="0" errors="0"`.

- [ ] **Step 8: Commit**

```bash
git add app/src/main/java/helium314/keyboard/settings/screens/ExpanderScreen.kt \
        app/src/main/java/helium314/keyboard/expander/Snippet.kt \
        app/src/main/res/values/strings.xml app/src/main/res/values-en-rGB/strings.xml \
        app/src/main/res/values-en-rAU/strings.xml app/src/main/res/values-en-rCA/strings.xml \
        app/src/main/res/values-en-rIN/strings.xml
git commit -m "settings: export and import snippets from the Text expander screen"
```

This task has no test of its own: Compose and the system file picker, neither reachable from a
container (`app/build.gradle.kts:319-329` has no Compose test dependencies). Tasks 1 to 4 cover
every rule it applies.

---

### Task 6: On the phone

Not runnable from a container. Build `optimized`, install over the existing build, and check:

- [ ] Export writes a file; opening it in a text editor shows readable, indented JSON with every
      snippet, its name, folder and mode.
- [ ] Importing that same file back adds nothing and reports every snippet as a duplicate.
- [ ] Deleting one snippet and importing the file again adds exactly that one.
- [ ] Editing the file by hand to hold one new snippet imports it, and it expands when typed.
- [ ] A file that is not JSON reports that nothing was imported, and the snippet list is unchanged.
- [ ] An espanso `base.yml` with a few simple matches imports them; entries with variables or
      several triggers are listed as skipped.
- [ ] Cancelling either file picker changes nothing and shows no dialog.
