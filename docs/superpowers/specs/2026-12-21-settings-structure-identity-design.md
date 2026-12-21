# Settings: structure and visual identity

A redesign of the settings app's information architecture and its visual language. Not of any
individual setting, and not of the keyboard.

## Intent

Olda's report, in his words: the settings have no soul, they are hard to get an overview of, and
the icons repeat. The one concrete failure behind it is that he could not find per-app themes.

All three are literally true in the code, and they are three symptoms of the same thing: the
settings are an **inventory**, not a menu.

- `settings/screens/MainSettingsScreen.kt:59` draws **13 rows in a single ungrouped
  `PreferenceGroup`**. A comment there says the grouping was deliberately left out, because
  grouping would mean deciding a taxonomy nobody had asked for. Olda is now asking for it.
- **Icons repeat, literally.** `ic_settings_gesture` carries two home rows (Gesture typing,
  Gesture data), `ic_settings_default` two more (Expander, Theming) — and that second one is a
  generic placeholder drawable, not a symbol for anything. Ten distinct icons serve thirteen
  sections.
- **Every row in the whole of settings is visually identical**: a 32dp icon, a title, a chevron.
  No colour, no weight, no hierarchy. That is the whole of the "monotonous" complaint, and it has
  nothing to do with the Material 3 pass the fork already did (rounded group containers and 48dp
  rows are already in `settings/preferences/Preference.kt`).
- **Per-app themes are four levels down, inside a dialog.** Settings → Theming (row 11 of 13,
  wearing the placeholder icon) → scroll past the preview, the light/dark chips and the Shape,
  Typography and Motion categories → the Mode category → a row "Theme per app" →
  `AppThemesDialog` (`theming/settings/ThemeEditorScreen.kt:326`). The word "app" appears nowhere
  on the way, and `SettingsContainer.filter` only ever searches `Setting` objects, so a dialog's
  contents cannot be found by search at all.
- The only place in the entire app where you can see **your own keyboard** is `ThemePreview`,
  buried inside the theme editor.

### Why now

This is the second settings pass. The first one (rounded containers, 48dp touch targets) fixed the
*rendering* and left the *structure* alone, on purpose. The structure is now the whole of what is
left, and the fork has since added two sections of its own (Expander, Theming) that both landed on
the placeholder icon — so the problem is getting worse with each feature, not holding steady.

## Goals

1. **An overview is possible.** Looking at the home screen tells you what kind of thing lives
   where, without reading all thirteen labels.
2. **Every section's name is true**, i.e. names what is behind it. No "Preferences" inside
   settings; no row that hides three unrelated topics.
3. **Per-app themes are findable** — by browsing and by search.
4. **No icon appears twice, and no section wears a placeholder.**
5. **The settings feel like this keyboard's settings**, not like a generic Android preference
   tree. Olda's word was "individual".

## Non-goals

- Redesigning the ~300 individual preference rows inside the destination screens. Their internal
  category structure stays as upstream has it, apart from the one split named below.
- Changing any setting's behaviour, default, or preference key. Nothing a user has already
  configured may move or reset.
- Adding settings. This moves and renames; it does not extend.
- Touching the keyboard itself.
- Translating the new strings into the other 55 locales. English and Czech only, as the fork has
  done throughout.

## Anti-goals

Things that would make this a failure even if it shipped and looked good:

- **A setting becomes harder to find than it is today.** Search must still reach everything it
  reaches now. A reorganization that moves things behind one more tap without making the path
  obvious is worse than the flat list, because the flat list at least shows everything at once.
- **The merge gets unmanageable.** The fork is already at 129 upstream files and 3362 changed
  lines; `KeyboardSwitcher.kt` alone has 26 hunks. A settings redesign that rewrites upstream's
  screens would be paid for on every single upstream sync, for ever.
- **Decoration mistaken for identity.** Colour and icons that merely differ, without saying
  anything about what they mark, would answer "monotonous" and not "impersonal".

## Constraints

- **No `INTERNET` permission.** Nothing here needs the network; noted because icon sets and fonts
  are the usual temptation. Every icon is drawn in-repo as vector XML.
- **GPL-3.0 notices stay.** Every new file carries the `SPDX-License-Identifier: GPL-3.0-only`
  header the rest of the tree uses.
- **New work lives in its own files.** CLAUDE.md's rule, and the reason the merge is still
  tractable. See "Divergence budget" below for exactly what this costs in upstream files.
