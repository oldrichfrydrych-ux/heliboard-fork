# Auto-capitalisation override — what is still open

The feature is built, reviewed and merged-ready on `feat/autocaps-override`. This records what was
*not* verified and what was deliberately left, because the working ledger lives in git-ignored
scratch and that is how the recorded gesture dataset's pointer was lost.

## Needs Olda, not code

**The typing half of the device checklist has never been walked.** Nothing in this project's test
setup exercises the IME in the real framework, and the text expander shipped broken through three
merged PRs for exactly that reason. Unit tests: 683 total, 8 known pre-existing failures, 16 for
this feature. That says the eligibility logic is right. It says nothing about the keyboard.

What adb could reach was walked on 2026-12-08 — see the next section, which also corrects a claim
here. Install `assembleOptimized` (over `adb install -r` the IME stays selected), then:

| Check | Expected |
|---|---|
| A search field — system Settings search, or Keep's search | first letter capitalises |
| **Not** Chrome's omnibox | it is `TYPE_TEXT_VARIATION_URI` and excluded *by design*. Testing there records a false failure, and the obvious "fix" breaks the URL anti-goal |
| SMS | still capitalises, exactly once, and `e.g.` does not start a new sentence |
| A password field | no capital |
| A URL field | no capital |
| A `textNoSuggestions` field (licence key, 2FA) | no capital |
| Shift on a forced capital | the capital still comes off |
| The setting off | search stops capitalising, SMS unaffected |
| Auto-capitalisation itself off | the override row disappears |

Read the real `inputType` rather than guessing: which real-world search fields are
`VARIATION_NORMAL` versus `URI` or `WEB_EDIT_TEXT` decides whether the feature fires where the
original complaint was.

**Use `adb shell dumpsys input_method`** with the field focused, and read `inputType` out of the
current `EditorInfo`. An earlier version of this note said to read it off logcat because
"`InputAttributes` dumps the flag names in a debug build" — **that is wrong and was never true.**
`InputAttributes.dumpFlags` is private, marked `@SuppressWarnings("unused")`, and has no callers
anywhere; it is dead code inherited from upstream. No build logs it. The `optimized` build that is
the one to install is not debuggable either, so there is no logcat route at all without adding a log
line and rebuilding.

Only a device run can settle: whether the shift key's visual state and the committed character
agree in a widened field (the `getActualCapsMode` → `KeyboardState` loop has no JVM test), the
`e.g.` abbreviation case over a real `InputConnection`, and whether the Compose row renders and
`SettingsContainer` accepts the key at runtime.

## What the device walk did settle (2026-12-08, OnePlus CPH2493, Android 16)

Walked over wireless adb, not a cable. The `optimized` build was installed over the previous one
and read back with `uiautomator dump` and `dumpsys input_method`; nothing below is a screenshot
impression.

- **The Compose row renders and `SettingsContainer` accepts the key.** The Text correction screen
  shows the title and the summary. One of the three "only a device run can settle" items above is
  settled.
- **Both switches default on** — `auto_cap` and `auto_cap_override` each dump `checked="true"` on a
  build installed over the previous one, so the override ships enabled as designed.
- **`adb install -r` does *not* deselect the IME.** The instruction above to re-select it afterwards
  is wrong for this route: `mCurId` stayed `cz.olda.keyboard.debug/helium314.keyboard.latin.LatinIME`
  straight through the install.
- **The `inputType` measurement the note asked for.** Two real search fields on this phone, read out
  of `dumpsys input_method`:

  | field | `inputType` | decodes to |
  |---|---|---|
  | Tactus's own settings search | `0x8001` | `TYPE_CLASS_TEXT` + `VARIATION_NORMAL` + `FLAG_AUTO_CORRECT`, `imeOptions` carrying `IME_ACTION_SEARCH` |
  | Nova Launcher's search | `0x1` | `TYPE_CLASS_TEXT` + `VARIATION_NORMAL`, no flags at all |

  Neither is `VARIATION_URI` or `VARIATION_WEB_EDIT_TEXT`, and neither sets
  `TYPE_TEXT_FLAG_NO_SUGGESTIONS`. Both are therefore widened, so the feature does fire on the kind
  of field the original complaint was about. **Two fields is not a survey** — it is what the IME's
  retained history happened to hold.
