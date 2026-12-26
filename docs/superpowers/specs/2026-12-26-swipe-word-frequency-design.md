# Swipe word frequency (T2) — design

**Status: approved 2026-12-26 and measured. Result, including where it departed from this design:
`docs/superpowers/notes/2026-12-26-swipe-word-frequency.md`.**

## Intent

When a stroke fits two words, the common one should win. Today it barely has a say.

`IndexBuilder.fromProbabilities` turns a dictionary's frequencies into evenly spaced ranks. In a
dictionary of 170 000 words, ranks 100 and 1 000 end up 0.0053 apart. After the prior's weight
(0.15 of 2.15) that is **0.0004** of a score. With the logarithm of the rank it would be **0.013**.

The hypothesis is that this is why a small prior weight won on 2026-12-20: a rank spreads its range
over the rare tail, so weighting it up mostly adds noise. This phase tests that. It may be wrong.

## What reading the code added

1. **Equal frequencies get different priors.** The Czech dictionary has about 253 distinct values
   over 3.15 million words, and `BEST_FIRST` breaks ties by a scrambled hash. That order is right
   for deciding what the cap keeps, but `fromProbabilities` also turns it into the prior, so two
   equally common words score differently by accident. The candidates below share ranks on ties.
2. **There are unused recordings.** The 850 gestures all tuning has used come from the first 1 000
   usable Czech ones out of 1 872 records. The rest, and an English batch of 10 000, can confirm a
   winner that was chosen on the 850.
3. **The next-word dictionary is in the indexed folder.** `ngram_user.dict` sits beside the main
   Czech one. Its words are written at frequency 1 and `shouldIndex` drops anything at 2 or below,
   so it should add nothing. That is luck rather than intent, so a test will pin it.

These are the HeliBoard Gesture Data Project's recordings, not Olda's hand. T2 can show that a
formula is better in general, not that it is better for him.

## The three calculations

Each is computed within one dictionary, so Czech and English stay comparable.

| | prior of a word | ties |
|---|---|---|
| **A, today** | `1 - rank / (n - 1)` | scrambled |
| **B, log rank** | `1 - ln(rank) / ln(n)`, rank from 1 | shared |
| **C, frequency** | `f / highest f in that dictionary` | shared by nature |

A is also measured with shared ties, as **A2**. Without it, a win for B could not be told apart from
simply removing the accidental order. A2 is a diagnostic; it ships only if it wins like any other.

C trusts each dictionary's own scale. The `f` in these files is already roughly logarithmic, so C may
land close to B. If the two cannot be told apart, B is preferred, because it does not depend on how
a dictionary's author scaled the numbers.

## Index format, version 2

The file stores facts, not a finished prior, so a later formula change needs no new walk.

- Per source dictionary: language, and how many indexed words have each frequency. That count is
  enough to derive `n`, the highest `f`, and the shared rank for B, C and A2.
- Per word: its text, which sources contain it, and its frequency in each. A word in both Czech and
  English keeps both, which T3 needs.
- The prior is computed on load. A word in several sources takes the highest, as today.

In memory `IndexedWord` gains only a small source mask. Expected cost is under 3 MB on top of the
measured 14.6 MB; the device run will measure it.

**Migration.** `WordIndex.VERSION` goes from 1 to 2. An old file is then refused by the existing
version check and the existing build service rebuilds it. Both dictionaries took 4.3 s on the phone.
Until that finishes swipe offers nothing and tapping is unaffected, exactly as after importing a
dictionary. Tests: a version 1 file is refused without a throw, and the rebuild replaces it.

## Learned words

`PersonalWords` goes through the same calculation, but over a few hundred words. The most used
learned word gets 1.0, level with the most common word in Czech, and under B the rest stay high too.

Proposed rule:

- A word also in the main dictionary keeps the main dictionary's prior.
- A word found only among the learned ones gets one fixed prior: what a word at rank 1 000 of the
  largest installed dictionary gets. It is common enough to win a close call, not enough to beat
  everyday words.

This gives up ordering among learned words, and a common word no longer rises through use. T4 is
where learning from habit is designed. Rank 1 000 is a judgement: the recordings contain no learned
words, so it cannot be tuned. What can be measured is harm, by adding 500 made-up learned words
drawn from the index's rare tail, never a target, and counting the gestures they spoil.

## Measurement

1. The phone builds one measurement index in the new format, uncut, from the same two dictionaries,
   through `tools/run-device-tests.sh`. Everything after that runs on the PC.
2. **Control first.** A at weight 0.15 and 300 000 words must reproduce 0.6200 / 0.8094 to four
   decimals. If it does not, stop and find out why before comparing anything.
3. **Choose** on the 850. For each calculation, weights 0, 0.05, 0.1, 0.15, 0.2, 0.3, 0.45, 0.6, 0.9
   and 1.2. Shape stays at 1 and the cap at 300 000. Reported with the 0.5 score floor and without,
   because a changed prior also moves scores against that floor.
4. **Confirm** the single chosen point against A at 0.15 on the unused Czech recordings and on
   1 000 English ones picked with a fixed seed.

Every comparison is paired: gestures fixed, gestures spoiled, and an exact McNemar test. The report
carries file hashes and counts only. No recordings, words or index enter the repository.

## What ships

The chosen calculation goes into the app only if all of these hold:

- top-1 is better on the 850 and on the unused Czech recordings, each with p < 0.05,
- English top-1 is not significantly worse, and top-3 is not significantly worse in either language,
- p95 decode on the phone stays under 50 ms and the index under 30 MB.

Otherwise the note records the result and nothing in how words are scored changes. In that case the
new format and the learned-word rule are not merged either; T3 can take the format from the branch.

## Where the code goes

All of it is in this fork's own `swipe/` package. No upstream file changes.

- new `WordPrior.kt`: the calculations, as pure functions
- `WordIndex.kt`, `IndexBuilder.kt`: format 2, frequencies and sources kept through the merge
- `PersonalWords.kt`: the learned-word rule
- `SwipeScorer.kt`: only the default prior weight, and only if a new one wins
- tests, the replay harness, and a note in `docs/superpowers/notes/`

## Not in this phase

Previous word, language weighting, `CONTEXT_WEIGHT`, diacritics, the shape and location channels,
the cap. The 90 % and 97 % targets belong to T2 to T4 together and are not a gate here.

## For Olda to decide

1. Learned words: is the fixed prior acceptable until T4?
2. The phone is needed once for the measurement index and once for the final timing. Each run swaps
   the keyboard for a test build and puts the normal one back at the end.
