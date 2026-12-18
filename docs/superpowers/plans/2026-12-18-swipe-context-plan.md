# Previous-word context for the swipe decoder (F3) — plan

Design: `docs/superpowers/specs/2026-12-18-swipe-context-design.md`, approved 2026-12-18.

Branch: `feat/swipe-context`, from main. Nothing here depends on #23 or #33.

## Order of work

### 1. A probability the swipe package can reach

`DictionaryFacilitator` gains one method and `DictionaryFacilitatorImpl` implements it, delegating
to the group's main dictionary:

```kotlin
fun getNgramProbability(ngramContext: NgramContext, word: String): Int
```

Returning `Dictionary.NOT_A_PROBABILITY` when there is no dictionary, no context or no bigram. This
is the design's one unavoidable upstream cost: `dictionaryGroups` and `mainDict` are private and
nothing else on the interface returns a probability.

Purely additive, and it is the whole of the upstream API change.

### 2. `swipe/SwipeContextRanker.kt` — the re-rank

Takes the candidates, a lookup function and the context; returns a re-ordered list.

```
adjusted = score * (1 + CONTEXT_WEIGHT * p)
```

`p` is the probability mapped to `[0, 1]`, and **zero** when the context is empty, the lookup throws
or returns `NOT_A_PROBABILITY`.

Tests, red first:
- **the promise**: with an empty context the list out of the ranker is the same words, the same
  order and **the same floats**. Asserted on the floats, because "same order" would pass even if
  every score had moved.
- the same, when the lookup returns `NOT_A_PROBABILITY` for everything
- a strong bigram lifts a close second past a first
- a strong bigram does **not** lift a badly-shaped word past a good one
- a lookup that throws leaves the order and the scores alone
- the list is truncated to `CAPACITY` after re-ranking, not before

### 3. Wiring, and the width

`SwipeTyping.resultsWith` asks the engine for `DECODE_WIDTH` candidates instead of
`SwipeSuggestions.CAPACITY`, re-ranks, then takes `CAPACITY`. `Suggest.kt` passes the facilitator's
lookup down to `resultsFor`.

`DECODE_WIDTH` is a constant in one place so the measurement in step 4 has one thing to vary.

A test that the decoder is asked for the wider number, so a future edit cannot quietly put the
truncation back before the re-rank and make the whole feature a no-op — which is exactly the failure
the design found in today's code.

### 4. The width, measured

`DECODE_WIDTH` cannot be chosen by reasoning. `SwipeDecodeOnDeviceTest` reports a p95 against the
spec's **50 ms** budget, so run it on the phone at 3, 8 and 16 and take the largest that fits with
room to spare.

**This runs through `tools/run-device-tests.sh` and nowhere else.** The script installs with
`adb install -r`, instruments, pulls the reports and then rebuilds and reinstalls `optimized` and
re-selects the IME. AGP's `connectedInstrumentedAndroidTest` uninstalls the app when it finishes and
takes its data with it -- settings, every snippet, every learned word -- which has already cost
exactly that twice.

It also replaces the keyboard on Olda's phone for the length of the run, so **it needs his word
before it starts**, not after. Until then the constant ships at the conservative end and the PR says
so rather than implying it was measured.

### 5. A count that fails fast

Behind `DebugFlags`, how often the re-rank moves first place at all. Near zero on real gestures
means `CONTEXT_WEIGHT` or `DECODE_WIDTH` is wrong, and the fortnight-long F2 comparison would
otherwise be the first hint. Counts only, no words -- `SwipeLog` already refuses to log decoded
text and that does not change.

### 6. Checks

- the unit suite no worse than main's, measured at the branch start
- `SwipeScorerGoldenTest` passes untouched, and `swipe/SwipeScorer.kt`'s diff is empty
- `assembleOptimized` builds
- `app/build.gradle.kts` and `AndroidManifest.xml` diffs empty

## What this plan will not do

Choose `DECODE_WIDTH` by guessing and present it as measured. If the phone run does not happen, the
PR says the number is unmeasured.
