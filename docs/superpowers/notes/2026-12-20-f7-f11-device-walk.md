# F7 to F11 on the phone — device walk checklist

**Status on 2026-12-23: WALKED AND CLOSED.** The results are in
`2026-12-23-f7-f11-walk-results.md`: 35 items walked over adb and passed, F7 item 5 walked by hand
by Olda on 2026-12-23, item 34 left inconclusive by choice. Four new findings and five MINORs are
listed there; this file is the checklist as it stood, kept for the record.

**Status on 2026-12-20 was: NOT WALKED.** The build is on the phone — `optimized`, versionCode 13192,
release `tactus-2026-12-20`, installed over 10101 with `firstInstallTime` unchanged, so settings,
snippets and the hand-added Czech dictionary survived. The settings activity opens without a crash.
Nothing below has been exercised by hand.

Designs: `specs/2026-12-19-snippet-form-design.md`, `-clip-to-snippet-`, `-snippet-import-export-`,
`specs/2026-12-20-theme-schedule-design.md`, `-per-app-theme-`,
`specs/2026-12-18-per-app-suggestion-override-design.md`.

## What the suite already settles, so the walk need not

1042 unit tests, zero failures at `bdc86d92`. Everything that is pure Kotlin over strings and
preferences is covered: the form parser, the import merge and its skip reasons, the espanso reader
(including malformed and partial files), the schedule boundary with an injected clock, `AppThemes`'
resolution order and its prefix collisions, and the gate term that decides a rebuild.

What no container can reach, and therefore the whole of this list: Compose dialogs, the system file
picker, the clipboard view, real key events through a running IME, and anything about how it looks
or feels.

## F7 — snippet forms

1. `;zj` → `Zjištění č. {input:Číslo}: {cursor}`, the assignment's own example — add it in the Text
   expander screen if it is not in the store. Type the trigger, fill the number, Done. The text
   lands and **the cursor sits after the colon**, not at the end.
2. Same trigger, then **Cancel**: nothing is inserted and `;zj` is still in the field, unmangled.
3. Open a form, then **switch apps** while it is open: nothing inserted, no debris in either field.
4. A `{choice:a|b|c}` snippet: the chips appear, one taps through, **Next** moves between fields.
5. The strip over a **password field** — the expander should offer *nothing at all* there, neither
   chip nor form, on either trigger path. Over a field that **declines suggestions** it should
   behave as anywhere: the form and the chip go onto the suggestion strip as an external view, so
   a field that wants no dictionary suggestions is no reason to withhold them.
   *(Corrected 2026-12-23: this item used to say the strip "draws itself rather than using the
   suggestion strip" and that a password field is like any other. Both were wrong — see the walk
   results for that date.)*
6. Rotate the phone with a form open. The state lives in a controller, not in a view.

## F8 — a snippet from a clipboard entry

7. Clipboard history, a **text** entry: the `+` icon is at its right, sized like the pin.
8. An **image** entry, and the expander switched **off**: no icon at all — not a tap that does nothing.
9. Tap it: the keyboard commits what was typed, closes, and the Text expander screen opens with the
   **new-snippet dialog pre-filled** — text in the expansion field, trigger empty and focused.
10. Save, then type the trigger somewhere: it expands.
11. Tap it, then **cancel** the dialog: nothing is stored.
12. **Back** from that screen leaves the activity rather than landing in the settings tree.

## F9 — snippet export and import

13. Text expander screen, menu: **Export snippets**, **Import snippets**, **Import from espanso**.
14. Export, then import the same file back: every record is reported as a **duplicate**, nothing is
    added, nothing is overwritten.
15. Import a file holding two records with the same trigger: one added, one skipped as duplicate.
16. Import a **broken** file: nothing is imported at all, and the report says so.
17. An espanso `.yml` with a `form:` or `vars:` entry and one with `{{` in `replace:`: the plain
    pairs land, the rest are skipped by reason, and `{{` is reported as espanso variables.
18. The report dialog **scrolls** when the skipped list is long.

## F10 — the theme schedule

19. Theme editor, mode **Schedule**: the *from* and *to* rows appear, and the time reads in the
    phone's own format (`22:00` here, `10:00 PM` on a 12-hour device).
20. Set both ends to the **same** time: the line says the night theme is never selected.
21. **The point of the exercise.** Set the window to start a minute ahead. Keep typing. At the next
    time the keyboard opens, the other slot is live — and after that it does **not** rebuild on
    every open. A flash on each open means the gate term regressed.
22. **Bold key labels** on and off in the editor: the labels thicken and then come back to the
    theme's own weight, not to a different family.
23. A `.kbtheme` exported before this release still imports (`borderWidthDp` is ignored, not fatal).

## F11 — a day/night theme pair per app

24. Same screen as the mode chips and the schedule: the row **Theme per app**, under the mode, opens
    the dialog; **Add app** in it. The picker shows names and icons and **no
    package names**, with the app last typed in offered first.
25. Give one app a day theme only. In that app the day half is its own and the night half falls back
    to the global slot.
26. Switch between two apps with **different** themes several times: it changes, and **watch for a
    flash**.
27. Switch between two apps sharing the **same** theme: nothing should rebuild.
28. Cross the schedule boundary **inside** a configured app: its night half takes over.
29. Open the keyboard over the app's **own settings screens**: the thumbnails, the colour editor and
    the live preview show what they are previewing, not the last app's theme.
30. An entry for an app that is **uninstalled** keeps its row, labelled by package and marked as not
    installed.

Three of these were seen working while the measurement was being set up, over `adb` rather than by
eye, so treat them as observed and not as walked: the picker lists app names with **no package
names** and has a search box (24), a pair set to a theme survives leaving and reopening the screen,
and clearing **both** halves removes the app's row entirely, leaving "No app has its own theme yet."
The eye checks — 26's flash, 27's no-rebuild, 29's settings previews — are untouched.

## Per-app suggestion override — the three checks still unconfirmed

Olda confirmed on 2026-12-19 that suggestions appear in IDOS with the global switch off. These were
never reported either way, so they are unconfirmed rather than passed:

31. Type a few station names in a listed app and check the text is **not mangled** — the failure
    mode the global switch warns about.
32. **Password fields** still show nothing, in a listed app.
33. An **unlisted** app that declines suggestions still declines them.
34. Worth seeing once: a nonsense word typed in a listed app's no-suggestions field is later offered
    in an ordinary field elsewhere. The user-history dictionary learned it. Expected, not a bug.

## The one measurement, not an eye check

35. ~~`tools/measure-keyboard-show.sh <pkgA> <pkgB> [rounds]` has never been run.~~ **Run on
    2026-12-20** — `2026-12-20-per-app-theme-measurement.md`. Two apps sharing a theme cost nothing
    (within 1.4 ms of an unconfigured phone, zero logged theme changes in 48 switches); a real theme
    change costs 10–49 ms of median show span and takes the worst frame from 40–93 ms to 130–222 ms.
    The script itself was broken in two ways and is fixed. Nothing here is left for the walk.

## Older items that also want this phone

36. **Backup/restore round trip** (PR #33, zip entry names). Claimed to be a no-op on the device and
    never verified there; the suite cannot do it.
37. **Swipe under `AUTO`** after the native decoder was archived (PR #40) — that the Kotlin engine
    still answers and nothing routes to the removed policy.
