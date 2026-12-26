# App profile (T6): the measurement, 2026-12-26

**Status: BEFORE is done, AFTER has to be repeated.** OnePlus CPH2493, Android 16, `optimized` builds.
Same command as `2026-12-20-per-app-theme-measurement.md`:

```
tools/measure-keyboard-show.sh org.mozilla.firefox:620,2604 com.anthropic.claude:536,2570 12
```

Show span, **median / worst, in milliseconds**, 12 opens per app per run.

| build | Firefox, run 1 | Firefox, control | Claude, run 1 | Claude, control | opens | theme changes |
|---|---|---|---|---|---|---|
| before, versionCode 21709 | 320.12 / 333.54 | 317.42 / 328.02 | 316.44 / 324.32 | 316.15 / 316.66 | 48 of 48 | 0 |
| T6, no profile, versionCode 21927, **disturbed** | 317.21 / 6851.61 | 319.25 / 326.78 | 316.29 / 317.24 | 316.27 / 316.65 | 45 of 48 | 0 |

**The second row is not a result.** Another app's instrumented tests were running on the same phone
(started 20:58:56, the run began just after) and put their own windows over Firefox, which fits the three opens that
never came and the 6.8 s one. The medians agree with the first row, but a run that lost opens is not
evidence that nothing got slower.

Still to do: T6 without a profile again on a quiet phone, then with a profile on one of the two apps.