- **Not measured: system Settings' own search bar.** Its `searchView` is a clickable `ViewGroup`, and
  an injected `input tap` on it does not open the search activity, so no field ever took focus and no
  `EditorInfo` was ever produced. That one row of the checklist is still open.

### The spelling clash the screen exposed

Reading the live screen turned up a real bug: the phone renders upstream's **British**
"Auto-capitalisation" / "Capitalise the first word of each sentence" directly above the new row's
**American** "Capitalize in more fields". `values/strings.xml` is American throughout and the new
strings matched it, so the default file was never the problem. The cause is that
`values-en-rGB`, `-rAU`, `-rCA` and `-rIN` all translate `auto_cap` and `auto_cap_summary` but had no
entry for the two new keys, so those fell back to the American default. Fixed by adding British
`auto_cap_override` and `auto_cap_override_summary` to all four.

This also falsifies `CLAUDE.md`'s claim that the default and Czech files are the only two this phone
reads. Its locale list is `[en_CZ, cs_CZ, de_CZ]`, and Android resolves `en_CZ` to `values-en-rGB`.

### Still needs Olda's thumb

Every capitalisation check in the table above. `adb shell input text` writes straight to the
`InputConnection` and never reaches the IME, so it cannot exercise `getActualCapsMode`, the shift
key's visual state, or the `e.g.` abbreviation case. No amount of adb substitutes for typing.

## Deferred on purpose

From the whole-branch review, judged minor and left:

- `a number field is untouched` would still pass with the input-class check deleted, because
  `TYPE_NUMBER_FLAG_DECIMAL == TYPE_TEXT_FLAG_CAP_WORDS`. `a phone field is untouched` is the test
  that really guards it. The "checked before any flag, on purpose" comment in `AutoCapsOverride.kt`
  overstates: with both checks present the ordering is immaterial to behaviour.
- The plan's Review Focus 1 and the test KDoc claim that widening a `CAP_WORDS` field would
  capitalise twice over. It would not — `InputLogic.getActualCapsMode` only distinguishes
  `CAP_MODE_CHARACTERS` from non-zero, so `WORDS` and `WORDS|SENTENCES` behave identically. The
  exclusion is still right ("a field that already decided keeps its policy"); the stated harm is wrong.
- The `autoCap` parameter of `widen` is unreachable in production: `getCurrentAutoCapsState` returns
  `CAP_MODE_OFF` before `widen` is called. Kept as insurance against a moved call site.
- `TYPE_CLASS_DATETIME` has no test, though it is named alongside number and phone. Same branch.
- The touch to `InputLogic.java` reflows the call to four lines, where the plan promised one.
- Czech `kapitalizovat` is a loanword that reads like jargon; kept because the neighbouring
  `auto_cap_summary` already uses it and consistency won.

## Not changed, and why

- `getCurrentAutoCapsState` reads the raw `ei.inputType`, not the `AppWorkarounds`-adjusted type
  that `InputAttributes` caches. Pre-existing upstream behaviour. It also means `widen` never sees
  the `textNoSuggestions` flag that `AppWorkarounds` adds for Firefox web fields — so excluding
  that flag does not switch the feature off in Firefox.
- A hidden settings row stays registered, so settings search can surface a toggle that does nothing
  while auto-capitalisation is off. Identical to every autocorrect-conditional row on that screen.
- `TYPE_TEXT_VARIATION_PHONETIC` and `_FILTER` are widened; both behave like the search case.
- The other 55 locale files are untranslated. `CLAUDE.md` scopes this phone to default plus Czech.
