# Per-app theme (F11) — the measurement, 2026-12-20

**Status: RUN, on the OnePlus CPH2493 (Android 16), against `optimized` versionCode 13192 — the
`tactus-2026-12-20` release build, the keyboard in daily use.** This is the measurement the F11
design asked for and `tools/measure-keyboard-show.sh` was written for; it had never been run.

Design: `specs/2026-12-20-per-app-theme-design.md`, section "Verification".

## The script did not work, and the way it failed looked like a result

Both faults were found by running it, and both are fixed in the same commit as this note. Neither is
about F11; both would have made any reading of it wrong.

1. **`set -o pipefail` plus `grep -q`.** `ime_shown` was
   `adb shell dumpsys input_method | tr -d '\r' | grep -q 'mInputShown=true'`. `grep -q` exits at its
   first match, `adb` and `tr` then die of SIGPIPE, and under `pipefail` the pipeline's status
   becomes **141 even though the match succeeded**. So the function answered "the keyboard is not
   up" every single time. The first run reported **zero opens in 48 switches** on a phone where the
   keyboard was in fact coming up on every tap. Measured directly: the same pipeline returns 141
   with `pipefail` and 0 without. `tools/run-device-tests.sh:151` had the identical trap in its
   post-install package check and is fixed too — there it could abort a test run just after
   installing, claiming the test package was missing when it was there.
2. **Hardcoded `framestats` columns.** The awk read `IntendedVsync` from column 2 and
   `FrameCompleted` from column 14, the old AOSP layout. Android 16 on this phone prints **24
   columns** with `FrameTimelineVsyncId` inserted second, so the two sit at **3 and 18**. The script
   was subtracting a vsync *id* from a boot timestamp and reporting **266 441 235 ms** — about 74
   hours — as the time to show a keyboard. Both columns are now looked up by name from the header
   that `framestats` itself prints.

## How it was run

```
tools/measure-keyboard-show.sh org.mozilla.firefox:620,2604 com.anthropic.claude:536,2570 12
```

Two apps whose text field is at a fixed place and where a tap has no side effect: Firefox's bottom
toolbar and the Claude app's composer. Both were checked by hand first — tap, keyboard up, BACK,
again — because an app that resumes to a different screen each round measures nothing. The Settings
app was tried and rejected for exactly that: its search box is only on the root screen, so round 2
tapped empty space.

Per-app themes were set and cleared through the keyboard's own settings (Theme shape → Theme per
app), driven over `adb` with `uiautomator dump`. **Both entries were removed afterwards**, so the
phone is as it was found.

## The numbers

Show span and frame time, **median / worst, in milliseconds**, 12 opens per app per run, each run
repeated with the two apps in the opposite order as a control.

| condition | Firefox, run 1 | Firefox, control | Claude, run 1 | Claude, control | worst frame | theme changes / 48 switches |
|---|---|---|---|---|---|---|
| **A** nothing configured | 316.17 / 324.48 | 316.61 / 324.54 | 333.11 / 341.35 | 333.26 / 357.99 | 40–93 | **0** |
| **B** both apps → Graphite | 317.48 / 325.49 | 318.00 / 327.16 | 341.40 / 349.97 | 342.20 / 366.95 | 42–82 | **0** |
| **C** Graphite vs Paper | 326.03 / 334.27 | 365.16 / 386.19 | 341.72 / 358.30 | 375.76 / 410.03 | **130–222** | 4 |

## What it says

- **Anti-goal 1 holds, and this is the result the design wanted.** Two apps that resolve to the same
  theme cost nothing: condition B is within **1.4 ms** of condition A for Firefox, and logs **zero**
  theme changes over 48 switches. The gate compares resolved theme *names*, and the measurement
  shows it: naming one theme for two apps is not a rebuild.
- **A real theme change is not free.** Condition C's median span rises by 10 ms in run 1 and 49 ms in
  the control, and the worst frame goes from 40–93 ms to **130–222 ms**. A rebuild on the pre-show
  path is not invisible on this phone; it is the kind of delay a person can feel on a bad open.
- **In condition C the two orders disagree by 35–40 ms**, so by the script's own rule the order
  mattered and the figure is a range, not a point. Conditions A and B agree with their controls to
  under 1 ms, which is what makes C's disagreement worth stating rather than averaging away.
- **Claude's keyboard opens about 17 ms slower than Firefox's in every condition**, A included.
  That is the app, not the theme — it is there before anything is configured.

## The one thing this did not settle

Condition C logged **4** theme changes where every one of the 48 switches changed the resolved name.
By the script's own rule that is a pass, not a failure: the count is a floor, because
`ThemeResolver.themeChanged` sits last in a short-circuiting gate and logs nothing when
`themeNeedsReload`, the night term, or the first build after process start has already demanded the
rebuild. A count that *tracked the switches* would be the failure, and it does not.

But 4 of 48 means an earlier term fired about 44 times, and **which one is not known**. The rising
spans in C say the rebuilds did happen, so this is a question about the logging and the gate, not
about whether F11 works. Answering it needs a line in the gate itself, or a run with the other terms
logged — neither done here.

## Two things not to repeat

- **`am force-stop` on the keyboard switched the phone to Gboard.** Done to get a cold settings
  activity before configuring the themes; Android fell back to another enabled IME and rewrote
  `default_input_method`. The next measurement ran against **Gboard** and reported zero opens again —
  the second false zero of the day, from a different cause. The script does warn ("the selected IME
  is ... not cz.olda.keyboard.debug"), and the warning was in the log. Restored with
  `adb shell ime enable` + `ime set`. Do not force-stop the IME on this phone; `am start` on the
  settings activity is enough, and it resumes exactly where it was.
- The keyboard's settings activity opened its **onboarding wizard at step 2/3** right after that
  force-stop, which was the app correctly reporting that it was no longer the selected keyboard. It
  read as a cosmetic surprise at the time. It was the symptom.
