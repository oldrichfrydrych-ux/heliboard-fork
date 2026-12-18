# Previous-word context for the swipe decoder (F3)

Design, 2026-12-18. Assignment item F3.

> Dekodér hodnotí tvar tahu, polohu a četnost slova (`swipe/SwipeScorer.kt:151–165`). Předchozí
> slovo dostává, ale nepoužívá ho (`swipe/SwipeSuggestions.kt:44–65`). Přepočítej nejlepší kandidáty
> podle pravděpodobnosti po předchozím slově ze stávajících slovníků. Bez kontextu musí být výsledek
> stejný jako dnes; zlaté testy skóre (`ScoreUnchangedTest`) musí projít beze změny. Odezva musí
> zůstat v dosavadním rozpočtu, měřeno stávajícím testem na telefonu.

## Four findings before any design

### 1. The golden test is called something else, and pins less than the assignment implies

There is no `ScoreUnchangedTest`. The golden file is
`app/src/test/java/helium314/keyboard/swipe/SwipeScorerGoldenTest.kt`, and it pins
`SwipeScorer.scoreOrNaN` — one function, 1e-4 tolerance, scores captured before the allocation
rewrite.

So "the golden tests must pass unchanged" is satisfied *trivially* by not touching the scorer, which
this design does not. That is not the same as the real promise, "bez kontextu musí být výsledek
stejný jako dnes", which is about the candidate list the strip receives. **Nothing currently tests
that**, so this work adds a test for it rather than leaning on a golden file that cannot see it.

### 2. Re-ranking three candidates cannot help, because three is all there are

`SwipeTyping.resultsWith` does:

```kotlin
val candidates = engine.decode(points, keyboard, SwipeSuggestions.CAPACITY)   // CAPACITY = 3
```

The decoder is *asked for* three and returns three. Reordering three by context changes which of
three already-plausible words goes first — a small effect, and never the case the feature is for,
which is the right word sitting fourth because its shape was slightly worse.

So the re-rank needs a wider list than the strip shows: decode `N > 3`, re-rank by context, take 3.
`N` is the whole cost of this feature, and the reason the latency budget is in the assignment.

### 3. The probability exists and is already computed by native code

`BinaryDictionary.getNgramProbability(NgramContext, String)` — exactly P(word | previous words) from
the dictionary files already on the phone, through `getNgramProbabilityNative`.

It needs the APK's own `libjni_latinime.so`, which ships with every build. This is **not** the
sideloaded library: `JniUtils.sHaveGestureLib` guards *gesture decoding*, which is why the fork has
its own Kotlin decoder at all. Dictionary lookup has always been native and always present.

### 4. It is unreachable from here, and that is the one upstream cost

`DictionaryFacilitatorImpl.dictionaryGroups` is `private`, `DictionaryGroup.mainDict` is `private`,
and the `DictionaryFacilitator` interface exposes `getSuggestionResults` and nothing that returns a
probability. There is no path from a fork file to the dictionaries.

So one method has to be added to the interface and its implementation:

```kotlin
/** P(word | ngramContext) from the main dictionary, or NOT_A_PROBABILITY. */
fun getNgramProbability(ngramContext: NgramContext, word: String): Int
```

Two upstream files, a handful of lines, purely additive. It is the smallest hook available and there
is no fork-only alternative — the swipe index holds unigram priors only, so the data is not already
in this fork's hands.

## The design

### Where

A new fork file, `swipe/SwipeContextRanker.kt`, applied in `SwipeTyping.resultsWith` between the
decode and `SwipeSuggestions.resultsFrom`. `SwipeScorer` is not touched at all, and neither is the
index.

### How the two numbers combine

A decoder score is `1f / (1f + something non-negative)`, so it lives in `(0, 1]`. The ngram
probability is a binary-dictionary probability, `0..255`, or `NOT_A_PROBABILITY`.

```
adjusted = score * (1 + CONTEXT_WEIGHT * p)
```

