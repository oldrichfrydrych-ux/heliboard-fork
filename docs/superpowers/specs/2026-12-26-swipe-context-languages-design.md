# Swipe context in two languages (T3) — design

**Status: proposed, awaiting Olda's approval. No code written. Builds on T2 (PR 72).**

## Intent

In "pošli mi feedback k tomu reportu" a swipe should hit the Czech and the English words without
switching anything. Today the previous word is looked up in the first language only, and the decoder
does not know which language is being written.

## What reading the code added

1. **The two languages answer on different scales.** A pair found in the English dictionary comes
   back as the word's own frequency plus up to sixteen steps, so a common word gets a large bonus
   after anything it has ever followed. T2 already counts that frequency, so it would count twice.
   The Czech pairs were written with every word at frequency 1, and each word's strongest successor
   scores the same: all four pairs probed on 2026-12-22 gave 247. Asking both languages and taking
   the larger number, as a direct reading of the task would do, compares two different things.
2. **"No previous word" is not what the code calls no context.** The start of a sentence counts as a
   valid context, and a language's confidence carries over from the sentence before. The language
   advantage therefore needs its own check that a real word comes first.
3. **Learned pairs are out of reach.** The learned dictionary does not implement the lookup, so it
   always answers "unknown". Reaching it takes one more small change in an upstream file.
4. **300 words are too few to prove much.** With 100 mixed words, a change that fixes 6 and breaks 1
   gives p = 0.13. With 300, the same rates fix 18 and break 3, which gives p = 0.001.

## Recording sentences

HeliBoard's recorder shows single random words from one dictionary, so it cannot be used.

A small recording screen shows a sentence and marks the word to swipe. After each swipe it moves on,
whatever the decoder thought, and one button repeats the last word. It stores the stroke, the key
layout, the word, and the words before it **as the sentence has them**, so one error does not spoil
the next word. Words are grouped as Czech, English or mixed by their sentence.

- The screen exists **only in the measuring build**, never in the everyday keyboard. That build is
  installed for the session through `tools/run-device-tests.sh --keep`, and `--restore` puts the
  everyday one back.
- Recordings go from the phone to the PC by cable, into `tactus-gesture-data/` beside the
  repository. Neither they nor the sentences enter the repository.
- Claude writes neutral everyday sentences **before** looking up any pair in the dictionaries, so
  they are not chosen to suit them. Olda can change any of them. Czech is shown with diacritics.
- Proposed size: **600 words**: 300 in mixed sentences, 150 Czech, 150 English. It can be done in
  several sittings; the screen remembers where it stopped.

## What changes in the decoder

Four steps, in this order. Each has its own switch in the code and its own measurement.

| step | change |
|---|---|
| 1. both languages | every active language is asked about the previous word, and the best answer counts |
| 2. context weight | today's 0.35 is swept for the first time |
| 3. language advantage | a word in the language not being written loses a little, step 0.05 |
| 4. learned pairs | the user's own word pairs, on their own scale and with their own weight |

**Scale.** For step 1 an answer becomes how far the pair lifts the word above its own frequency:
`(p - f) / (255 - f)`. That undoes the encoding above and gives 0 to 1 in either language. It is
measured against the raw number used today, and the raw number stays if it does better.

**Language advantage.** Uses the existing `LocaleWeighting` and confidence, so swiping and tapping
agree on the language. The index has known each word's languages since T2.

- A word in both languages takes the better of the two.
- A word only the user has is not penalised.
- Weights are divided by the largest, so the current language stays at exactly 1.

**What must not move.** With one language, steps 1 and 3 change nothing. With no word before, the
language advantage is off. Tests pin both, comparing scores exactly and not only their order.

**Learned pairs** cannot be judged from prepared sentences: they are Olda's own habits, and
the prompts are not. Proposed: leave step 4 to T4, which designs learning from use. If it stays here,
the measurement can only show that it does no harm.

## Measurement

1. The phone replays each recorded word through the real decoder and dictionaries, and writes down
   the best 16 candidates with their scores, languages, frequencies, pair answers and the language
   weights at that point in the sentence. Dictionaries open only on the phone, and this keeps it to
   one run.
2. The PC sweeps the weights over that table. **Control first:** today's settings must give the same
   words the phone gave.
3. Sentences are split in two by a fixed seed, whole sentences together and each group evenly. One
   half chooses, the other confirms once.
4. Swept: context weight 0, 0.1, 0.2, 0.35, 0.5, 0.75, 1; language step 0, 0.025, 0.05, 0.1; lifted
   against raw. The best point on the first half goes to confirmation. No preference is set in
   advance: T2 had one, and it picked the wrong formula.

Results are given separately for Czech, English and mixed, as gestures fixed and broken with an exact
McNemar test. Each also says how many misses were the right word with the wrong diacritics, which
T4 needs to know. The 16 candidates show whether the right word was past today's 8.

## What ships

On the confirming half, against T2:

- mixed top-1 is better with p < 0.05,
- Czech and English top-1 and top-3 are not significantly worse,
- p95 decode on the phone stays under 50 ms, lookups included.

A step that adds nothing by itself is left out. If the whole does not pass, the result is written
down and the change is not merged. With half of the mixed words confirming, about 9 fixed for 1
broken is needed, so a small real gain could still be missed.

Without recordings, code and tests can be prepared, but no weight is set and nothing is merged.

## Where the code goes

- `swipe/SwipeContextRanker.kt`: the calculation; `SwipeDecoder.kt`: candidates carry their languages
- new `swipe/SwipeContext.kt`: what the languages answered about one word
- upstream: `getNgramProbability` in `DictionaryFacilitator`, its two implementations and
  `Suggest.kt` is **replaced** by one method returning answers for each language, so the number of
  hooks does not grow. Its comment, which calls one language intentional, goes with it.
- recording screen in the `instrumented` source set; measuring tools beside the T2 ones

## Not in this phase

Diacritics, finger speed, learning from corrections, the T2 formula and weight, tapping, and new
dictionaries.

## For Olda to decide

1. **600 words instead of 300**, or fewer with a weaker answer?
2. **Learned pairs in T4** instead of here?
3. May Claude write the sentences, or will Olda supply his own?
