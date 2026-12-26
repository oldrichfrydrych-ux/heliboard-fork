#. Added while building: its guard against opening a page twice now also works for routes with an argument (the language page had the same defect) |
| `settings/preferences/ReorderSwitchPreference.kt` | an optional description, so the row can say *Own: 3* |
App profile (T6): design

**Status: approved on 2026-12-26**, with all three decisions below. That also answers R3 of
the assignment (see *Decisions*).

## Intent

One screen that shows, for a chosen app, everything the keyboard does differently there, and lets it
be changed: what exists today in three places, plus height, pinned toolbar keys and the default
snippet folder.

## What reading the code added

1. **The app is known early enough.** `SettingsValues` records the app (`AppThemes.rememberApp`)
   before it reads the height and builds the colours, and it is built again for each new text field.
   `AppThemes.current` is null in Tactus's own settings, so a profile cannot leak into them.
2. **Height should not need the views rebuilt.** A new field already reloads the keyboard with the
   geometry from the settings, the cached layouts are keyed by height, and the text scale is worked
   out again with each keyboard. This follows from the code and is the first thing to verify.
3. **Pinned keys do need something.** The strip creates their buttons once, when the view is built.
4. **Pinning by a long press writes the shared list.** Left alone, a long press in an app with its own
   keys would change every *other* app and not this one.
5. **The snippets panel remembers the last tapped folder** for as long as its view lives. A default
   folder must not overwrite that for apps without a profile.
6. **The language is recorded, not configured.** With *Remember language per app* on, every app where
   the language was switched has an entry, and automatic backups leave those entries out.
7. A rebuild for a changed theme costs 10 to 49 ms on the phone
   (`notes/2026-12-20-per-app-theme-measurement.md`). T6 must not add a reason for one.

## The screens

*Theme per app* becomes **Apps**, at the same address, so the rows leading to it and the settings
search keep working.

```
  <-  Apps                                <-  Signal
  ------------------------------          -----------------------------------
  In these apps the keyboard              LOOK
  behaves differently.                    Day theme               Paper
                                          Night theme             As elsewhere
  [ ] Signal                              Height                  90 %
      Theme, height 90 %                      ----o-----  70 % to 130 %
  [ ] IDOS
      Suggestions forced                  TOOLBAR AND SNIPPETS
  [ ] cz.example.app                      Pinned keys             Own: 3
      Not installed                       Snippet folder          Work
                                          Snippets only here      2
  + Add app
                                          TYPING
                                          Force suggestions       [on]
                                          Remembered language     Czech

                                          Remove from the list
```

- The list holds apps with a theme, height, keys, folder or forced suggestions. A remembered language
  alone does not list an app, or every app ever typed in would be there.
- *Add app* is today's picker, with the app last typed in first.
- Every value starts as **As elsewhere** and can go back to it. Changes are saved at once, as today.
- *Snippets only here* counts the snippets limited to this app (T7) and opens the text expander. It is
  hidden when there are none.
- *Remembered language* shows the recorded one and can forget it. When remembering is off, the row
  says so and leads to the switch in Languages.
- *Remove from the list* asks first, names what will be lost, and clears everything on the page.
- The dialog *Force suggestions in these apps* stays where it is. Both edit the same list.

Built with one difference from the sketch: the height slider opens in a dialog, like every other slider
in the settings.

## How each new thing behaves

**Height** is a percentage of the usual height, 70 to 130 in steps of 5, not a height of its own. One
number then works in portrait, landscape and unfolded, and follows a later change of the usual
height. The result stays within the 30 to 150 % the global setting allows. A floating keyboard has a
size of its own and ignores it.

**Pinned keys** replace the usual list in that app, starting as a copy of it. Pinning by a long press
there changes that app's list only. An own list may be empty, which is not the same as *As elsewhere*.
In toolbar modes that show no pinned keys, the row says so.

**Snippet folder**: in that app the panel opens on this folder every time. Tapping another folder, or
All, lasts until the panel closes. Elsewhere the panel keeps the last tapped folder as today, and a
visit to a profiled app does not change it. A folder that no longer exists, or has nothing for this
app, means All.

## Storage

Existing keys stay as they are and are not moved: `theme_app_day_…`, `theme_app_night_…`,
`suggestion_override_apps`, `save_subtype_per_app`, `saved_app_subtype_…`.

New, one key per app: `app_height_<package>`, `app_pinned_<package>`, `app_folder_<package>`. The
prefix carries the meaning because a package name may contain an underscore. They are configuration,
so automatic backups carry them, as they do the themes. An older build ignores them.

## Where the code goes

New package `appprofile/`: `AppProfile.kt` (reading, writing, listing, removing; no Android views) and
`appprofile/settings/` for the two screens, which take over the parts of `AppThemesScreen.kt`.

| upstream file | change |
|---|---|
| `latin/settings/Settings.java` | `readHeightScale` passes its result through the profile |
| `latin/utils/ToolbarUtils.kt` | reading, pinning and unpinning ask which list applies |
| `latin/suggestions/SuggestionStripView.kt` | the loop creating pinned keys becomes a function that does nothing when the list has not changed |
| `latin/LatinIME.java` | one call to it, beside the existing `updateVoiceKey()` |
| `settings/SettingsNavHost.kt` | the existing route shows the new list, and one route is added for an app |

`KeyboardSwitcher.kt`, the riskiest file, is not touched, and neither is the check that decides on a
rebuild. With no app current, or no key stored, each lookup is one preference read at most.

## Checking it

- Tests first: each value set, unset and out of range; package names with underscores; an app without
  a profile gives the same height, keys and folder as before; pinning goes to the right list; the
  panel keeps its folder across a visit to a profiled app; removing clears one app only; existing
  themes and forced suggestions appear in the list unchanged; backups carry the new keys.
- Emulator: both screens, height in portrait and landscape, emoji, clipboard and snippet panels at a
  changed height, pinned keys when switching between two apps, light and dark.
- Phone: `tools/measure-keyboard-show.sh` on the build **before** and **after** the change, same two
  apps, 12 rounds and the reversed control. After the change: without profiles, with different
  heights, with different pinned keys. The first must match the build before. The other two are
  reported as measured; if they are slower beyond the spread of the control run, that is a failure to
  solve, not a number to explain.

If verifying point 2 shows that the height does need a rebuild, work stops and Olda hears the cost
before anything else is built.

## Not included

Layout, key style, borders, sounds, incognito, dictation, or anything else per app. No groups of apps
and no wildcards. No new permission.

## Decisions for Olda

1. **R3:** the profile also controls height, pinned keys and the snippet folder, and nothing beyond
   that. Recommended: yes, as the assignment suggests. This reverses a non-goal of the design from
   2026-12-20.
2. **Height as a percentage of the usual one.** Recommended over a separate height per app.
3. **The default folder applies every time the panel opens** in that app. Recommended over only the
   first time.

## Order of work

Builds on the smarter snippets (#76, #77), because both change the snippets panel. One branch, one
pull request.