- **New English strings go into `values-en-rGB`, `-rAU`, `-rCA` and `-rIN` as well as `values`.**
  The phone's locale list is `[en_CZ, cs_CZ, de_CZ]` and Android resolves `en_CZ` to
  `values-en-rGB`; a string added only to the default file renders in American spelling under
  upstream's British neighbours. Czech goes in `values-cs`.
- **Search only sees `Setting` objects** registered through `SettingsContainer`. Anything reachable
  only from a dialog is invisible to it. This is the constraint that decides the per-app question.
- **The gesture-data section is temporary.** `END_DATE_EPOCH_MILLIS` is 1 Jan 2027 and the home row
  hides itself two weeks after that (`MainSettingsScreen.kt:94`). It must not be given a structure
  that needs redesigning in three weeks when it disappears, and its "HeliBoard Gesture Data Project"
  attribution is someone else's and is not renamed.

## Approaches

Three ways were sketched and shown as home-screen mockups. They differ in **what is the hero of
the home screen**.

### A — the keyboard is the hero

The home screen opens with a live keyboard preview and you navigate by touching it: tap a key →
key settings, the toolbar → toolbar, the suggestion strip → suggestions and correction, the
background → theme. A conventional list below carries the rest.

Strongest answer to "no soul", and it fixes per-app discoverability for free, because theme
settings end up where you can see the theme. Rejected because most of the ~300 settings have no
visible counterpart — vibration, clipboard, expander snippets, gesture data — so the list has to
stay anyway, and the result is two parallel navigation systems. On a phone the preview is also
small, and hit targets inside it are ambiguous.

### B — your themes are the hero

The home screen is a gallery of the user's themes: thumbnails, light/dark pairs, a badge on the
ones with a per-app rule. The functional settings go behind one door.

The most immediately "individual" of the three, and per-app becomes visible at a glance. Rejected
because it hides roughly 90% of the settings behind one generic row, which reproduces today's
problem one level down — and today's problem is the stated complaint.

### C — structure plus identity, no new navigation *(chosen)*

Grouped, renamed sections; one accent colour per group carried into its destination screen; a
bespoke icon per section; a live keyboard preview at the top of the home screen that is
also the way into theming.

Takes from A the part that works (the preview as the hero of the screen) without building
navigation on it. Olda chose C.

The reason to prefer it over A and B is specific rather than a compromise: both A and B buy
"soul" by sacrificing the findability of the couple of hundred settings that are not visual, and
Olda's concrete complaint was that he could not *find* something.

## The design

### Home screen: ten rows in four groups

The sketch Olda approved showed seven rows in three groups. That sketch was wrong: it quietly
dropped `PreferencesScreen` and its 63 items, which cannot be attached anywhere because they are
three unrelated topics under one name. The honest count is ten rows in four groups.

```
  ┌───────────────────────────────────────────┐
  │  [ live keyboard preview ]                │   ← tap → Vzhled a motivy
  │  Noc · 1 aplikace                         │
  └───────────────────────────────────────────┘

  Psaní
     (•)  Jazyky a rozvržení         cs, en
     (•)  Návrhy a oprava
     (•)  Psaní tahem

  Vzhled
     (•)  Vzhled a motivy
     (•)  Klávesy a lišta

  Chování
     (•)  Hmat a zvuk
     (•)  Schránka
     (•)  Expander

  Systém
     (•)  Pokročilé
     (•)  O aplikaci
```

`(•)` is a 28dp circle filled with the group's colour at low alpha, holding that section's icon in
the group's colour. Gesture typing keeps its `GestureAvailability.gestureDecodingAvailable()`
guard; gesture data becomes a row **inside** Psaní tahem rather than a home row, which is also what
lets it vanish in January without leaving a hole in the home screen.

### What moves, and what it costs

**Three re-parentings** — this is how the overlapping pairs are resolved. No upstream screen is
rewritten and no preference key moves.

| today | becomes | why there |
|---|---|---|
| home row "Secondary layouts" (`SecondaryLayoutScreen`, 80 lines, 2 settings) | a row inside **Jazyky a rozvržení** | a layout is a property of a language |
| home row "Dictionaries" (`DictionaryScreen`, 166 lines, no prefs) | a row inside **Návrhy a oprava** | dictionaries are what the suggestions come from |
| home row "Theming" (`ThemeEditorScreen`) | a row inside **Vzhled a motivy**, next to the colour-theme row | it is where you would look for it |

