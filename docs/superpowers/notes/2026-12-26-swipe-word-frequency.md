# Swipe word frequency (T2): what was measured

Measured 2026-12-26. Design: `docs/superpowers/specs/2026-12-26-swipe-word-frequency-design.md`.

**The dictionary's own frequency at weight 0.3 replaces the even rank at 0.15.** It puts the right
word first more often on all three sets of recordings, two of which nothing was ever tuned on. The
hypothesis behind the phase was half right: the rank was the problem, but its logarithm is not the
cure.

## The result

Each row compares with what shipped before, on the same gestures. *Fixed* and *broken* are gestures
whose right word gained or lost its place; p is an exact two-sided McNemar test.

| recordings | top-1 | fixed / broken | p | top-3 | fixed / broken | p |
|---|---|---|---|---|---|---|
| Czech, tuning set (850) | 0.6200 → **0.6412** | 28 / 10 | 0.005 | 0.8094 → 0.8165 | 18 / 12 | 0.36 |
| Czech, never used (872) | 0.5814 → **0.6181** | 40 / 8 | < 0.0001 | 0.7706 → 0.7901 | 26 / 9 | 0.006 |
| English (1 000) | 0.5790 → **0.6160** | 56 / 19 | < 0.0001 | 0.7390 → 0.7580 | 34 / 15 | 0.009 |

## The formulas, on the tuning set

The best weight of each, of ten from 0 to 1.2. Top-1 against today, at the shipped score floor.

| prior | weight | top-1 | top-3 | fixed / broken | p |
|---|---|---|---|---|---|
| even rank, today | 0.15 | 0.6200 | 0.8094 | | |
| even rank, best weight | 0.05 | 0.6282 | 0.7976 | 25 / 18 | 0.36 |
| even rank, ties shared | 0.10 | 0.6282 | 0.8094 | 19 / 12 | 0.28 |
| logarithm of the rank | 0.10 | 0.6282 | 0.7906 | 31 / 24 | 0.42 |
| **dictionary frequency** | **0.30** | **0.6412** | **0.8165** | **28 / 10** | **0.005** |

- The control reproduced: the even rank at 0.15 gives 0.6200 / 0.8094 from the new file, as on
  2026-12-20.
- Sharing ranks between equally frequent words changes almost nothing, so the accidental order was
  harmless.
- The logarithm of the rank is worse than today on English: 0.5790 → 0.5560, 18 fixed and 41 broken,
  p = 0.004.

## Where this departs from the design

The design said that if frequency and log rank could not be told apart on the tuning set, log rank
would be taken. They could not (22 / 11, p = 0.08), so log rank at 0.10 was the one point sent to
confirmation, **and it failed**. By that rule alone nothing would have shipped.

Frequency at 0.30 was the tuning set's outright leader and had been picked before the other
recordings were looked at, so it was then confirmed too. That is a second look at the same
recordings, which is why its bar was 0.025 and not 0.05. It clears that in every row above. The
preference for log rank was a guess about which would be more robust, and the unused recordings say
the guess was wrong.

## Learned words

A word only the user has gets one fixed prior: that of rank 1 000 in the largest dictionary, which
here is 0.67. A word the dictionary knows keeps the dictionary's.

Turning 500 rare dictionary words into learned ones changed none of the 850 gestures. That is weak
evidence: 500 words among 300 000 seldom compete for a stroke. The recordings contain no learned
words, so whether the user's own are now easy enough to swipe is for the user to say.

## On the phone

OnePlus CPH2493, 850 gestures, 300 000 words. Recall is the PC's to four decimals, 0.6412 / 0.8165.

| | measured | limit |
|---|---|---|
| decode p95 | 25.7 ms, and 12.9 ms in a run 20 minutes earlier | 50 ms |
| decode, slowest | 117 ms, and 27 ms in the earlier run | |
| index in memory | 16.8 MB, was 14.6 MB | 30 MB |
| index file | 4 131 KB, was 4 411 KB | |
| load | 215 ms and 116 ms, was 93 ms | |

The two runs do the same work: the formula and weight change which word wins, not how many are
scored. The phone was awake and in use during the slower one, which is the likely reason, but it was
not repeated to check.

After the update the everyday build found an index in the old format, rebuilt it and logged
`the index build finished`, with nothing in the crash log.


## Reproducing it

`SourcedIndexOnDeviceTest`, through `tools/run-device-tests.sh`, leaves `sourced-index.bin`; then
`WordPriorComparisonTest` with `SWIPE_SOURCED_INDEX`, `SWIPE_REAL_GESTURES`, `SWIPE_CS_DIR` and
`SWIPE_EN_DIR`.

- index: 300 314 words, 169 571 Czech and 136 514 English, sha256 `6b6b21ef497d8514…`
- gestures: sha256 `09602c8f85434ec2…`
- The recordings are the HeliBoard Gesture Data Project's, not the user's own hand.
- Index files from before this, `real-index.bin` and `index.bin` included, are format 1 and are
  refused. `SwipeDecodeOnDeviceTest` needs its `index.bin` written again by `DeviceFixtureWriterTest`.
- The copies in the app's `files/swipe` that `SwipeIndexOnDeviceTest` reads are no longer on the
  phone. The new test reads the installed Czech dictionary and the bundled English one instead.

## What is left

Top-1 is at 62 to 64 %, against a target of 90 % for T2 to T4 together.
