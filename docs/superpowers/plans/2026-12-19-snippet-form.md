# Form inside a snippet (F7) — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make `{input:Label}` and `{choice:a|b|c}` work, by showing a short form in the keyboard's
own area on expansion and inserting the text only once it is filled.

**Architecture:** The form keeps its own buffer. Nothing reaches the user's field until Done, and on
Cancel the abbreviation is left exactly as typed. Key events are offered to the form before
`InputLogic`'s normal path; the form draws its own text, because an IME window is
`FLAG_NOT_FOCUSABLE` and a hosted `EditText` would never receive them. Variant C of the design.

**Tech Stack:** Kotlin, existing Android views (no Compose in the keyboard area), `kotlin.test` on
the JVM, Robolectric where a `RichInputConnection` is needed. No new dependencies.

**Spec:** `docs/superpowers/specs/2026-12-19-snippet-form-design.md`

## Global Constraints

- No `INTERNET` permission, not even transitively. No new library without Olda's explicit consent.
- New code lives in `expander/form/`. Upstream files take the **one** hook in Task 5 and the
  **one** call site in Task 6; any further upstream edit stops the task and is reported.
- New strings go only into `values/strings.xml` and `values-en-rGB`, `-rAU`, `-rCA`, `-rIN`. **No
  Czech**, no other locale file, nothing in `fastlane/`.
- Code, comments and commit messages in English, in the repo's style: `feat(expander): …`.
- One branch, `feat/snippet-form`, and one pull request for the whole item.
- The suite must stay at its phase-0 state: 85 test classes, `failures="0" errors="0"`. Run
  `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests` before each commit.
- On-device checks go through `tools/run-device-tests.sh`, never `connectedAndroidTest`. Never
  uninstall the app.

## Review Focus

The five things the spec implies that no task's own tests would otherwise reach. Each line's test is
added to the task named.

1. **Backspace on an empty first field** must stay inside the form, not fall through and delete the
   user's real text. → Task 2.
2. **A template that is nothing but a placeholder** (`{input:Číslo}` alone) must still open a form
   and insert just the answer. → Task 1.
3. **`{choice:a|b|}` with a trailing empty alternative** must offer three choices, the last empty,
   not two. → Task 1.
4. **The keyboard closing with a form open** must insert nothing and leave the abbreviation. → Task 3.
5. **An `{input:}` whose label is empty** must still render a usable field rather than a blank row
   with no prompt. → Task 4.

---

### Task 1: Parse a template into form fields

**Files:**
- Create: `app/src/main/java/helium314/keyboard/expander/form/SnippetFormParser.kt`
- Test: `app/src/test/java/helium314/keyboard/expander/form/SnippetFormParserTest.kt`

**Interfaces:**
- Consumes: nothing.
- Produces:
  - `data class FormField(val kind: Kind, val label: String, val choices: List<String>, val start: Int, val end: Int)`
    with `enum class Kind { INPUT, CHOICE }`; `start` and `end` are the placeholder's span in the
    template.
  - `object SnippetFormParser { @JvmStatic fun fields(template: String): List<FormField> }` — in
    template order, empty when there are none.

- [ ] **Step 1: Write the failing tests**

```kotlin
class SnippetFormParserTest {
    @Test fun `no placeholders gives no fields`()          // "Děkuji." -> emptyList()
    @Test fun `input field carries its label`()            // "{input:Číslo}" -> one INPUT, label "Číslo"
    @Test fun `choice field carries its options`()          // "{choice:zítra|do konce týdne}" -> 2 choices
    @Test fun `trailing empty alternative counts`()         // "{choice:a|b|}" -> listOf("a","b","")
    @Test fun `single option choice still parses`()          // "{choice:a}" -> one field, one choice
    @Test fun `empty label parses`()                        // "{input:}" -> label ""
    @Test fun `both kinds in template order`()              // input then choice, in that order
    @Test fun `unclosed placeholder yields nothing`()        // "{input:Číslo" -> emptyList()
    @Test fun `template that is only a placeholder`()        // "{input:Číslo}" -> span covers whole template
}
```

Assert `start`/`end` in the last one, since Task 6 replaces exactly that span.

- [ ] **Step 2: Run it and watch it fail**

Run: `./gradlew testRunTestsUnitTest -PtestBuildType=runTests -PskipNetworkTests --tests "*SnippetFormParserTest*"`
Expected: FAIL, `Unresolved reference 'SnippetFormParser'`.

