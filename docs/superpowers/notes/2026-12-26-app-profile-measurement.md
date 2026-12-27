# App profile (T6): the measurement, 2026-12-26 and 27

**Status: done. T6 does not make the keyboard open slower, with or without a profile.** OnePlus CPH2493, Android 16,
`optimized` builds. Same command as `2026-12-20-per-app-theme-measurement.md`:

```
tools/measure-keyboard-show.sh org.mozilla.firefox:620,2604 com.anthropic.claude:536,2570 12
```

Show span, **median / worst, in milliseconds**, 12 opens per app per run, the control in reversed order.

| condition | Firefox, run 1 | Firefox, control | Claude, run 1 | Claude, control | worst frame | opens | theme changes |
|---|---|---|---|---|---|---|---|
| **before**, versionCode 21709 | 320.12 / 333.54 | 317.42 / 328.02 | 316.44 / 324.32 | 316.15 / 316.66 | 62 | 48 of 48 | 0 |
| **T6, no profile**, 21927 | 317.50 / 319.90 | 316.32 / 325.96 | 316.35 / 317.81 | 316.13 / 316.55 | 50 | 48 of 48 | 0 |
| **T6, profile on Claude**, 21927 | 317.88 / 326.76 | 318.42 / 325.46 | 315.94 / 324.46 | 315.93 / 324.19 | 46 | 48 of 48 | 0 |

The profile was a height of 80 % and two pinned keys of its own, so each of the 48 switches changed both the
height and the pinned keys.

## What it says

- **No condition differs from "before" by more than the two runs of "before" differ from each other**
  (2.7 ms for Firefox).
- **A profile does not redraw the keyboard the way a theme change does.** A different theme per app cost
  10 to 49 ms and a worst frame of 130 to 222 ms on this phone; here the worst frame is 46 ms.
- The profile was really applied: the keyboard's window was 962 px high in Firefox and 808 px in Claude,
  and Claude showed its own two keys. After the profile was removed, Claude was back at 962 px.

Not measured: a profile with a theme of its own, which costs what the earlier note says.

## One run was thrown away

The first run of T6, on 2026-12-26, lost 3 opens of 48 and had one of 6.8 s. Another app's instrumented tests were
running on the same phone and put their windows over Firefox. On a quiet phone neither came back.
**Before measuring, check that nothing else is testing on the phone:**
`adb shell ps -A -o ARGS | grep 'Am instrument'`. A keyboard settings screen left open afterwards also
stalled those tests, so leave the phone on its home screen.
