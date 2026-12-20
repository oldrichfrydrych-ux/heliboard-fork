# Re-sweeping the swipe weights and the index cap against a real dictionary — design

**Small change.** The sweep, the grid, the report format and the replay harness all exist; what is
new is one opt-in JVM test, a decision rule, and two constants.

## Intent

`ScoreWeights(location = 1f, shape = 1f, prior = 0.6f)` was tuned on 2026-12-08 against an index
built from the recordings' **own vocabulary**. The scorer's KDoc says so itself: "`0.6` rests on
the batch whose prior leaks ... worth re-running against `IndexBuilder.fromDictionaryFile`". That
re-run was impossible, because building an index from a `.dict` needs the native library and
because the recorded gesture set's location had been lost.

Both blockers are gone as of 2026-12-20. The on-device suite built a real index on the phone from
`cs/main_user.dict` + `en-US/main.dict` — 150 000 words, `real-index.bin` — and replayed the 850
recorded gestures against it. The measurement also showed why this matters: the same gestures score
**top-3 0.8235** against the leaked index and **0.6376** against the real one. Nineteen points of
the tuning's apparent quality came from the answer key.

The cap is in the same position. `DEFAULT_CAP = 100_000` ships, while the device sweep measured
100 000 → **top-1 0.4329 / top-3 0.5741** and 150 000 → **0.4706 / 0.6376**, for 0.5 ms more
decode against a 50 ms budget. `IndexBuilder`'s own comment explains why recall keeps climbing:
the Czech dictionary carries about **253 distinct probability values across 3.15 million words**,
so the cut at the cap is "almost entirely ties" broken by a hash. The tail is not being trimmed by
quality; it is being trimmed arbitrarily.

## Goals

- Sweep the two scoring weights over Olda's own 850 recorded gestures against a **real-dictionary**
  index, at the shipped score floor and at none, as the existing batch sweep already reports.
- Sweep the cap in the same run, because the dials interact: a larger vocabulary means more
  plausible words competing, which is exactly the situation the prior's weight governs.
- Ship the chosen `ScoreWeights` and `DEFAULT_CAP`, record the evidence, and rewrite the KDoc that
  currently documents a sweep we now know was measuring its own answer key.

## Non-goals

- Changing the scorer, the gates, the traversal radius, the sample count or the score floor. Those
  were swept for latency and are not in question here.
- The native C++ engine. This tunes the Kotlin one that ships enabled.
- Retiring the leaked-batch replay. It stays as the development signal its KDoc says it is.

## Anti-goals

- **A tuning that wins by noise.** At n = 850 and p ≈ 0.47 one standard deviation of top-1 is
  1.7 points, so a grid of 150 points will produce a "winner" with no information in it. A point
  must beat the incumbent by **≥ 2σ ≈ 3.4 points of top-1** to be preferred; otherwise the
  incumbent stands. *(My call, not measured — it is the smallest margin that is not noise.)*
- **A number nobody can reproduce.** The report names the index file and the gesture set by SHA-256,
  since this is the second time a swipe figure has turned out to be unreproducible.
- **A cap that makes the first swipe wait.** Index build is 1.6 s (cs) + 2.7 s (en) at 150 000, on
  a background thread; a cap that pushes that into tens of seconds is not worth two points.

## Constraints

- **Nothing licensed enters the repository and nothing goes over the network.** Both inputs are
  passed by environment variable, exactly as `SWIPE_DATA_DIR` already is, and the test is a no-op
  without them.
- `IndexBuilder.fromDictionaryFile` needs the native library, so a real index can only be **built**
  on the phone. The JVM can only read one.
- `real-index.bin` is in the app's internal storage. Pulling it needs the `debug` variant installed
  once (`adb exec-out run-as … cat`), after which `optimized` goes back on.

## Approaches

1. **JVM sweep against a pulled index — chosen.** `WordIndex.read(file, "on-device-measurement")`
   plus `SwipeHarness.parse(gestures.json)` feeds the existing `WEIGHT_GRID` through the existing
   `SwipeHarness.weightSweep`. `SwipeHarness` lives in `app/src/sharedTest`, so the unit suite can
   use it unchanged. Seconds per point, no phone in the loop, and the no-floor/with-floor pairing
   and report columns are already written.
2. **Sweep on the device, inside `SwipeIndexOnDeviceTest`.** Truest to the shipping environment,
   but every iteration costs an install, the reports land in internal storage where
   `run-device-tests.sh` cannot collect them, and 30 weight points × 5 caps × 850 gestures at
   1.6 ms is minutes of decode before JUnit overhead. Rejected for iteration — but kept for the
   **final check of the one chosen point**, so the shipped number is confirmed where it will run.
3. **Rebuild the index in the JVM from a `.dict`.** Impossible: the walk is native.

## Decided

- **Grid:** the existing `WEIGHT_GRID` — 5 shape weights × 6 prior weights — each run at
  `minimumScore = 0f` and at the shipped `0.5f`.
- **Caps:** 25k / 50k / 75k / 100k / 150k by truncating the index, which `IndexBuilder.merge` leaves
  sorted by prior, so the first N are the N most probable. Recall was still rising at 150 000, so
  **one extra on-device build at 300 000** comes first and the sweep covers the full range;
  `WordIndex.MAX_WORDS` is `4 × DEFAULT_CAP`, which already allows it.
- **Decision rule:** top-1 at the shipped floor decides, with the 2σ margin above. Ties go to the
  smaller cap and then to the simpler weighting — a dial at its default is one fewer thing to
  explain later.
- **Output:** a note under `docs/superpowers/notes/`, the two constants, and a rewritten
  `ScoreWeights` KDoc that says what it was measured against this time.

## Left to the builder

Names for the test and its two environment variables; whether to truncate the index once per cap
and reuse it across the 30 weight points (cheaper) or once per row; and how to report a cap whose
index the file cannot supply, if the 300 000 build does not happen.