- [ ] **Step 3: Implement the parser**

Scan for `{input:` and `{choice:` and read to the matching `}`. Split a choice's body on `|`
**without** dropping empty parts — `"a|b|".split("|")` already gives three elements in Kotlin, which
is the behaviour Review Focus 3 wants; do not `filter` it. An unclosed placeholder is skipped, which
leaves it to survive as written, as `Placeholders.kt` documents for unknown placeholders.

- [ ] **Step 4: Run them and watch them pass**

Same command. Expected: PASS, 9 tests.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/helium314/keyboard/expander/form/SnippetFormParser.kt \
        app/src/test/java/helium314/keyboard/expander/form/SnippetFormParserTest.kt
git commit -m "feat(expander): parse {input:} and {choice:} into form fields"
```

---

### Task 2: The form's state

**Files:**
- Create: `app/src/main/java/helium314/keyboard/expander/form/SnippetForm.kt`
- Test: `app/src/test/java/helium314/keyboard/expander/form/SnippetFormTest.kt`

**Interfaces:**
- Consumes: `FormField`, `SnippetFormParser.fields` from Task 1.
- Produces: `class SnippetForm(val template: String, val fields: List<FormField>)` with
  - `val activeIndex: Int`, `val answers: List<String>`, `val isComplete: Boolean`
  - `fun type(text: String)`, `fun backspace(): Boolean` — false when there is nothing left to
    delete in the active field, which is how Task 3 knows not to pass it on
  - `fun choose(index: Int)`, `fun next()`, `fun previous()`
  - `fun resolved(): String` — the template with every field's span replaced by its answer.

No Android imports in this file.

- [ ] **Step 1: Write the failing tests**

```kotlin
class SnippetFormTest {
    @Test fun `typing lands in the active field`()
    @Test fun `backspace removes the last character and returns true`()
    @Test fun `backspace on an empty first field returns false`()   // Review Focus 1
    @Test fun `next moves to the following field`()
    @Test fun `choosing sets the answer and completes a choice field`()
    @Test fun `resolved replaces each span with its answer`()        // ";zj" template, cursor kept
    @Test fun `resolved leaves the rest of the template untouched`()
    @Test fun `a form with one field is complete once answered`()
    @Test fun `a single-option choice is answered on construction`()   // spec: not a question
    @Test fun `a form whose every field self-answers is already complete`()
}
```

The `resolved` tests use the assignment's own example, `Zjištění č. {input:Číslo}: {cursor}`, and
must leave `{cursor}` in place — Task 6 hands the result to `resolvePlaceholders`, which owns it.

- [ ] **Step 2: Run them and watch them fail**

Run: `--tests "*SnippetFormTest*"`. Expected: FAIL, `Unresolved reference 'SnippetForm'`.

- [ ] **Step 3: Implement the state**

Replace spans back-to-front in `resolved()`, so an earlier replacement cannot move a later span.

- [ ] **Step 4: Run them and watch them pass**

Expected: PASS, 8 tests.

- [ ] **Step 5: Commit**

```bash
git commit -m "feat(expander): the state of a snippet form"
```

---

### Task 3: The controller

**Files:**
- Create: `app/src/main/java/helium314/keyboard/expander/form/SnippetFormController.kt`
- Test: `app/src/test/java/helium314/keyboard/expander/form/SnippetFormControllerTest.kt`

**Interfaces:**
- Consumes: `SnippetForm` from Task 2.
- Produces: `object SnippetFormController` with
  - `@JvmStatic fun isOpen(): Boolean`
  - `@JvmStatic fun open(template: String, composingToReplace: Int, committedToReplace: Int): Boolean`
    — false when the template has no fields, so the caller falls back to the ordinary expansion
  - `@JvmStatic fun onCodePoint(codePoint: Int): Boolean` — true when the form consumed it
  - `@JvmStatic fun cancel()` and `@JvmStatic fun finish(): FormResult?`
  - `@JvmStatic fun dropOnFinishInput()` — the keyboard closed; forget everything, insert nothing.
  - `data class FormResult(val template: String, val composingToReplace: Int, val committedToReplace: Int)`

`finish()` deliberately does **not** return `ImmediateExpansion`: building one needs `{cursor}`
resolved, which needs a `Context`, and Tasks 2 and 3 stay free of Android types. It returns the
template with the answers substituted and the two replace counts `open` was given; Task 6 passes
that through `resolvePlaceholders` and builds the `ImmediateExpansion` at the call site, so
`InputLogic.applyExpansion` is reused untouched.

- [ ] **Step 1: Write the failing tests**

```kotlin
class SnippetFormControllerTest {
    @Test fun `open returns false for a template with no fields`()
    @Test fun `open returns false when every field self-answers`()     // "{choice:a}" alone
    @Test fun `open returns true and reports a form open`()
    @Test fun `a letter is consumed while a form is open`()
    @Test fun `nothing is consumed when no form is open`()
    @Test fun `cancel closes the form and finish then returns null`()
    @Test fun `finish returns the substituted template and the replace counts it was opened with`()
    @Test fun `dropOnFinishInput closes the form and inserts nothing`()   // Review Focus 4
}
```

- [ ] **Step 2: Run them and watch them fail**

Expected: FAIL, `Unresolved reference 'SnippetFormController'`.

- [ ] **Step 3: Implement the controller**

One nullable `SnippetForm` field. Mark it `@Volatile`: the spell checker shares this process, as
`SuggestionOverride` records for the same reason.

- [ ] **Step 4: Run them and watch them pass**

Expected: PASS, 7 tests.

- [ ] **Step 5: Commit**

```bash
git commit -m "feat(expander): controller for an open snippet form"
```

---

### Task 4: The strip

**Files:**
- Create: `app/src/main/java/helium314/keyboard/expander/form/SnippetFormView.kt`
- Modify: `app/src/main/res/values/strings.xml` and `values-en-rGB`, `-rAU`, `-rCA`, `-rIN`
- Test: none of its own; Task 5's Robolectric test covers that it attaches.

**Interfaces:**
- Consumes: `SnippetFormController` from Task 3.
- Produces: `object SnippetFormView { fun create(latinIME: LatinIME, parent: ViewGroup): View? }`
  — the same shape and the same `try`/`null` contract as
  `expander/chip/SnippetChipView.create` (`SnippetChipView.kt:47`), which `LatinIME.java:1421`
  already attaches to `mSuggestionStripView`.

- [ ] **Step 1: Add the strings**

Five files, three strings: `snippet_form_done`, `snippet_form_cancel`, and
`snippet_form_unlabelled` — the prompt shown when a field's label is empty, so an `{input:}` is
still usable (Review Focus 5). English: "Done", "Cancel", "Enter text". No Czech.

- [ ] **Step 2: Implement the view**

Label, the text typed so far, the choices as chips, and the two buttons. Build it in code like
`SnippetChipView` does rather than inflating a layout, and wrap the body in `try` returning `null`,
because a throw here would take the suggestion strip down with it.

- [ ] **Step 3: Build**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 4: Check the strings landed**

Run: `grep -c snippet_form_ app/src/main/res/values{,-en-rGB,-en-rAU,-en-rCA,-en-rIN}/strings.xml`
Expected: `3` for each of the five.

- [ ] **Step 5: Commit**

```bash
git commit -m "feat(expander): the snippet form strip"
```

---

### Task 5: Route key events to the form

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/latin/inputlogic/InputLogic.java`
- Modify: `app/src/main/java/helium314/keyboard/latin/LatinIME.java`
- Test: `app/src/test/java/helium314/keyboard/expander/form/SnippetFormInputTest.kt`