where `p` is the probability mapped into `[0, 1]`, and **`p = 0` whenever there is no context, no
dictionary, or no bigram for this word**.

That shape is chosen for one property: with no context every multiplier is exactly `1`, so the
scores are not merely ordered the same, they are *the same floats*, and what goes downstream to
`SuggestedWordInfo` is bit-identical. A fourth weighted term inside the scorer would have changed
`total` and moved every score in the app, including the goldens.

`CONTEXT_WEIGHT` is a named constant, not a swept one. There is no data to sweep against — see the
open question — so it starts deliberately small, where a strong bigram can lift a close second past
a first but cannot rescue a badly-shaped word.

### What `N` should be

Unknown, and this design will not guess it. The plan measures: `SwipeDecodeOnDeviceTest` already
reports a p95 against the spec's **50 ms** budget, and the implementation will run it at `N` of 3
(today), 8 and 16 on the phone before a value is chosen. The cost is `N - 3` extra scored candidates
plus `N` native probability lookups per gesture.

If 8 does not fit the budget, the feature ships at whatever does, including not at all — the budget
is the assignment's constraint and is not negotiable against a better word list.

### Which dictionaries

The main dictionary only, not the user history. Learned bigrams would help, but "naučená slova v
indexu" is F4, and reading personal history into the ranker here would do half of F4 invisibly and
make its measurement impossible to attribute. Incognito does not need special handling because
nothing is written and nothing is learned; the lookup is a read of a file that shipped with the APK.

## Tests

- **the promise**: with an empty `NgramContext`, the candidate list out of `resultsWith` is
  identical — same words, same order, same scores — to the list without the ranker. Asserted on the
  floats, not on the order.
- a candidate with a strong bigram overtakes a slightly better-shaped one
- a candidate with no bigram is unchanged, including its score
- `NOT_A_PROBABILITY`, a null dictionary and a throwing lookup all leave the order alone
- `SwipeScorerGoldenTest` passes untouched, which it must since the scorer is untouched
- on the phone: `SwipeDecodeOnDeviceTest` p95 inside 50 ms at the chosen `N`

## The open question the assignment asks to answer

> Nahrané tahy jsou jednotlivá slova bez kontextu, takže přínos nejde změřit stávající sadou.
> Navrhni, jak ho změřit.

The recorded gestures are isolated words, so the replay set is blind to this by construction. It
cannot be fixed by replaying harder.

**Measure it with F2.** `swipesUndone / swipes` is the rate at which Olda rejects what the decoder
produced, on his own phone and his own words. The procedure:

1. #45 lands; the counters run for a fortnight on the current decoder. That is the baseline, and it
   is why F2 came first.
2. F3 lands; the counters run another fortnight.
3. Compare the rate, not the counts — which is precisely why `wordsTyped` was added as a sixth
   counter, since the absolute number moves with how much he happened to swipe.

This is a slow measurement with a sample size of one person, and it should be described as that
rather than as a benchmark. It is also the only honest one available: a decoder improvement that
cannot be seen in the rate at which its answers get deleted is not an improvement anyone would feel.

A second, faster check worth having in the same run: log, behind `DebugFlags`, how often the
re-rank changes first place at all. If that is near zero on real gestures, `CONTEXT_WEIGHT` or `N`
is wrong and no amount of waiting will show it.

## Upstream files this will touch

| file | change |
|---|---|
| `latin/DictionaryFacilitator.java` | one method on the interface |
| `latin/DictionaryFacilitatorImpl.kt` | its implementation, delegating to the main dictionary |
| `latin/suggestions/Suggest.kt` | passing the facilitator's lookup into `SwipeTyping.resultsFor` |

`SwipeScorer.kt`, the index and the scoring weights: untouched. No new permission, no new library.

## What this will not do

Use context to *generate* candidates rather than re-rank them, which would mean the index growing a
bigram structure and a different feature altogether. Nor will it touch `CAPACITY`: the strip still
shows three.
