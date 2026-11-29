# Swipe decoder — replay signal on third-party recorded gestures

**2026-11-29. This is not the baseline.** The baseline is Task 6 of
[the swipe plan](../plans/2026-11-29-swipe-decoder.md): Olda's own swipes, on his own phone, against
an index built from the dictionaries actually installed there. This note is the first time the
decoder has met real human gestures at all, and it exists to catch recall bugs and to tell us which
tuning constants are wrong — not to say how good the feature is.

## What ran

`RecordedBatchReplayTest` replays batches from the
[gesture-data](https://codeberg.org/Helium314/gesture-data) project, which collects recorded swipes
for exactly this purpose (CC BY-SA 4.0). Four batches were fetched; they stay in the git-ignored
workspace and never enter this repository, and the test is off unless pointed at a directory.

Every record carries its own keyboard geometry, so no device is involved. The index for each run is
built from the batch itself (`SwipeHarness.indexFrom`) — a `.dict` cannot be opened on the JVM — out
of its target words plus the suggestions the recording engine offered. Those suggestions are used as
**vocabulary only, never as labels**: all 11 872 replayed records are active-mode, where the target
word is what the human meant to type rather than what some decoder guessed.

Each batch is run twice, because the prior is the one ingredient this data cannot supply honestly:

- **uniform** — every word carries the same prior, so the number measures shape and location alone.
  This is the clean figure.
- **batch frequency** — the prior is the word's rank by how often the batch mentions it. Optimistic,
  and partly circular: a target word's own appearances feed its count, so the word being looked for
  is pushed up by the fact that it was typed. Read it as a ceiling, not a forecast.

## The numbers

| set | gestures | index | top-1 (uniform) | top-3 (uniform) | top-1 (freq) | top-3 (freq) |
|---|---|---|---|---|---|---|
| Czech, 3 batches | 1 872 | 2 225–10 414 | **44 %** | **80 %** | 74 % | 91 % |
| English, 1 batch | 10 000 | 58 618 | **39 %** | **66 %** | 58 % | 77 % |

(Recall is unchanged by the bucketing work below, to within the tie-break shift it describes.)

Decode time, desktop JVM, per gesture:

| set | index | median | p95 | max |
|---|---|---|---|---|
| Czech | 2 k–10 k words | 0.2–1.0 ms | 0.5–3.8 ms | 33 ms |
| English | 59 k words | 4.5 ms | 12 ms | 50 ms |

Full output: `replay-report.txt` and `replay-report-en.txt` in the plan's workspace.

## Running it again

The test does nothing unless told where the batches are, so a plain `./gradlew test` stays fast —
one batch of 10 000 gestures adds two minutes. Either way works:

- write the directory's path into `.superpowers/swipe-data-dir.txt` (git-ignored), or
- export `SWIPE_DATA_DIR`, and `SWIPE_REPORT` for an **absolute** output path — tests run with `app/`
  as their working directory, so a relative one lands somewhere surprising or not at all.

## What this says

**Recall is well short of the spec's ≥ 90 % / ≥ 97 %**, and short on an index that is *easier* than
the real one: 59 k words at the top end against a planned cap of 150 000. Nothing here is a reason
to abandon the approach — the scorer has never been tuned, and these are the starting constants the
plan said were starting constants — but it does mean the second plan should not be written as if
integration were the only thing left.

**Latency is the harder finding.** Time grows with the index, and the English run at 59 k words
already sits at a 12 ms p95 and a 50 ms worst case *on a desktop JVM*. The spec's budget is 50 ms on
a phone, which is several times slower, and a decode happens repeatedly while the finger is still
moving. The earlier 60–120 ms estimate was not pessimism. The next section measures where that time
goes.

**The shape of the gap is informative.** Top-3 at 80 % with a uniform prior on Czech means the right
word is usually *in* the candidate set and ranked wrong, not pruned away. That points at the scoring
weights and the degenerate shape channel already ledgered as a deferred minor, rather than at the
pruning radius being too tight.

## What pruning removes

Measured through the decoder's own gate (`SwipeDecoder.pruneHistogram`), so this is what the hot
loop does, counting instead of scoring. Every (gesture, word) pair, 586 million of them on the
English set:

| gate | Czech (10 414 words) | English (58 618 words) |
|---|---|---|
| too short | 0.1 % | 0.0 % |
| **first key** | **86.7 %** | **87.3 %** |
| **last key** | **11.0 %** | **9.8 %** |
| not covered | 0.0 % | 0.0 % |
| length | 1.4 % | 1.9 % |
| **reaches the scorer** | **0.87 %** | **0.95 %** |

Two map lookups remove 97 % of the index, and the figure is stable across two languages and a 5.6×
difference in index size. The pruning design works.

**But the cheap gates are only cheap per word, and they run on every word.** The gate walk alone
costs 45–52 ns per word per decode, measured consistently on both sets — which means it is linear in
the index and nothing about it gets cheaper as the vocabulary grows:

| | Czech | English |
|---|---|---|
| gates alone, median | 0.47 ms | 3.04 ms |
| gates alone, p95 | 0.75 ms | 4.68 ms |
| whole decode, median | 1.02 ms | 4.49 ms |
| whole decode, p95 | 3.81 ms | 11.8 ms |
| words scored, median | 71 | 303 |
| words scored, p95 | 252 | 2 000 |
| words scored, worst | 424 | 5 833 |

Scoring costs about 4 µs per surviving word, also stable across both sets. So a decode is two linear
terms: the gate walk over the whole index, and the scorer over ~0.95 % of it.

**Extrapolated to the planned 150 000-word cap**, holding both per-unit costs: gates ≈ 7.8 ms
median, scorer ≈ 3.1 ms median, so ≈ 11 ms median and ≈ 32 ms p95 *on this desktop JVM*. A phone
doing scalar float work in ART is commonly 3–6× slower, which puts the median at 35–65 ms against a
50 ms budget, and the p95 far past it — and a decode runs repeatedly while the finger is still
moving. **The 150 000-word cap is not reachable with a linear scan.**

Two things follow, in this order:

1. ~~**Bucket the index by first key, then by last key.**~~ **Done** — see the next section. Both
   gates read nothing but a word's first and last letter, so one test per *letter* answers for
   every word with it.
2. ~~**Then fix the tail, which bucketing does not touch.**~~ **Done** — the interior-key gate was
   the missing third test, and it halved the survivor count. See "Fixing the tail" below. The
   length gate it was measured against is now second-rate rather than useless: it removes 0.8 %
   after traversal has taken 1.5 %.

The accuracy gap and the latency gap point at the same place from opposite directions: too many
wrong words are surviving to be scored.

## What bucketing bought

`WordBuckets` groups the index by each word's first and last letter, built once per index and never
per decode. The walk then tests a letter and rejects its whole group. **The stage histogram came
back byte-identical** — the same 511 933 010 words rejected at `FIRST_KEY`, the same 5 555 335
surviving — which is the measurement that matters: nothing about which words are candidates changed,
only how long it took to find out.

| English set, 58 618 words | linear scan | bucketed |
|---|---|---|
| key-gate distance tests, median | up to 117 236 | **111** |
| gates alone, median | 3.04 ms | **0.28 ms** |
| gates alone, p95 | 4.68 ms | **1.20 ms** |
| whole decode, median | 4.49 ms | **1.39 ms** |
| whole decode, p95 | 11.8 ms | **8.25 ms** |

On the Czech set, at 10 414 words, the gates went from 0.47 ms to 0.075 ms median and a whole decode
from 1.02 ms to 0.47 ms.

**Re-extrapolated to 150 000 words:** gates ≈ 0.7 ms median and 3.1 ms p95; the scorer, unchanged at
~3.7 µs per surviving word, ≈ 2.9 ms median and ~19 ms p95. So ≈ 3.6 ms median (was 11 ms) and
≈ 22 ms p95 (was 32 ms) on this desktop JVM — which at the 3-6× phone factor is **11-22 ms at the
median, inside the 50 ms budget**, and 66-132 ms at the p95, still outside it.

That is the predicted outcome: the median was the scan, and the scan is gone. **The tail is now
entirely the scorer**, running on the 2 000-word p95 survivor count, so item 2 above is the whole
remaining latency problem.

One behaviour change fell out of this, and it is worth recording because it was invisible until the
numbers moved. Ranking had been breaking exact score ties by whichever order the index happened to
be walked in; bucketing changed that order and a replay's top-1 shifted by half a point on nothing
else. Ties are now broken by spelling, which makes a decode independent of index order — and *not*
by prior, since the prior is already one of the three channels inside the score. The uniform-prior
figures above therefore differ from the pre-bucketing run by a few tenths of a point in both
directions; the frequency-prior top-1 is identical to the digit, because real priors leave almost
no exact ties.

## Fixing the tail: the gate the data had to choose

The two key gates only look at a word's ends. `StrokeKeys` adds the missing third test — measure to
each key once per gesture, then every letter of a word has to be a key the finger actually went near
— and `PruneTuning` makes every pruning constant reachable from the harness, because a constant that
cannot be swept never gets checked.

**The intuition was wrong, and the recordings said so immediately.** Requiring the stroke to pass
within 0.75 key widths of every letter threw away a third of the correct answers: top-3 on the Czech
set fell from 0.83 to 0.50. Real fingers round corners by well over a key width. So the gate was
given a second dial — how many missed letters to forgive — and both were swept, 15 combinations per
batch:

| radius | forgiven | top-3 (Czech b1) | scored med/p95 | decode µs med/p95 |
|---|---|---|---|---|
| 0.60 | 0 | 0.301 | 2 / 19 | 52 / 164 |
| 0.75 | 0 | 0.496 | 4 / 31 | 45 / 192 |
| 0.90 | 0 | 0.646 | 7 / 48 | 55 / 237 |
| 0.90 | 1 | 0.821 | 24 / 113 | 132 / 528 |
| **1.20** | **1** | **0.831** | **38 / 161** | **187 / 728** |
| 1.20 | 2 | 0.827 | 58 / 211 | 261 / 914 |
| gate off | — | 0.827 | 71 / 252 | 308 / 1064 |

**Radius 1.2 forgiving one miss** is the pick, and it is the same pick on all three Czech batches:
top-3 moves +0.4, 0.0 and −1.1 points while the words reaching the scorer roughly halve. At 1.2 the
gate is *past* the neighbouring key centre, which is exactly where intuition said it would be
useless — and on batch 1 it reads **above** the ungated figure, because removing distractors lets
the right word into the top three. A gate that improves recall is not a trade at all.

Zero forgiveness costs 2–6 points of top-3 for roughly another 1.5×, which is a bad trade while
recall is the binding problem. Two barely prunes.

**Confirmed on the English set, which the sweep never informed:** at 1.2/1, top-1 0.3884 and top-3
0.6686 against 0.3906 / 0.6711 ungated — two or three tenths of a point — for 157/1156 words scored
instead of 303/2000, and a decode of 810 µs median / 5.1 ms p95 instead of 1.37 ms / 8.3 ms.

Where that leaves the English set end to end:

| 58 618 words | linear scan | bucketed | bucketed + gated |
|---|---|---|---|
| whole decode, median | 4.49 ms | 1.39 ms | **0.81 ms** |
| whole decode, p95 | 11.8 ms | 8.25 ms | **5.11 ms** |
| words scored, median | 303 | 303 | **157** |
| words scored, p95 | 2 000 | 2 000 | **1 156** |

**Re-projected to 150 000 words:** ≈ 2.1 ms median and ≈ 13.5 ms p95 on this desktop JVM, so at the
3–6× phone factor then assumed, 6–13 ms median and 40–81 ms p95 against a 50 ms budget.

> **That factor has since been measured, and it is 9.5×.** See "On the phone" below: the real
> projection is ≈ 41 ms median and ≈ 186 ms p95, and the cap does not fit. Every phone figure above
> this line is a projection from a guess; the ones below it are not.

## On the phone: the factor was 9.5×, not 3–6×

Every latency figure above came from a desktop JVM and was carried to the phone by a guessed 3–6×
factor. That guess was the widest remaining uncertainty in the decoder, and it was wrong.

`SwipeDecodeOnDeviceTest` replays the **same harness** over the **same strokes** against the **same**
full-size index, so the only thing that changed is the machine. The index travels serialised because
building it needs a whole batch parsed at once, which does not fit an app heap;
`DeviceFixtureWriterTest` writes the fixture and measures the desktop half of the comparison in the
same run, with the same 150-gesture warm-up discarded on both sides. Recall and the stage histogram
came back **identical to the digit** on both machines, which is the check that this is the same
computation and not a differently-behaving one.

OnePlus CPH2493, Android 16, arm64-v8a. 21 034-word Czech index, 850 measured gestures, three runs:

| | desktop JVM | this phone | factor |
|---|---|---|---|
| whole decode, median | 599 µs | **5 674–5 754 µs** | **9.5×** |
| whole decode, p95 | 2 491 µs | **24 931–26 214 µs** | **10.2×** |
| whole decode, worst | 5 422 µs | **51 472–52 776 µs** | 9.6× |
| gates alone, median | 162 µs | 1 264–1 354 µs | 8.1× |
| per word scored | 6.5 µs | **66 µs** | 10.2× |

Three runs varied by under 5 %, so this is not a thermal artefact.

**At a seventh of the planned vocabulary, one gesture in 850 already took 52 ms** — the whole budget,
spent on 21 034 words.

**Re-projected to the 150 000-word cap**, scaling both linear terms by 7.13:

| | projected on this phone |
|---|---|
| median | ≈ 41 ms |
| p95 | ≈ 186 ms |

Against a 50 ms budget that is a median with no headroom at all and a p95 nearly four times over.
**The 150 000-word cap is not viable on this hardware**, and the earlier "6–13 ms median, 40–81 ms
p95" was optimistic by an order of magnitude at the tail.

> Both figures were then improved by the allocation fix two sections down: ≈ 18 ms median and
> ≈ 80 ms p95. The cap is still not reached, but it is 1.6× away rather than 3.7×.

One caveat, in the decoder's favour: this is a `debuggable` build, and ART optimises those less
aggressively than a release build. Unquantified — but it cannot close a 3.7× gap at the p95.

### Where the time actually goes

Scoring is **77 % of the median and 80 % of the p95**, at 66 µs per scored word. That is not an
algorithmic cost, it is an allocation cost: `SwipeScorer.score` builds a fresh 64-point ideal path
per candidate, so a decode over 478 survivors allocates roughly 30 000 `SwipePoint` objects, and ART
charges for every one. In order of expected gain:

1. ~~**Make scoring allocation-free**~~ **Done** — 2.2× at the median and 2.4× at the p95 on the
   phone, scores unchanged. See "Making scoring allocation-free" below.
2. ~~**Sweep `SAMPLE_COUNT` down from 64.**~~ **Done, and it is a dead end** — 64 sits on the recall
   plateau, and below it the saving is 13–20 % for 0.3–0.5 points of top-3. Kept at 64. See
   "Sweeping the sample count" below, whose useful finding is that the *gates* do not respond to it
   at all.
3. ~~**Cache each word's ideal path length per layout.**~~ **Done** — a third off the gate walk and
   20 % off a whole decode, once the harness stopped misrepresenting how often a device rebuilds its
   key map. See "Caching the ideal path lengths" below, which is also the cautionary tale.
4. **Then re-measure here and set the cap from the measurement.** With steps 1 and 3 the p95 is
   8.4 ms at 21 034 words, so it fits 50 ms at roughly **125 000 words** — within reach of the
   planned 150 000 for the first time. That is a projection from a measured phone figure, and the
   honest way to close it is to build a real 150 000-word index on the phone and replay against it,
   which also measures the one thing still unmeasured: how long building the index takes there.

### Making scoring allocation-free

The diagnosis above said scoring was garbage rather than arithmetic, and it was worse than
estimated. Each candidate built a fresh 64-point ideal path, and the shape channel normalised
**both** paths into `List<Pair<Float, Float>>` — boxing every coordinate, and redoing *the gesture's
own* normalisation once per word in the index. Around five hundred allocations per candidate; a
quarter of a million per decode.

`ScoreWorkspace` splits the work in two. What belongs to the gesture — resampling and its normalised
form — happens once per decode. What belongs to a candidate is written into reused `FloatArray`s.
Two boxed `Float`s then showed up as the last per-word allocations, both found by measuring rather
than by reading: the hot function's `Float?` return (33 bytes/word), then `KeyMap.widthOf`'s
`Float?` (17 bytes/word). With both unboxed the counter reads **1 byte per candidate**, which is
rounding on the JIT's own bookkeeping.

Scores are unchanged — the goldens in `ScoreUnchangedTest` were captured from the implementation
before the rewrite, and recall on both machines came back identical to the digit, as did the stage
histogram. The gate timings also did not move, which is the control: the change touched scoring and
nothing else.

| 21 034-word index, 850 gestures | before | after | gain |
|---|---|---|---|
| desktop, median | 599 µs | 347 µs | 1.7× |
| desktop, p95 | 2 491 µs | 1 531 µs | 1.6× |
| **phone, median** | **5 716 µs** | **2 581 µs** | **2.2×** |
| **phone, p95** | **25 495 µs** | **10 585 µs** | **2.4×** |
| phone, worst | 52 212 µs | 22 830 µs | 2.3× |
| phone, per word scored | 66 µs | **18.9 µs** | 3.5× |
| phone, gates alone | 1 310 µs | 1 317 µs | unchanged (control) |

**The phone gained more than the desktop, and that was the prediction**: HotSpot bump-allocates into
a TLAB and collects young garbage almost for free, while ART charges real time for both. A desktop
measurement of an allocation fix systematically understates it — 1.7× there, 2.2× here — which is
the same lesson as the 9.5× factor itself, in a different costume.

The phone/desktop factor is now 7.4× at the median and 6.9× at the p95, down from 9.5× and 10.2×,
because the part ART punished hardest is the part that went away.

**Re-projected to 150 000 words**, on the phone: ≈ **18 ms median** (was 41 ms) and ≈ **80 ms p95**
(was 186 ms). The median now sits comfortably inside the 50 ms budget. The p95 is over by 1.6×
rather than 3.7×, and the viable cap moves with it: the p95 fits 50 ms at roughly **99 000 words**
now, against 41 000 before, or about 70 000 with real headroom. The planned 150 000 is no longer far
away.

What is left is split almost evenly — at 150 000 words the projection is 37 ms of gates against
43 ms of scoring at the p95 — so neither side can be ignored, and `SAMPLE_COUNT` is the one dial that
cuts both: every channel and the ideal-path fill are linear in it, and 64 was never measured.

### Sweeping the sample count: a negative result

`SAMPLE_COUNT = 64` had never been measured, and after the allocation fix it looked like the one
dial that cuts the gates and the scorer together. It is not, and the sweep says so plainly. Czech
batch 1, uniform prior:

| samples | top-3 | gates µs med/p95 | decode µs med/p95 |
|---|---|---|---|
| 8 | 0.329 | 35 / 99 | 35 / 101 |
| 16 | 0.735 | 45 / 144 | 55 / 179 |
| 24 | 0.814 | 49 / 166 | 65 / 233 |
| 32 | 0.828 | 51 / 172 | 72 / 266 |
| 48 | 0.832 | 49 / 172 | 77 / 289 |
| **64** | **0.831** | **51 / 172** | **83 / 297** |
| 96 | 0.832 | 61 / 192 | 119 / 399 |

Recall plateaus by 32 and 64 sits on the plateau — so the starting value was a good guess. But the
saving below it is small: 32 buys 13–20 % of a decode across the three batches and costs 0.3–0.5
points of top-3. **Keeping 64.** Trading recall for 15 % of latency is the same bad trade that was
refused for the traversal gate's forgiveness, and for the same reason: recall is 66–83 % against a
97 % target, and latency is now within reach of other changes that cost nothing.

The sweep's real value is in the `gates` column: **it barely moves**. 51 µs at 64 samples, 51 µs at
32, and the gate walk is now the larger half of the p95 at 150 000 words. Only `StrokeKeys` and the
resampling scale with the sample count; everything else the gates do is per-word work on a word's
letters, and no amount of coarser sampling touches it.

**So the next lever is the length gate, not the sample count.** It recomputes each candidate's ideal
polyline length on every gesture — one `sqrt` per letter, for every word in a surviving letter group
— and that length depends only on the word and the layout, never on the stroke. It is a
per-(word, layout) constant being recomputed a few hundred thousand times a decode. Cached when the
layout changes, that gate becomes a subtraction, and on these numbers it is worth roughly a third of
the gate walk: at 150 000 words the p95 projection would fall from about 80 ms toward 57 ms. That is
the same shape of insight as bucketing — stop paying per word for something that is not per word.

### Caching the ideal path lengths, and nearly rejecting it on bad evidence

The length gate's input — how far a perfect trace of a word would travel — is a constant of the word
and the layout. It was recomputed with a `sqrt` per letter for every word in every surviving letter
group, on every gesture. `LetterBucket` now computes it once per layout.

**The first measurement said it was 20 % slower on the phone, and that was nearly the end of it.**
Three runs, consistent, reproducible against a re-measured control. What saved the change was that
the desktop reported 303 µs and then 415 µs for *identical code* — ±35 % — which said the desktop
signal had never been real, and so prompted asking why the phone disagreed with the projection
instead of accepting it.

The cause was the harness. It built a fresh `KeyMap` for **every recorded gesture**, so an
identity-keyed cache never hit; and the recorded set holds five contributors' keyboard geometries
interleaved, so even sharing key maps left the one-slot cache thrashing. A miss costs more than the
gate it replaces, because it computes lengths for every word in the bucket rather than only the
few that reach the length gate. A device has exactly one layout for a whole session and never does
this. Both were fixed: the harness keeps one key map per distinct layout, and the fixture groups
records by layout.

Controlled A/B then — same fixture, same device, three runs each, cache on and off:

| phone, 21 034 words, one layout | no cache | cached | gain |
|---|---|---|---|
| **gate walk, median** | **1 305 µs** | **867 µs** | **1.50×** |
| gate walk, p95 | 4 871 µs | 2 641 µs | 1.84× |
| whole decode, median | 2 607 µs | 2 187 µs | 1.19× |
| whole decode, p95 | 10 144 µs | 8 443 µs | 1.20× |

A third off the gate walk, which is what was projected. Recall identical to the digit.

Two lessons, both paid for:

- **A benchmark that misrepresents the deployment can invert a result.** Rebuilding the key map per
  stroke was a harness detail nobody had reason to examine until something cached depended on it.
- **An integration requirement falls out of this:** the engine must build one `KeyMap` per layout
  and reuse it across gestures. Build one per decode and this cache becomes a 20 % *regression* in
  production — the harness demonstrated precisely that, by accident.

Numbers in this section are not comparable with the ones above it: grouping the fixture by layout
changes which 850 gestures are measured. Within the A/B everything is held fixed but the cache.

### Running it again

Never with `./gradlew connectedDebugNoMinifyAndroidTest`: that task uninstalls the app under test
when it finishes, which here is the keyboard someone is using, and it takes the data directory —
settings, snippets, in-app dictionaries, this fixture and its report — with it. It did that once.

```
./gradlew assembleDebugNoMinify assembleDebugNoMinifyAndroidTest
adb install -r app/build/outputs/apk/debugNoMinify/OldaKeyboard_<version>-debugNoMinify.apk
adb install -r app/build/outputs/apk/androidTest/debugNoMinify/app-debugNoMinify-androidTest.apk
adb push <fixture>/index.bin /data/local/tmp/swipe/index.bin
adb shell "cat /data/local/tmp/swipe/index.bin | run-as cz.olda.keyboard.debug \
    sh -c 'cat > /data/data/cz.olda.keyboard.debug/files/swipe/index.bin'"   # and gestures.json
adb shell am instrument -w -e class helium314.keyboard.swipe.SwipeDecodeOnDeviceTest \
    cz.olda.keyboard.debug.test/androidx.test.runner.AndroidJUnitRunner
adb shell "run-as cz.olda.keyboard.debug cat /data/data/cz.olda.keyboard.debug/files/swipe/report.txt"
```

`run-as` is the route because the app's own external files directory is not readable by the app when
`adb shell` wrote into it, and it works only because the build is debuggable. Afterwards, reinstall
the variant that belongs on the phone and delete the fixture.

## What it is not

- Not Olda's thumbs. Someone else's hand, someone else's phone, someone else's keyboard size.
- Not an unbiased sample. These recordings were gathered through the closed Google library, so
  strokes it rejected outright are under-represented.
- Not the real vocabulary. A 150 000-word index from the installed dictionaries adds distractors
  this run never saw, and brings a real language prior these runs had to fake.
