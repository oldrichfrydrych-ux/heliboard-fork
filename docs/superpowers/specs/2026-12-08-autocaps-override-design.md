# Auto-capitalisation override — design

**Size: a small change.** One new file, six lines across four existing files, two strings.

## Intent and the why

Olda reported on 2026-12-08 that auto-capitalisation "doesn't work" — it is switched on, but the
first letter of a sentence stays lowercase. On a follow-up it turned out to be **contextual**: it
works in SMS and Google Keep, and not in search fields.

That is not a defect. `CapsModeUtils.getCapsMode` returns early with caps off whenever the editor's
`inputType` requests neither `CAP_MODE_SENTENCES` nor `CAP_MODE_WORDS`:

```java
// CapsModeUtils.java:73
if ((reqModes & (TextUtils.CAP_MODE_WORDS | TextUtils.CAP_MODE_SENTENCES)) == 0) {
    return TextUtils.CAP_MODE_CHARACTERS & reqModes;
}
```

`reqModes` is the raw `inputType` from `EditorInfo`. SMS and Keep set `textCapSentences`; search
boxes deliberately do not, because a query is not a sentence. Gboard behaves the same way. The
keyboard is obeying the app.

So this is a **feature, not a fix**: a setting that capitalises sentences anyway, for a user who
wants it everywhere. Olda asked for it explicitly after the diagnosis was put to him.

## Goals

- A single setting that makes sentence capitalisation work in fields that decline it.
- Reuse upstream's sentence detection exactly — no second implementation of "where does a sentence
  begin".
- Stay mergeable: the behaviour lives in a new file, and the touches to HeliBoard's own classes are
  one line each.

## Non-goals

- Per-app or per-field configuration. One switch.
- Changing what happens in fields that already request capitalisation.
- `CAP_MODE_WORDS` or `CAP_MODE_CHARACTERS` overrides. Sentences only.

## Anti-goals

Failures even if it technically works:

- **Capitalising a password.** The field is excluded, no exceptions.
- **Capitalising a URL or an email address.** Same.
- **A capital that cannot be removed.** Shift must still override, as it does today; this changes
  the *initial* state only.

## Constraints

- `getCurrentAutoCapsState` runs on the shift-state update path, so it must not read
  `SharedPreferences`. The flag is cached in `SettingsValues`, exactly as `mAutoCap` already is.
- No new dependencies. No `INTERNET`, which this does not go near.
- The project's rule that new features live in their own files.

## Approaches

**A — widen `inputType` at the single call site (chosen).** In
`InputLogic.getCurrentAutoCapsState`, pass the inputType through a new
`AutoCapsOverride.widen(inputType, settingsValues)` before handing it to
`getCursorCapsMode`. When the override is on and the field is eligible, it ORs in
`TextUtils.CAP_MODE_SENTENCES`; otherwise it returns the inputType unchanged. Everything downstream
— sentence-boundary detection, abbreviation handling, the composing-text branches in
`RichInputConnection` — is upstream's and untouched. One hook, one line.

**B — change the early return in `CapsModeUtils.getCapsMode`.** Rejected: that is a shared static
utility with no access to settings, also reached from the spell-checker path, so the override would
leak into places that never asked for it and the function would need a new parameter threaded
through every caller.

**C — force the shift state in `KeyboardState`.** Rejected: shift state is the UI's view of caps.
It would light the shift key up but would not reach the caps mode that suggestion capitalisation
reads, so the strip and the committed text could disagree. It also means fighting an existing state
machine instead of feeding it a correct input.

## The design

**New file:** `app/src/main/java/helium314/keyboard/autocaps/AutoCapsOverride.kt`

- Owns its preference key as a private constant (`auto_cap_override`), the pattern `SnippetStore`
  already uses for the expander's own prefs, so no key is added to `Settings.java`.
- `isEnabled(prefs): Boolean`.
- `widen(inputType: Int, settingsValues: SettingsValues): Int` — returns `inputType` unchanged
  unless **all** of these hold, in which case it returns `inputType or CAP_MODE_SENTENCES`:
  - the override is enabled (read from the cached flag, not from prefs);
  - `settingsValues.mAutoCap` is true — the override extends auto-capitalisation, it does not
    resurrect it when the feature is off;
  - the field is `TYPE_CLASS_TEXT`;
  - `!InputTypeUtils.isAnyPasswordInputType(inputType)`;
  - `!InputTypeUtils.isUriOrEmailType(inputType)`;
  - the field does not set `TYPE_TEXT_FLAG_NO_SUGGESTIONS` — **added after review**: such a field
    declares it is not natural-language text (a licence key, an alphanumeric 2FA code), and
    HeliBoard already reads the flag that way in `InputAttributes` to suppress the strip and
    autocorrect. Unlike a username, this field *does* carry a signal, so the accepted limitation
    below does not cover it;
  - the field requests no caps mode of its own — if it already sets `CAP_SENTENCES`, `CAP_WORDS` or
    `CAP_CHARACTERS`, there is nothing to widen and we leave it alone.

**Touches to existing files, one line each:**

| File | Change |
|---|---|
| `SettingsValues.java` | a `public final boolean mAutoCapOverride` field, assigned beside `mAutoCap` |
| `InputLogic.java` | wrap `inputType` in `AutoCapsOverride.widen(...)` at the `getCursorCapsMode` call |
| `TextCorrectionScreen.kt` | one `Setting` row, plus its key in the screen's key list |
| `strings.xml`, `strings-cs.xml` | a title and a summary |

**Default: on.** Olda asked for the behaviour, and a default of off would mean the complaint that
started this is still true after installing. Flipping it is a one-word change if he prefers.

## Known limitation, stated on purpose

**A username field and a search field are indistinguishable.** Both are
`TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_NORMAL` with no caps flag, because `autoCapitalize="none"`
in a layout produces the absence of a flag, not a flag of its own. So the override will capitalise
the first letter of a username or a handle too. There is no signal in `EditorInfo` that separates
them; the only cures are a per-app allowlist (a non-goal) or pressing shift. This is the price of
the feature and it should be in the setting's summary text, not just in this document.

The limitation is this narrow on purpose. Where a field *does* signal that it is not prose, that
signal is honoured — see the `TYPE_TEXT_FLAG_NO_SUGGESTIONS` exclusion above, which covers the
licence-key and 2FA cases that would otherwise have been swept up by "we cannot tell".

## What's left to the builder

- Whether `widen` takes `SettingsValues` or the two booleans it needs — a readability call.
- The exact wording of the two strings, Czech included.
- Unit tests: `widen` is a pure function of `(inputType, flags)`, so the eligibility matrix is
  straightforward table-driven coverage. One case per exclusion, plus a field that already asks for
  caps, plus the plain search-field case that is the point of the feature.
- **Device verification is required, not optional.** Nothing in this project's test setup exercises
  the IME in the real framework. The check is: a search field capitalises, SMS still capitalises
  once (not twice), a password field does not, a URL field does not.
