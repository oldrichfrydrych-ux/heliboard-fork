# Choosing the subtitles/Wikipedia mix

The plan called for scoring three mixes (3:1, 1:1, 1:0) against Olda's exported Czech user history
and picking the best top-3. **That measurement could not be made, and the reason is worth more than
the measurement would have been.**

## The held-out set is empty

Exported from the phone on 2026-12-22 with `ExportUserHistoryTest`:

```
history dictionaries present: [UserHistoryDictionary.cs.dict, UserHistoryDictionary.en-US.dict]
UserHistoryDictionary.cs.dict: 5 words, 0 pairs, 693 bytes
```

Five words. **Zero pairs.** `evaluate` scores predicted successors against observed pairs, so there
is nothing to divide by -- not a thin sample, an empty one.

This confirms the diagnosis the whole branch rests on. The design argued that Czech predictions are
absent because n-gram entries are the only thing the prediction path reads, and user history is the
only Czech n-gram source on this phone. It has learned **nothing** in months of use, and the reason
is circular: predictions never appear, so they are never tapped, so no pair is ever reinforced past
the threshold that makes it count.

## So the mix is a judgment, not a measurement

**3:1 subtitles:Wikipedia**, on these grounds:

- Subtitles are dialogue -- the register a phone keyboard actually types. `nevím -> co`,
  `dobrý -> den` and `mám -> tě` come from that half.
- Wikipedia is formal prose, and over-weighting it would bias the strip toward encyclopedic
  connectives nobody texts. Its value is vocabulary breadth and the inflected forms subtitles use
  rarely, which is worth a quarter, not a half.
- 1:0 was rejected for the same reason the corpus has two halves at all: subtitle Czech is
  colloquial and transcription-noisy, and Wikipedia is the only check on it here.

Scoring a held-out slice of the same corpus was rejected in the design as circular and is no less
circular now: it would measure how much the corpus resembles itself.

## What would settle it later

`Evaluate.kt` and its tests are on the branch and work; only the data is missing. Once the phone has
been typing Czech **with** predictions for a few weeks, its history will hold real pairs, and then:

```
tools/run-device-tests.sh helium314.keyboard.dict.ExportUserHistoryTest
./gradlew :app:testInstrumentedUnitTest --tests '*EvaluateTest*' -PbigHeap \
  -Dcorpus.dir=... -Dhistory=<the exported .combined>
```

Note one wrinkle before reading an export back: `DictIO.writeCombinedDictionary` for a history
dictionary can emit empty words, which `readCombinedDictionary` (a `FusionDictionary`) cannot take.
Filter those lines out first.