**Interfaces:**
- Consumes: `SnippetFormController`, `SnippetFormView`.
- Produces: nothing new; this is the wiring.

- [ ] **Step 1: Write the failing test**

Robolectric, modelled on `SuggestionOverrideSettingsTest` for its setup and on
`ExpanderInputLogicTest` for driving input:

```kotlin
class SnippetFormInputTest {
    @Test fun `a keystroke with a form open does not reach the field`()
    @Test fun `a keystroke with no form open reaches the field as usual`()
    @Test fun `finishInput with a form open leaves the field untouched`()
    @Test fun `a gesture with a form open inserts nothing`()
}
```

The first is the assertion the whole design rests on: after `open(...)` and a letter, the target
field is still empty.

- [ ] **Step 2: Run it and watch it fail**

Expected: FAIL — the character reaches the field.

- [ ] **Step 3: Add the hook**

In `onCodeInput` (`InputLogic.java:500`), before anything else touches the event: if
`SnippetFormController.isOpen()` and `onCodePoint` consumes the code point, return the transaction
with only the UI update set. In `LatinIME.onFinishInput`, call
`SnippetFormController.dropOnFinishInput()`. In `onStartBatchInput`, return early while a form is
open: the spec ignores a swipe rather than routing it, because the decoder answers with whole
dictionary words and an `{input:Číslo}` wants digits. Attach the strip next to the existing
`SnippetChipView.create` call at `LatinIME.java:1421`, preferring the form over the chip when a form
is open. Comment each of the three with the feature's name, so a future merge sees why.

