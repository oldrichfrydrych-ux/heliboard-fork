# Advanced theming — design

**Date:** 2026-11-25
**Spec:** [Keyboard fork – feature specs](https://claude.ai/artifact/BK8R52dT3yELmGTTkgpzb6), "Advanced theming" section
**Status:** approved — ready to plan

## Intent and why

A theme should be one named thing I can make, name, duplicate, assign to the Light slot
or the Dark slot, and carry between installs as a file. Today HeliBoard gives me half of
that: named colour themes with Light/Dark slots that already switch live. The other half
of what makes a keyboard feel designed — key shape and type — is a pile of unrelated
global preferences that no theme owns and no file carries.

Why now: theming is the last open item in Phase 1 of the spec's roadmap, and the
daily-driver gate ("a week as my only keyboard") waits on it. The expander was built
ahead of order; this closes the phase behind it.

## Goals

1. A theme is a named bundle covering shape, typography and background, attached to the
   same theme name HeliBoard already uses for colours.
2. Two slots — Light and Dark — each pointing at any saved theme, with a mode of Follow
   system (default), Always light, Always dark, or a time schedule.
3. Six shipped presets, seeded and resettable: Soft Lavender / Soft Night, Paper /
   Graphite, High Contrast Light / AMOLED Black.
4. A live keyboard preview at the top of the editor that updates as each token changes.
5. A contrast warning when a key label falls below 4.5:1 against its key.
6. Import and export as a versioned `.kbtheme` JSON file, local file only.

**Done when:** I can build a theme from scratch, assign different presets to Light and
Dark, and watch the keyboard switch live when the phone changes mode — with shape and
type changing too, not only colour.

## Non-goals

These were all considered and cut deliberately; each has a reason recorded under
"Decisions taken".

- Re-implementing colour presets, the per-colour editor, or day/night switching.
- Per-app theme override (spec marks it P3).
- Motion *animations*. Motion tokens are schema-only here; the P3 "Motion design" item
  turns them on.
- The Feedback group — popup, haptic strength, key sound.
- Per-theme font files and background images, and background blur.
- Per-slot key style (Material/Holo/Rounded) and per-slot key borders.
- Any theme gallery, sharing or download. There is no network in this app, ever.

## Anti-goals

Things that would make this a failure even if every goal above were met.

- **A theme switch that loses my landscape tuning.** The per-orientation and per-split
  scale preferences I have set by hand must survive applying a theme.
- **Scattered edits through HeliBoard's shared classes.** This has to stay mergeable
  against upstream, monthly, for years.
- **A knob that does nothing.** Any control shown in the editor must visibly change the
  keyboard.
- **Two sources of truth for colour.** One named theme, one colour store.
- **A theme that a settings restore silently loses.**

## Constraints

- GPL-3.0, derivative of HeliBoard. Licence and notices stay intact.
- No `INTERNET` permission. A `.kbtheme` moves only as a local file.
- `minSdk = 21`, `compileSdk = 37`. This rules out `StateListDrawable.getStateDrawable`
  (API 29) for corner radius, and `RenderEffect` (API 31) for background blur — which is
  one reason blur is cut.
- New code in its own files; shared files get the smallest possible hook.
- The app keeps installing beside a stock HeliBoard (`cz.olda.keyboard`).
- Upstream is currently level with this fork (`upstream/main` = `10638635`, our base).

## What already exists upstream

Read this before planning. Most of the colour half of "advanced theming" is already
built, and two rows below correct what an earlier draft of this document got wrong.

| Piece | Where | State |
|---|---|---|
| Named colour themes, with rename and collision handling | `KeyboardTheme.kt` — `readUserColors`, `writeUserColors`, `readUserAllColors`, `renameUserColors`; keys `user_colors_<name>`, `user_more_colors_<name>`, `user_all_colors_<name>` | Done, three levels of colour depth |
| Light and Dark slots, live day/night switch | `PREF_THEME_COLORS`, `PREF_THEME_COLORS_NIGHT`, `PREF_THEME_DAY_NIGHT` | Done, colours only |
| ~45 colour tokens and a per-colour editor | `Colors.kt` (`ColorType`, `DefaultColors`, `DynamicColors`), `ColorsScreen.kt`, `ColorThemePickerDialog.kt` | Done |
| Material You dynamic colours | `THEME_DYNAMIC`, `DynamicColors` | Done, already per slot |
| 16 colour presets, read-only in the picker | `KeyboardTheme.getAvailableDefaultColors` (`:68`), colours in a `when` per preset in `getThemeColors` (`:147+`) | Done. The picker gives built-ins no Edit and no Delete |
| **Colour import/export — exists** | `ColorThemePickerDialog.loadColorString` (`:257`) reads two legacy JSON shapes from a file *or* the clipboard; `ColorsScreen` writes one via `getColorString` | Done. An earlier draft of this document wrongly said no import/export existed |
| Shape values: key gap, keyboard height, bottom row, bottom and side padding, split spacer | `Settings.java` — `readKeyGapScale`, `readHeightScale`, `readBottomRowScale`, `readBottomPaddingScale`, `readSidePaddingScale`, `readSplitSpacerScale` | Exist as global prefs, per orientation and split; **no theme owns them** |
| Typography: label and hint font scale, one custom font file | `SettingsValues.java:337-338`; `Settings.getCustomFontFile` — a single `custom_font` path with a one-slot cache in `KeyboardTypeface` | Global, one slot; **no theme owns them** |
| **Background image — already night × landscape aware** | `Settings.getCustomBackgroundFile` (`:518`) — four fixed paths, `custom_background_image[_landscape][_night]` | An earlier draft wrongly called this simply "global" |
| Key borders on/off, three styles | `PREF_THEME_KEY_BORDERS`, `PREF_THEME_STYLE`, consumed in `getKeyboardTheme` (`:117-127`) to pick one of five XML themes | Global; drives view inflation, so not hookable as a default |
| Live keyboard preview in the editor | — | **Does not exist.** The `@Preview` in `ColorsScreen.kt` is a Compose dev preview |
| Contrast helper | `isGoodContrast` (`latin/utils/ColorUtil.kt:17`) is **Euclidean RGB distance** (`> 80*80`), not a contrast ratio | **Cannot express 4.5:1.** `ColorUtils.calculateContrast` is already on the classpath |

## Approaches

Three were considered. C was chosen.

**A — Extend upstream's pref-prefix scheme.** Add `user_shape_<name>` and friends,
mirroring `writeUserColors`. Native to upstream, and the settings backup keeps working
for free. Rejected: it spreads changes through `KeyboardTheme.kt`, `Settings.java` and
`AppearanceScreen.kt` — the scattered-edit pattern the project rules forbid — and
multiplies badly against the per-orientation and per-split variants.

**B — One full theme bundle, colours included.** A `@Serializable KbTheme` covering every
token group with its own store and resolver. Cleanest single model. Rejected: a second
source of truth for colour, and it re-implements colour presets, which the project rules
explicitly forbid.

**C — Bundle the missing groups only; reuse upstream for colour. Chosen.** A theme name
stays upstream's theme name. A new module attaches the groups upstream lacks to that same
name, and adds what exists nowhere: the preview, a real contrast check, `.kbtheme`, the
extra modes, and the seeded presets. Colour keeps flowing through `readUserColors` and
the existing editor, untouched. Smallest new surface, no duplicated colour model.

## Decisions taken

Each of these resolves a question a fresh engineer raised against the first draft.

**Presets are seeded as ordinary user colour themes at first run.** A slot preference
accepts exactly two kinds of name — a built-in from `getAvailableDefaultColors`, or a
user theme discovered by scanning `user_colors_*` keys. There is no read-only user theme
in between. Making the six presets genuinely read-only would mean six new branches in
`getAvailableDefaultColors` *and* six in `getThemeColors`, inside `KeyboardTheme.kt` —
real monthly merge risk for a cosmetic property. So they are seeded as user themes:
editable and deletable, with a **Reset shipped presets** action in place of read-only.
`ShippedThemes.kt` stays the single source for their values; seeding writes both the
colour entries and the bundle.

**The Feedback group is cut from v1.** The precedence rule below works by *absence* of a
preference key, and the shape sliders cooperate — `KeyboardScaleDialog` and
`SliderPreference` deliberately `remove(key)` at the built-in default. `SwitchPreference`
does not: it always `putBoolean` (`SwitchPreference.kt:66`). So once popup-on, vibration
or sound has ever been toggled, the key exists forever and a theme could never set it,
with no UI to clear it — a dead knob, which is an anti-goal. Making it work means a
tri-state across `SwitchPreference`, `SliderPreference`, `KeyboardScalePreference` and
`AppearanceScreen`, far outside this piece of work.

**Fonts and background images stay global and out of themes.** Both are single fixed-path
files today, with their own caches and their own entries in `backupFilePatterns`
(`BackupRestorePreference.kt:342-351`). Making them per-theme needs per-theme filenames,
a theme-keyed cache, cleanup on delete and backup changes. So Typography means sizes and
weight, not a font file; Background means solid or gradient, not an image. Blur is cut
regardless — `RenderEffect` is API 31 and `minSdk` is 21.

**Key style and borders stay global.** Both are read in `getKeyboardTheme` *before* view
inflation, to pick one of five XML themes, so neither is a default-replacement hook; per
slot would need a hook there plus a keyboard reload path. Both slots therefore share one
style and one border setting, and **border width applies only when borders are on**.

**Shadow depth is cut.** There is no elevation or shadow anywhere — the only
shadow-like element is a 1dp bottom bevel (`key_bottom_bevel_lxx_base`) that exists only
inside the `_border` drawables. Nothing to scale.

**One key-gap token, not two.** `KeyboardParams.java:246` multiplies *both* the
horizontal and the vertical gap by the same `sv.mKeyGapScale`. Separate horizontal and
vertical tokens would need a new scale field threaded through `KeyboardParams`, not a
hook. v1 ships one gap token driving both.

**The contrast check uses `ColorUtils.calculateContrast`,** not `isGoodContrast`, which
cannot express a ratio. It warns **only in the editor, only on the theme being edited** —
never on built-in or Material You themes, whose colours the user cannot edit and where
`determineUserColor` derives colours using `isGoodContrast` itself, so a WCAG warning
would contradict the derivation by construction.

**`ThemeStore` rides on `context.prefs()`,** exactly as `expander/SnippetStore.kt` does.
The settings backup serialises only `prefs().all` and `protectedPrefs().all`, so a
genuinely separate prefs file would be silently dropped by a restore while the colours
survived — an anti-goal. (The first draft of this document described `SnippetStore`
wrongly; this is the correction.)

**Bundles are keyed by the colour theme name, with two hooks to keep them in step.**
`ColorsScreen.kt:138` calls `renameUserColors` on every keystroke, so names walk through
intermediate values; mirroring each step is wasteful but *correct*, and it lands on the
final name. Deletion is hooked separately because it happens inline in
`ColorThemePickerDialog` (`:244-246`). Because presets are seeded as colour themes and the
editor only ever creates a bundle for a name that already has colour entries, a bundle can
never exist without a colour entry — so `getExistingThemeNames` needs no change and the
collision hazard does not arise.

**"Always dark" gets a new preference.** `PREF_THEME_DAY_NIGHT` is a single boolean, and
`isNight = ResourceUtils.isNight(res) && dayNightPref` (`KeyboardTheme.kt:136-141`) — with
it off you always get the **Light** slot, so "Always dark" is not expressible today. Goal
2 asks for four modes, so this takes one new preference plus one hook in
`getColorsForCurrentTheme`, which also evaluates the schedule. Note `SettingsActivity.forceNight`
already short-circuits that line, but it is a transient settings-preview flag and is not
reused.

**`.kbtheme` is its own format; the existing colour Load/Save stays put.** The legacy
clipboard/file colour exchange in `ColorThemePickerDialog` is untouched and keeps working.
`.kbtheme` import does not attempt to parse the two legacy shapes.

## How it works

### Module layout

All new code in `app/src/main/java/helium314/keyboard/theming/`. The package stays under
`helium314.keyboard` so upstream merges keep working; every file is new, so no upstream
file can collide.

| File | Holds |
|---|---|
| `ThemeTokens.kt` | `@Serializable` data classes per token group, and a `KbTheme` aggregate |
| `ThemeStore.kt` | One JSON blob per theme name in `context.prefs()`; seeding and reset |
| `ThemeSlots.kt` | Mode (Follow system / Always light / Always dark / Schedule), schedule times, and which theme is active now |
| `ThemeResolver.kt` | The single question shared files ask: is a theme active, and what does it say for this token? |
| `ShippedThemes.kt` | The six presets as code-defined values, the source for seed and reset |
| `KbThemeFile.kt` | `.kbtheme` read and write, schema version, validation |
| `ThemeContrast.kt` | The 4.5:1 check via `ColorUtils.calculateContrast` |
| `ThemeDrawables.kt` | The code-built rounded key state list (see "Key corner radius") |
| `settings/ThemeEditorScreen.kt` | The editor, with live preview and inline contrast warnings |
| `settings/ThemePreview.kt` | The live keyboard preview composable |

### Token groups the bundle owns

Only groups upstream does not already attach to a theme name. Colour is deliberately
absent — it stays upstream's.

| Group | Tokens |
|---|---|
| Shape | key corner radius, key gap (drives horizontal and vertical together), keyboard height, bottom row scale, bottom and side padding, border width (borders on only) |
| Typography | label size, label weight (normal or bold via `Typeface`), hint size |
| Background | solid colour or gradient |
| Motion | profile (Soft / Stock / Off), duration multiplier — **schema only, no controls** |

### Precedence: how a theme value reaches the keyboard

Every shape value already funnels through a static accessor in `Settings.java` shaped like
`prefs.getFloat(keyForThisOrientation, builtInDefault)`. The hook replaces the **default**,
not the lookup:

```java
// Settings.java, readKeyGapScale — the whole change
return prefs.getFloat(
    SettingsKt.createPrefKeyForBooleanSettings(PREF_KEY_GAP_SCALE_PREFIX, index, 2),
    ThemeResolver.keyGapScale(prefs, defaultValue));   // was: defaultValue
```

So: **an explicit per-orientation preference wins, otherwise the active theme's value,
otherwise the built-in default.** That satisfies the landscape-tuning anti-goal — values
set by hand are never overwritten or erased, and switching themes cannot destroy them.

This works precisely because the shape sliders remove their key at the built-in default.
It is the reason the Feedback group is cut rather than forced.

### Hook sites

Thirteen lines across five upstream files. All logic lives in the new module.

| File | Hook |
|---|---|
| `Settings.java` | Six accessors: `readKeyGapScale`, `readHeightScale`, `readBottomRowScale`, `readBottomPaddingScale`, `readSidePaddingScale`, `readSplitSpacerScale` — default replacement |
| `SettingsValues.java:337-338` | `mFontSizeMultiplier`, `mHintFontSizeMultiplier` — default replacement |
| `Settings.readUserBackgroundImage` | Return the theme's gradient when it sets one and no image file exists |
| `Colors.selectAndColorDrawable` | Return the code-built rounded state list when the theme sets a radius |
| `KeyboardTheme.getColorsForCurrentTheme` | Resolve the four-way mode and the schedule into `isNight` |
| `KeyboardTheme.renameUserColors` | Move the bundle with the name |
| `ColorThemePickerDialog` (`:244-246`) | Delete the bundle with the colour entries |

### Key corner radius

The one token that is not a preference today, and the drawables are less uniform than the
first draft assumed:

- `btn_keyboard_key_lxx_base.xml` — the **default** borderless Material theme: bare
  `@color/key_background_lxx_base`, **no shape and no corners at all**.
- `btn_keyboard_key_normal_lxx_base_border.xml` — layer-list, radius **5dp**, 1dp bevel.
- `btn_keyboard_key_normal_rounded_base_border.xml` — **10dp**; the functional variant is
  **500dp** (a pill).
- Holo — **9-patch PNGs**, which a `GradientDrawable` cannot reproduce.

Two further constraints: colouring is `DrawableCompat.setTintList` with
`PorterDuff.Mode.MULTIPLY` (`Colors.kt:320`), so a code-built drawable needs a **white
base** to tint correctly; and `selectAndColorDrawable` covers only key, functional,
spacebar, action and popup-keys backgrounds — the popup panel, key preview and suggestion
backgrounds carry their own radii from elsewhere.

Decision: **radius applies only where rounding already exists** — the Material border and
Rounded styles. Holo is excluded (9-patch), and the borderless default is *not* given
rounding it never had, so the token is simply inactive there and the editor says so. When
a radius is set, `ThemeDrawables.kt` builds a `StateListDrawable` of white
`GradientDrawable`s matching the states the XML declares, and `selectAndColorDrawable`
returns that; otherwise the XML drawable is returned exactly as today. No API gate, and
nothing changes for an unthemed keyboard. The other rounded surfaces keep their own radii
in v1; making them follow is a known, deliberate inconsistency.

### Light and Dark slots

Reuse upstream's slots rather than adding new ones. `PREF_THEME_COLORS` and
`PREF_THEME_COLORS_NIGHT` already name a theme per slot, and HeliBoard already resolves
which is active per night/day at read time. `ThemeSlots` reads those same two keys, so a
theme assigned in the existing Appearance screen is the theme the bundle applies — one
assignment, not two. Mode and schedule are resolved in the single
`getColorsForCurrentTheme` hook.

### `.kbtheme` format

Versioned JSON, `"schema": 1`, matching the spec's example:

```json
{
  "schema": 1,
  "name": "Soft Lavender",
  "mode": "light",
  "surfaces": { "background": "#ECE9F5", "key": "#FFFFFF", "functionalKey": "#DCD7EC" },
  "text": { "keyLabel": "#1F1B3A", "hint": "#5D5875" },
  "accent": "#CFC7FF",
  "shape": { "keyRadius": 12, "keyGap": 5, "keyHeight": 50 },
  "motion": { "profile": "soft", "duration": 1.0 }
}
```

Export gathers the bundle from `ThemeStore` plus the colours from `readUserColors` /
`readUserAllColors` and writes one file. Import validates the schema version, takes a name
through the existing `getUnusedThemeName`, and writes to both stores. Unknown keys are
ignored rather than rejected, so a later-version file still imports what it can. No font
or image bytes travel in the file — see "Decisions taken". Local file only: share-sheet
out, document-picker in, no network path at all.

### Editor

A new screen, not a change to `ColorsScreen.kt`, which keeps doing colours. At the top, a
live keyboard preview that re-renders as each token changes, shown in both Light and Dark.
Below it, the token groups, with the radius token marked inactive on styles that do not
support it. Contrast warnings appear inline beside the offending token. Undo within the
editor, and a reset to the preset's original values from `ShippedThemes.kt`.

## What's left to the builder

- Exact token value ranges, step sizes and defaults per token.
- The six presets' values. Soft Lavender's colours are pinned by the JSON above, taken
  from the spec; the other five are the builder's to pick within their stated character
  (Paper: warm, low contrast; Graphite; High Contrast Light; AMOLED Black; Soft Night).
  The [motion prototype](https://claude.ai/artifact/GAicQNnEsPVCkTAD9vMer2) is the visual
  reference for Soft Lavender if it can be opened; the JSON above is enough if not.
- How the live preview renders — a real `KeyboardView` in an `AndroidView`, or a Compose
  mock. A real view is truer but heavier inside a settings screen.
- Whether the editor is one screen with collapsible groups or a group-per-screen hierarchy.
- Whether the schedule stores two local times or a named window, and what it does across a
  device reboot.
- Which token pairs beyond key label against key get a contrast warning (hint text,
  suggestion text, functional and action keys, spacebar all have their own colours), and
  whether a warning ever blocks saving. It should not.
- Test strategy. At minimum: `ThemeStore` round-trip; `.kbtheme` round-trip including a
  file with unknown keys; the precedence rule (explicit pref beats theme beats default);
  bundle follows a rename and dies with a delete; and the contrast check against
  known-failing pairs.
- Where the Theme entry sits in settings navigation relative to Appearance and Colors.