**One split.** `PreferencesScreen`'s 63 items become three screens. An earlier draft said the split
follows the `settings_category_*` markers already in its item list; that was wrong, and it broke
Goal 2 on the one screen this design invents. `settings_category_input` covers **13** items
(`PreferencesScreen.kt:46–63`) of which only five are haptics or sound — the other eight are popup
and hint behaviour, a per-app subtype rule and an emoji option. A screen called "Hmat a zvuk"
holding `PREF_SHOW_POPUP_HINTS` is exactly the kind of untrue name this redesign exists to remove.

So the split cuts finer than the markers:

| items | screen |
|---|---|
| `PREF_VIBRATE_ON`, `PREF_VIBRATION_DURATION_SETTINGS`, `PREF_VIBRATE_IN_DND_MODE`, `PREF_SOUND_ON`, `PREF_KEYPRESS_SOUND_VOLUME` | **Hmat a zvuk** |
| `settings_category_additional_keys` (7 items) + `PREF_SHOW_HINTS`, `PREF_POPUP_KEYS_HINT_ORDER`, `PREF_POPUP_KEYS_ORDER`, `PREF_SHOW_POPUP_HINTS`, `PREF_SHOW_TLD_POPUP_KEYS`, `PREF_POPUP_ON`, `PREF_SHOW_EMOJI_DESCRIPTIONS` + the toolbar's own items | **Klávesy a lišta** |
| `settings_category_clipboard_history` (5 items) | **Schránka** |
| `PREF_SAVE_SUBTYPE_PER_APP` | a row in **Jazyky a rozvržení** — it is a language rule, not an input one |

This is still three new `items` lists and still ten home rows: the popup and hint items join an
existing section rather than forming a new one. It is cheap in a specific way:
`createPreferencesSettings(context)` — the `Setting` factory, and the thing `SettingsContainer`
registers for search — stays a single untouched function. Only the three `items` lists are new, in
new files. No `Setting` is created twice, so `SettingsContainer`'s duplicate-key check stays happy.

**One reversal of a decision made on 2026-12-20.**
`docs/superpowers/specs/2026-12-20-per-app-theme-design.md:202` chose a dialog for per-app themes
over a screen, to save two hunks in `SettingsNavHost.kt`, reasoning that the list is normally a
handful of apps and that `ForcedSuggestionAppsDialog` shows the project already does app lists in
dialogs. Both of those are still true. What that reasoning did not weigh is that
`SettingsContainer.filter` never sees inside a dialog, so the feature is unreachable by search —
and the evidence that this matters is that the person who specified it could not find it a day
later. `AppThemesDialog` becomes `AppThemesScreen`, registered as a `Setting` so search reaches it,
reached from a visible row in **Vzhled a motivy**. Two hunks in a navigation file is a good price
for findability. The dialog's content and behaviour are unchanged; only its container and its
entry point change.

### Visual identity

Four decisions, all mine unless noted, and all reversible one at a time:

1. **Group colours, derived not hardcoded.** Each of the four groups gets one colour, computed from
   the app's Material colour scheme rather than written as a hex, so Material You keeps working and
   the settings follow the system theme the way the rest of the app does. The colour appears in
   two places: the icon container on the home row, and a thin accent in the destination screen's
   title area. Two placements is the budget; a third would be decoration.

   **How the accent reaches the title.** Every screen's title arrives as a plain `String` through
   `SearchSettingsScreen(onClickBack, title, settings)` and is drawn by `LargeFlexibleTopAppBar`
   inside `SearchScreen.kt:178`. There is no seam for a colour, so one has to be made, and the
   cheapest is a `CompositionLocal` holding the current section's accent, read once inside
   `SearchScreen.kt` — one hunk, reaching every screen, instead of a parameter threaded through
   twelve of them. The ten section screens each provide a value; a screen reached from one of them
   (`ColorsScreen`, `SubtypeScreen`, `PersonalDictionaryScreen`, `AppThemesScreen`,
   `DebugScreen`, `TypingStatsScreen`) inherits it, which is both free and right — a screen two
   taps inside Vzhled should still read as Vzhled. A screen reachable from two sections takes
   whichever one the user actually came through, which is what a `CompositionLocal` gives for free
   and a per-screen parameter would not.