- [ ] **Step 4: Run it and watch it pass**

Expected: PASS, 3 tests.

- [ ] **Step 5: Run the whole suite**

Expected: BUILD SUCCESSFUL, `failures="0" errors="0"`.

- [ ] **Step 6: Commit**

```bash
git commit -m "feat(expander): route keystrokes to an open snippet form"
```

---

### Task 6: Open the form on expansion, and finish it

**Files:**
- Modify: `app/src/main/java/helium314/keyboard/expander/TextExpanderController.kt`
- Modify: `app/src/main/java/helium314/keyboard/expander/Placeholders.kt` (KDoc only)
- Test: `app/src/test/java/helium314/keyboard/expander/form/SnippetFormExpansionTest.kt`

**Interfaces:**
- Consumes: everything above.
- Produces: the feature.

- [ ] **Step 1: Write the failing test**

```kotlin
class SnippetFormExpansionTest {
    @Test fun `a snippet with no form placeholder expands as it does today`()
    @Test fun `a snippet with an input placeholder opens a form instead of inserting`()
    @Test fun `confirming inserts the resolved text once`()
    @Test fun `cancelling inserts nothing and leaves the abbreviation`()
    @Test fun `one backspace after confirming reverts the expansion`()
    @Test fun `a nested snippet's own placeholder survives as written`()
}
```

**This narrows the spec.** Its "nested forms" answer says a nested snippet's fields join the outer
form's list. They cannot, as built here: the form is parsed from the template as stored, and
`{snippet:abbr}` is resolved later, by `resolvePlaceholders`. So a nested snippet carrying its own
`{input:}` leaves that placeholder in the inserted text, exactly as any unknown placeholder survives
today — no crash, no silent loss, but no form either. Making it work means resolving nesting before
parsing, which reorders `{cursor}` and `{date}` with it, and that is a change worth its own item
rather than a quiet extra in this one. The test pins the behaviour so it is a known limit rather
than a surprise.

- [ ] **Step 2: Run them and watch them fail**

Expected: FAIL — the snippet expands with `{input:Číslo}` left in the text.

- [ ] **Step 3: Open the form instead of expanding**

In `immediateExpansion` and `onSeparatorCommitted`, when `SnippetFormParser.fields(...)` is not
empty, call `SnippetFormController.open(...)` with the replace counts the expansion had computed and
return null, so nothing is inserted yet. On `finish()` the caller applies the returned
`ImmediateExpansion` through the existing path and `TextExpanderController.expansionApplied` still
records it — which is what keeps the single-backspace revert working, unchanged.

Correct `Placeholders.kt`'s KDoc: the two placeholders are no longer "not implemented".

- [ ] **Step 4: Run them and watch them pass**

Expected: PASS, 5 tests.

- [ ] **Step 5: Run the whole suite and build**

Expected: BUILD SUCCESSFUL both, `failures="0" errors="0"`.

- [ ] **Step 6: Commit and open the pull request**

```bash
git commit -m "feat(expander): fill {input:} and {choice:} from a form"
```

List every upstream file touched in the PR body: `InputLogic.java`, `LatinIME.java`.

---

### Task 7: On the phone

Not code. `./gradlew assembleOptimized` on the machine with the debug keystore, installed over the
existing build — never uninstalled.

- [ ] `;zj` → `Zjištění č. {input:Číslo}: {cursor}`: fill the number, Done, and check the text lands
      with the cursor after the colon.
- [ ] `;zj` again, Cancel: nothing inserted, `;zj` still in the field.
- [ ] `;dk` → `Děkuji, ozvu se {choice:zítra|do konce týdne}.`: both chips insert the right text.
- [ ] A form open, then switch apps: nothing inserted, no debris in either field.
- [ ] One backspace right after a confirmed expansion reverts it, as any other expansion.
- [ ] A snippet with no placeholder still expands with no form in sight.
