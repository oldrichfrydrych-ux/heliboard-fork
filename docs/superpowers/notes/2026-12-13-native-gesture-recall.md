# Where the native beam loses the word

**The policy's shortfall is recall inside the search, and the loss is concentrated in long
words.** Over the same 850 labelled gestures the A/B used, the right word is somewhere in the
policy's own answer for 0.609 ± 0.033 of them and nowhere in it for the rest — while every one of
the 847 distinct targets is in the phone's dictionaries, exactly as spelled. Nothing is missing
before the search starts; the search is where it goes.

That splits the 0.305 top-3 gap against the Kotlin engine into two terms that call for different
work:

| | |
|---|---|
| 0.824 → 0.609 | **0.215** — the beam never holds the word. No ranking change can reach this. |
| 0.609 → 0.519 | **0.090** — the beam holds it and the strip cuts it off below rank three. |

The ranking term is the smaller one, which is consistent with the two ranking defects fixed in
`6a13709b` moving top-3 by only +0.019.

## What was measured

`GesturePolicyAbTest` grew two measurements, run on the phone against the installed dictionaries
(`cs/main_user.dict`, `en-GB/main.dict`) and the same fixture the A/B replayed:

- `theTwoEnginesDidNotSearchTheSameVocabulary` — does either vocabulary hold the answer at all.
- `howDeepTheAnswerSitsWhenItComesBackAtAll` — where in the returned list the answer sits, by
  target length. `max` truncates only after the native side has answered, so asking for a thousand
  asks for everything it was willing to return; it returned 36 every time, 18 per dictionary.

### Vocabulary: not the explanation

| vocabulary | holds the target |
|---|---|
| engine index, 21 034 words | 1.000 ± 0.000 |
| policy `.dict`, exact spelling | **1.000 ± 0.000** |
| policy `.dict`, any case form | 1.000 ± 0.000 |

Zero of 847 distinct targets are outside the policy's vocabulary. A figure of 1.000 is a reason to
doubt the instrument before believing it, so the test carries a negative control: six nonsense
strings, all six correctly absent. `isInDictionary` discriminates, so the 1.000 stands.

The engine's 1.000 is not a coincidence and is now asserted rather than noted:
`SwipeHarness.indexFrom` puts **every record's own target word** into the index, so its vocabulary
contains the answer to every gesture in the set by construction.

### Recall by target length: the signature

| target length | gestures | anywhere in the list | top-3 |
|---|---|---|---|
| 2–3 | 19 | 0.895 ± 0.138 | 0.579 ± 0.222 |
| 4–5 | 117 | 0.718 ± 0.082 | 0.513 ± 0.091 |
| 6–7 | 255 | 0.655 ± 0.058 | 0.549 ± 0.061 |
| 8–9 | 270 | 0.622 ± 0.058 | 0.559 ± 0.059 |
| 10+ | 189 | **0.434 ± 0.071** | 0.418 ± 0.070 |

Two failure modes, cleanly separated by length. **Short words** the beam finds easily and ranks
badly — 0.895 found against 0.579 at top-3. **Long words** it mostly never finds, and ranks well
when it does: at 10+ characters, 0.418 of the 0.434 it finds are already in the top three, so
nothing is being cut off. A miss comes back with candidates whose median length is 6 against a
median target of 8.

## What the probes eliminated

Each was one variable, reverted afterwards; neither is a value anyone should ship, and tuning them
against the only gesture set available is what [the rulings](2026-12-12-native-gesture-rulings.md)
rule out.

- **Beam width.** `MAX_CACHE_DIC_NODE_SIZE` 170 → 1000, a 5.9× wider queue: recall 0.609 → 0.622,
  top-3 0.519 → 0.529. Inside the interval. The word is not being evicted from a full queue, so
  the comment on that constant — "let the measurement argue for more" — has its answer, and the
  answer is no. Recall@30 → recall@36 adds 0.001, so the list is not short of the word either: it
  genuinely is not in the terminal set.
- **The spatial cut.** `MAX_SPATIAL_DISTANCE` 1.5 → 12.0: every figure identical to three
  decimals. Reading `proximity_info_state_utils.cpp:608` afterwards says why —
  `maxPointToKeyLength` **clamps** a point-to-key distance (`std::min`), it does not decide which
  keys are admitted. So this probe eliminated a dial, not a mechanism. The question it looked like
  it was asking — whether the right keys are reachable from the stroke at all — is still open.

## What this means, and what it does not

The beam has every answer available to it and does not reach the long ones. Width is not the
limit and the distance clamp is not the limit, which leaves the cost model and the expansion rules.
The hypothesis worth testing next, because `needsToTraverseAllUserInput()` is false and a terminal
is therefore allowed before the stroke is consumed: **the unexplained-frame price is too cheap, so
short complete words terminate at a better price than the deeper path that would reach the long
word.** That price is the one `6447d242` changed, and the length signature is exactly what an
under-priced leftover would produce. Testing it is one constant and one run — and whatever it
shows, the value itself cannot be settled on this gesture set.

Not measured, and worth one cheap run before the above: **how many words each vocabulary holds.**
The engine searched 21 034. The policy searched two roughly one-megabyte tries whose word count
this measurement never counted — likely an order of magnitude more, which would mean far more
wrong words fitting any given stroke. Coverage is equal; density is not, and density is not a
defect in the policy.

## A correction to the measurement note

[`2026-12-12-native-gesture-measurement.md`](2026-12-12-native-gesture-measurement.md) opened by
calling the 850 gestures "Olda's own swipes, recorded on this phone". **They are not.**
`DeviceFixtureWriterTest` builds `device-cs/gestures.json` by parsing the three Czech
`*.gestures.json.zst` batches and taking the first thousand labelled active-mode records from
them; `fixture.txt` beside the data records the same thing ("records read: 1872" is the batch
count exactly). They are the **HeliBoard Gesture Data Project's** recordings, by other people on
other devices, and the attribution is theirs. The error is corrected in that note and in
`tactus-gesture-data/README.md`.

Nothing measured changes: both engines replayed the same strokes against the same recorded
geometry, which is what made the comparison a comparison. What changes is who the strokes belong
to, and therefore what they are evidence about — they say nothing yet about how this decoder
handles Olda's own hand.