2. **Ten bespoke icons, one visual language.** Drawn in-repo as 24dp vector XML in the outline
   style HeliBoard already uses (2dp stroke, rounded caps), one per section, none shared.
   `ic_settings_default` stops appearing on the home screen entirely. Material Symbols were
   considered and rejected: they are consistent and free, but they would make the screen look like
   every other Android app, which is the opposite of what was asked for.

3. **A live keyboard preview at the top of the home screen**, reusing `ThemePreview` rather than a
   new renderer. Tapping it opens Vzhled a motivy. This is the single biggest "soul" move in the
   design and the one piece taken from approach A: the home screen opens with *your keyboard*
   rather than with a word list.

   **It scrolls with the content; it is not pinned.** An earlier draft said pinned, which fights
   the collapsing `LargeFlexibleTopAppBar` the first settings pass added
   (`SearchScreen.kt:165`, `exitUntilCollapsedScrollBehavior`). `ThemePreview` draws four rows at a
   34dp base key height plus a suggestion strip — roughly 160dp — and a large collapsing title
   above a fixed 160dp mock leaves a phone almost no room for the rows underneath. Scrolling also
   means the home screen stays a plain `Column`, as it is today, instead of becoming a custom
   nested-scroll layout.

   **Its second line reads `<slot> · <n> aplikace`,** e.g. "Noc · 1 aplikace" — the slot, from
   `ThemeSlots.isNight`, and the per-app count. Not "the active theme's name", which an earlier
   draft said: the live slot's default is upstream's built-in `"light"`, so on a fresh install the
   name is a raw preference value, and `ThemeEditorScreen.kt:120` already treats that case apart
   (`isBuiltIn` → not editable). Where the theme is one of the fork's own, its name is appended;
   where it is a built-in or Material You, the slot alone stands, because the localised built-in
   names live in the picker and dragging that lookup onto the home screen buys nothing. **No raw
   preference value is ever printed.** The card refreshes through the existing
   `SettingsActivity.prefChanged` flow (the hack `PreferencesScreen.kt:39` already uses), because a
   Compose nav pop does not recompose the home entry on its own.

4. **The destination screens keep their current row rendering.** `PreferenceGroup` and
   `PreferenceCategory` are untouched and no preference row is restyled. `Preference` gains **one**
   thing: an optional `leading: @Composable (() -> Unit)?` slot, since `Preference.kt:81` takes a
   bare `@DrawableRes icon` rendered through `IconOrImage(icon, name, 32)` with no tint and no slot
   before the title, and the tinted 28dp container cannot be expressed without it. One hunk in a
   file the fork has already changed (+41/−11), against a parallel row renderer in the new home
   screen that would duplicate the 48dp `heightIn`, the paddings and the typography — the very
   centralisation the KDoc at `Preference.kt:65` was written to defend, and which would drift.
   Restyling 300 rows remains a non-goal.

### What search must reach

`createSettings` (`SettingsContainer.kt:67`) registers About, Appearance, Correction, Preferences,
Toolbar, Layout, Advanced and conditionally GestureTyping — **and nothing else**. Theming,
Expander, Dictionaries, Language and the gesture-data screen have no `Setting` at all today, so
search cannot find them by name at all, and never could.

That collides with the anti-goal, because this design pushes several of them one tap deeper:
Theming moves inside Vzhled a motivy, Dictionaries inside Návrhy a oprava, gesture data inside
Psaní tahem. Deeper *and* unsearchable is strictly worse than today. So the registration covers
**the ten section rows and every screen this design re-parents** — not only the new ones. Secondary
layouts is the one exception that needs nothing: its individual layout settings are already
registered through `createLayoutSettings`.

Searching "Motivy" and getting nothing, after a redesign whose trigger was not being able to find
per-app themes, would be the whole exercise failing on its own terms.

### Divergence budget

What this costs in upstream files, since the fork is already at 129 files and 3362 lines. An
earlier draft of this section claimed no destination screen was touched; that was false, and it
contradicted the re-parenting table three paragraphs above it. Every re-parenting adds a row
*inside* a destination screen, so five of them are touched:

- `settings/screens/MainSettingsScreen.kt` — replaced wholesale. Its 13-row body is one hunk and
  all of it goes, in favour of a new screen in the fork's own file. One hunk, total deletion: the
  same shape as `WelcomeWizard.kt`, which is the cheapest kind of divergence there is.
- `settings/SettingsNavHost.kt` — new routes for the three split screens and the per-app screen,
  minus the three no longer reached from home. Several hunks in one file.
