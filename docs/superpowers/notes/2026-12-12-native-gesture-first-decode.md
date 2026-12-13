# The policy's first real decode, and the wall it hit

2026-12-13. Task 7 of the native gesture policy plan.

The policy had never produced a word. It does now. It also cannot produce a word longer than two
letters, for a reason that is neither the alignment nor any constant, and that is the finding.

## How the gestures were made

The brief says "the implementer walking the list once". The implementer has no thumb, so the strokes
were driven over adb with `input motionevent DOWN/MOVE/UP`, interpolated between key centres read
off a screenshot of the real keyboard at 1240x2772. Every point is a real touch event through the
real input stack: the keyboard cannot tell it from a finger, and `mIsBatchMode` was true for all of
them.

What it is not: a human stroke. The timing is machine-even, the corners are exact, and there is no
tremor. It is enough to make the decoder run and to read what it does. **It is not a measurement,
and nothing here is an accuracy claim.** The spec's run 3 -- Olda's own thumb in daily use -- is
still the thing that decides whether this feature is any good.

One self-inflicted note: `am force-stop` on the keyboard package made Android fall back to Gboard as
the active IME. Restored with `ime set` within the minute. Do not force-stop an IME you are using.

## It works, as far as it goes

Swiping `c-e-s-k-y` committed `Sy` and offered **Esy | S | Sky**. Swiping `h-e-l-l-o` committed `Lo`
and offered **Go | Hl | He**. Real entries from the real `.dict` trie, scored and ordered. The
engine line confirms it: `engine=policy nativeAnswered=true`.

Nothing longer than two letters, ever, on any run.

## What the alignment is actually doing (it is right)

Logging every placement showed the alignment working as designed. At the start of the `hello`
stroke, with the finger on `h`:

| letter | key | cost |
|---|---|---|
| h | 15 | 0.118 |
| g | 14 | 1.119 |
| f | 13 | 2.417 |
| d | 12 | 4.356 |

That is the home row fanning out from the finger, priced by distance, which is exactly what
`-logf`'d frame probabilities should give. Later letters land correctly too: with the eight-frame
window, `e` places at frame 5 for 0.59 and `l` at frame 10 for 0.28. Of 253 placements on one
stroke, 235 succeeded; the 18 failures were letters genuinely off the stroke.

The alignment is not the problem.

## The stroke is much shorter than the design assumed

A stroke across five keys samples to **11 frames**. Sent again with four times as many raw points,
the same path gave 14 to 17. HeliBoard resamples by distance travelled, not by digitiser rate, so
this is a property of the gesture and no amount of finger detail adds frames.

The design assumed about thirty frames for a five-letter word and sized `ALIGNMENT_LOOKAHEAD_FRAMES`
at 12 to be "two letters' worth of room". Twelve is not two letters' worth of an 11-frame stroke; it
is the whole thing. The placement histogram showed the consequence directly -- the first letter was
placed on every frame from 0 to 11, anywhere in the gesture.

Tried four, derived from the average of about three frames per key. Worse, and instructively so: the
h-to-e leg takes 3 frames and the e-to-l leg takes 5, so a window built from the average cannot
reach across the longest leg and the next letter becomes unreachable. The average is the wrong
statistic; the longest leg is the right one.

Settled on **8**: the keyboard's diagonal at the measured spacing of roughly 165 px per frame, so it
clears any jump between any two keys, while staying under the shortest stroke so a letter still
cannot be placed at the far end of a gesture it has not travelled. Pinned by
`theAlignmentWindowClearsTheLongestLegAndStaysInsideAStroke`.

**This did not fix the symptom.** It is kept because the evidence that 12 was wrong is direct and the
placement histogram did change. It is a bound, not a validated improvement, and it is the only
constant Task 7 touched.

## The wall: the beam stops at two letters

Four window sizes, same result. So it is not the window. Instrumenting the traversal and the
weighting answered it:

- Nodes two letters long are weighted normally -- 377 of them on one stroke, with finite costs.
- **377 of those nodes have children in the trie** (`hasChildren()` true).
- `GestureTraversal::getProximityType` is called with a two-letter parent **exactly zero times**.

So two-letter nodes are built, priced, found to have children -- and never expanded. Levels three and
beyond re-expand nodes of depth 0 and 1 instead. The beam cannot reach a third letter, which is why
every candidate on every stroke is one or two letters, and why `hello` can only ever come back as
`He` or `Lo`.

Ruled out by measurement, not by argument: the alignment (235/253 placements correct), the lookahead
window (identical at 4, 8 and 12), the dictionary (the nodes have children), the cost scale (finite
and sensibly ordered), `isTotalInputSizeExceedingLimit` (45 code points, we are at 2), and
`AKLOGE`-reported index errors (that macro compiles to nothing at `FLAG_DBG ?= false`, so its silence
proved nothing and was not used as evidence).

What is left is the push into the next-active queue in `Suggest::processExpandedDicNode`, or the
level loop in `Suggest::getSuggestions` -- both upstream, both reached through dials this policy
owns. That is the next thing to find, and it is not a constant.

## What this means for the plan

Task 8 is "a number against engine 2 over the same gestures in the same run". Measuring a decoder
that cannot emit a word longer than two letters would produce a real number about nothing. The
depth-2 cap has to be found and fixed first; the A/B is worth running the day after that, not before.
