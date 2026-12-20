# The on-device suite ran for real, 2026-12-20

**Status: RUN, with fixtures, on the OnePlus CPH2493 (Android 16).** Three classes,
`SwipeIndexOnDeviceTest`, `SwipeDecodeOnDeviceTest` and `SwipeContextLookupOnDeviceTest`, through
`tools/run-device-tests.sh`. The index test is the one its own KDoc calls "the measurement the whole
decoder plan was deferred for", and this is the first time it has produced numbers.

## It was passing without measuring anything

Two runs before this one came back `OK (3 tests)` in **0.051 s**. They measured nothing:

- All three read their fixtures from **internal** `targetContext.filesDir/swipe`, i.e.
  `/data/data/cz.olda.keyboard.debug/files/swipe/`. The `gestures.json` and `index.bin` on this phone
  were in **external** `/sdcard/Android/data/cz.olda.keyboard.debug/files/swipe/`, pushed there for
  `GesturePolicyAbTest`, which read the external directory and was archived with the native decoder.
  Different directory, so `listFiles` came back empty.
- The guard is `if (dicts.isEmpty()) return`, not `assumeTrue`, so JUnit records a **pass**, not a
  skip. A suite that cannot see its fixtures is indistinguishable from a suite that has nothing to
  report. That is worth changing: `Assume` would have said "skipped" and nobody would have believed
  the green.
- `--expect-dicts=2` passed too, and should not have. The guard greps the first
  `files/*/*.txt` it finds, which was `ab-report.txt` — the stale one from 2026-12-14, pulled off the
  phone again on each run. It checks that *a* report says two dictionaries were live, not that this
  run wrote it.

## Getting the fixtures in

`adb` cannot write internal storage for `optimized` or `instrumented`: neither is debuggable, so
`run-as` is closed. `run-as` cannot read `/sdcard` either — the app has its own mount namespace and
answers "Permission denied" for its own external directory.

What works is a pipe **inside the phone**, with the shell user reading and the app writing:

```
adb shell "cat /sdcard/Android/data/cz.olda.keyboard.debug/files/swipe/gestures.json \
  | run-as cz.olda.keyboard.debug sh -c 'cat > files/swipe/gestures.json'"
```

after installing `debug`, the one variant that is debuggable. The dictionaries came from the app's
own internal copies: `files/dicts/cs/main_user.dict` → `files/swipe/main_cs.dict`, and
`files/dicts/en-US/main.dict` → `main_en-US.dict`, two sources because the phone's layout is
bilingual. All four files match their sources byte for byte. Nothing crossed the host, so there was
no chance for CRLF to corrupt 8 MB of JSON.

**Every install in this sequence kept versionCode at 13308** — `debug`, `instrumented` and
`optimized` all build from the same commit — so none of them triggered `AppUpgrade`'s "clear
extracted dictionaries". The hand-added Czech dictionary is `cs/main_user.dict`, and `*user.dict` is
exactly what that step spares; it has survived every install today, which is also the answer to
whether this phone's Czech dictionary is at risk from a reinstall. It is not. A *different*
versionCode still wipes `en-US/main.dict`, and that one comes back only when the keyboard next runs.

## What the index test measured

Real index, built on the phone from real dictionaries, replaying the 850 recorded gestures:

| source | words indexed | build time |
|---|---|---|
| `main_cs.dict` (1.0 MB) | 150 000 | 1 575 ms |
| `main_en-US.dict` (2.8 MB) | 136 514 | 2 682 ms |

Merged: **150 000 words**, serialised **2 149 KB** (the spec allows < 30 MB), read back in **38 ms** —
which is what a warm start pays and what the persisted cache buys. Note the cap binds, not the
dictionaries: the two sources offer 286 514 words between them and the merge keeps the 150 000 most
probable.

| cap | top-1 | top-3 | scored/gesture (med/p95) | decode µs (med/p95/max) |
|---|---|---|---|---|
| 25 000 | 0.2624 | 0.3153 | 53 / 239 | 283 / 867 / 8 382 |
| 50 000 | 0.3541 | 0.4541 | 110 / 488 | 545 / 1 645 / 7 858 |
| 75 000 | 0.4071 | 0.5294 | 165 / 732 | 789 / 2 442 / 14 080 |
| 100 000 | 0.4329 | 0.5741 | 218 / 976 | 1 068 / 3 449 / 16 078 |
| 150 000 | **0.4706** | **0.6376** | 331 / 1 464 | 1 617 / 5 552 / 15 008 |

## What it says, against what was already recorded

- **The recorded figures really were a ceiling.** `SwipeDecodeOnDeviceTest`, replaying the same 850
  gestures against the pushed `index.bin` — 21 034 words, built from the recordings' own vocabulary —
  reproduces the known Kotlin numbers exactly: **top-1 0.481, top-3 0.8235**, against the 0.824 on
  record. Swap that index for one built from a real dictionary and top-3 falls to **0.6376**, nearly
  19 points. The warning in the old report's header was right, and now there is a number for it.
- **Recall is cap-bound, and the cap is not latency-bound on this phone.** Recall rises with every
  cap step, and at the largest the decode still takes **1.6 ms median, 5.6 ms p95** against a 50 ms
  p95 budget. Nothing about this phone argues for a smaller index.
- **Phase 4's gate is still far off.** The spec wants top-1 ≥ 90 %; the honest on-device figure with
  a real prior is 0.4706.
- `index.bin` from 2026-11-29 **still loads**, so `FINGERPRINT` has not moved under it — worth
  knowing before assuming a stale fixture must be rebuilt.
- Context lookup (F3) re-measured: **median 47 µs per gesture, p95 51 µs**, 5 µs per lookup, against
  38 / 49 / 4 on 2026-12-18. Same order, a few µs slower, and the earlier run was on a different
  build; not worth a conclusion.

## Left behind, on purpose

The four fixtures and the built `real-index.bin` are still in `files/swipe/` on the phone, about
14 MB. That is what makes the suite measure rather than pass, so the next run needs no setup — but a
versionCode change does not clear them either, so they will go stale silently. Delete them with
`adb shell run-as cz.olda.keyboard.debug rm -r files/swipe` after installing `debug`, if they should
not persist.

## Worth fixing in the harness

1. `return` → `Assume.assumeTrue` in all three tests, so a missing fixture reads as skipped.
2. `--expect-dicts` should require a report **this run** wrote, not any report on the phone.
3. `run-device-tests.sh` pulls only `getExternalFilesDir`, so `index-report.txt` and `report.txt`,
   which the two swipe tests write to internal storage, are never collected. They had to be read
   back by installing `debug` again. Either the tests should write where the script looks, or the
   script should pull both.