- `settings/SettingsContainer.kt` — the new and re-parented screens' `Setting` factories.
- `settings/screens/PreferencesScreen.kt` — the three `items` lists leave; the factory stays.
- `settings/preferences/Preference.kt` — the `leading` slot. One hunk, already-forked file.
- `settings/SearchScreen.kt` — reads the accent `CompositionLocal`. One hunk.
- **Five destination screens, one or two hunks each**, each gaining a row:
  `LanguageScreen.kt` (today 0 fork lines), `AppearanceScreen.kt` (0), `ToolbarScreen.kt` (0),
  `TextCorrectionScreen.kt` (+16), `GestureTypingScreen.kt` (+50).
- `res/values*/strings.xml` — new section names, in `values`, the four English regional variants,
  and `values-cs`.

Three of those five destination screens the fork has never touched, which is the real price here
and is worth stating plainly rather than hiding in a summary line.

**The rejected alternative was to keep them pristine** by giving the fork its own screens that
re-list upstream's preference keys. It costs more, not less: it strands `AppearanceScreen`,
`ToolbarScreen` and `LanguageScreen` as dead composables, and it means copying conditional item
logic — `AppearanceScreen.kt:59–97` alone has seven `if` guards on split keyboard, borders,
day/night, emoji SDK and hint visibility. A copy silently stops tracking whatever upstream adds to
that list, which is a worse merge outcome than a one-hunk diff, not a better one. CLAUDE.md's rule
is "minimal changes to the original", and one row added to a list is exactly that.

## How it is verified

There are no Compose or Robolectric tests for any settings screen — `app/src/androidTest` holds
only `swipe/`, and nothing in `app/src/test` mentions `MainSettingsScreen`. A hand check on the
phone is the real acceptance test, but three things are too easy to break silently and too cheap to
guard to leave to the eye:

1. **`SettingsContainer` still constructs** after the split, without its duplicate-key
   `IllegalArgumentException` firing. The split re-slices item lists while `createPreferencesSettings`
   stays one function, so this is precisely the mistake the split could make.
2. **Every route reachable from the old home screen is still reachable.** Especially
   `SettingsDestination.Expander`, which `SettingsActivity.kt:143` uses as a `startDestination`
   when the keyboard hands clipboard text over — a route that is entered without the home screen
   existing at all, and which a navigation rewrite can strand without any visible symptom.
3. **No drawable appears twice across the ten home rows.** This is Goal 4, it has regressed twice
   already, and it is otherwise only ever checked by looking.

Everything else — that the groups read correctly, that the accent lands, that the preview is not
absurd on a real phone — is a hand check on the installed `optimized` build.

## Per-app suggestion overrides: checked, and left alone

The builder check raised `settings/dialogs/ForcedSuggestionAppsDialog.kt` (per-app suggestion
overrides, new in the fork) as having the same defect as per-app themes — an app list in a dialog,
therefore invisible to `SettingsContainer.filter` — and the claim was that the argument applies
"word for word". **It does not**, and the difference is the whole reason per-app themes were a
problem:

`TextCorrectionScreen.kt:212` registers it as a `Setting` under
`SuggestionOverride.PREF_FORCED_APPS`, with a title (`prefs_suggestion_override_apps`, "Force
suggestions in these apps") and a summary. So search *does* find the row, by title and by summary
words. `ThemeEditorScreen` has no `Setting` at all — that is why "Motivy" returned nothing, and it
is what made per-app themes unfindable. One feature is registered and one level from home; the
other was unregistered and four levels down inside a dialog.

So no anti-goal is breached by leaving it where it is, and the non-goals ("moves and renames
rather than extends") apply. It stays a dialog. What is genuinely true of it — that the app list
inside the dialog is not individually searchable — is equally true of the per-app theme screen's
list after this change, and is not a defect either: the apps are the user's own entries, not
settings.

## Left to the builder

- The exact four group colours, and how they are derived from `MaterialTheme.colorScheme`. The
  design fixes that they are derived and where they appear; it does not pick them.
- The ten icons' actual shapes.
- Whether the preview card is its own composable file or lives in the new home screen's file.
- Czech and English wording for the four group headings and the renamed sections. The names in the
  sketch above are proposals, not decisions.
- Whether gesture data, which disappears in January, is worth a bespoke icon or should reuse the
  gesture-typing one now that the two are no longer siblings on the home screen. Either is
  defensible; the duplication that Olda objected to was on the home screen, and after this change
  only one of the two is there.
