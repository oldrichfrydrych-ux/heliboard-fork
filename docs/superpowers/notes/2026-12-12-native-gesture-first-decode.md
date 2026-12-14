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

## A wrong conclusion, and how it was caught

The first version of this note, and the commit that carried it, said the beam could not expand a
node two letters long -- that `GestureTraversal::getProximityType` was called with a two-letter
parent "exactly zero times", on 377 nodes that had children in the trie. That was wrong, and it was
wrong for an instructive reason.

The probe logged every placement: several hundred `__android_log_print` calls per decode, times
eighteen decodes per gesture. **logcat drops messages under that load.** The zeros were an empty
buffer, not an empty queue, and they were read as proof.

Re-probed with a low-volume filter -- log only nodes three letters or longer, a few hundred lines
instead of tens of thousands -- and the beam turns out to be fine:

| word length | nodes weighted on one stroke |
|---|---|
| 3 | 181 |
| 4 | 63 |
| 5 | 23 |
| 6 | 2 |

Five- and six-letter candidates are built on every stroke. The decode runs 15 to 22 beam levels.
Nothing is stuck.

The lesson is cheap to state and was expensive here: a probe that changes the system's timing is
not a neutral observer, and an absence it reports is not evidence until the probe is quiet enough
to be trusted.

## The real wall: long words are built and then out-scored

The beam builds `hello`-length candidates and the strip still shows two letters, so the defect is in
what the candidates cost, not in whether they exist.

The arithmetic is not close. The per-letter cost is a negative log probability -- measured between
0.1 for the key under the finger and about 12 for a key nowhere near it. A five-letter word pays
five of those; a two-letter word pays two and then pays `COST_UNCONSUMED_FRAME` for every frame it
left unexplained. That cost is **0.05**, so abandoning nine frames of an eleven-frame stroke costs
0.45 -- less than one mediocre letter. Explaining the whole gesture is cheaper to skip than to do.

Confirmed by experiment rather than argument. With `COST_UNCONSUMED_FRAME` temporarily at 1.0, the
same `h-e-l-l-o` stroke offered **ZO | Geo | REO** where it had offered **Go | Hl | He**: three
letters where there had been two. The constant was reverted immediately -- 1.0 is a probe, not a
value, and nothing here has earned the right to pick one.

So: a constant roughly two orders of magnitude below the scale it is compared against, which is the
kind of thing Task 7 is meant to fix. It is not fixed here, for one reason: the right number is not
a number to invent. `mCharProbabilities[frame][NOT_AN_INDEX]` already holds, per frame, the negative
log probability of skipping that frame -- the pipeline computes exactly this quantity, on exactly
the right scale, and nothing in the fork reads it. Replacing a flat constant with it is a design
change with a test of its own, and the design spec deliberately marked that lookup a trap for
letters, so using it for frames needs to be argued rather than slipped in.

## The fix, and what the phone said after it

Both flat constants are gone, not retuned. `COST_SKIPPED_FRAME` and `COST_UNCONSUMED_FRAME` are
replaced by `probabilityAt(frame, NOT_AN_INDEX)` -- the same lambda the alignment already receives,
asked a different question. `ProximityInfoStateUtils` writes that entry for every sampled frame as
`-logf` of the skip probability, derived from the speed and the straightness of the stroke at that
point, and nothing in this fork had ever read it.

It is the same quantity on the same scale as the per-letter costs, measured from the gesture rather
than guessed at, and it tells apart two things a single constant cannot: a frame the finger raced
through, which is nearly free to skip, and one it paused on, which is not.

The alignment accumulates it in frame order while it searches, so what a letter pays for landing at
a later frame is exactly what the stroke says those frames were worth. The terminal charges the same
thing for every frame after the last letter. Two tests pin the distinction -- two strokes identical
except in what skipping frame 0 costs, placing the letter differently.

On the phone, same adb-driven strokes as before:

| stroke | before | after |
|---|---|---|
| `h-e-l-l-o` | committed `Lo`, offered Go \| Hl \| He | committed **`Hello`**, offers Hero \| Jelo \| Jello |
| `c-e-s-k-y` | committed `Sy`, offered Esy \| S \| Sky | committed **`Český`**, offers Češky \| Česky \| Čejky |

The Czech line is the one worth pausing on. The stroke crossed the plain keys `c e s k y`; the
decoder answered with words carrying a háček and a čárka that the finger never drew. That is
`CharUtils::toBaseLowerCase` folding the node's code point before the key lookup, which is the
single thing that makes a Latin-key gesture decoder usable for Czech at all, and this is the first
evidence it works end to end.

Still not a measurement. Two strokes, machine-driven, no sample size, no interval. What it shows is
that the decoder now answers with whole words rather than fragments -- which is the precondition for
measuring anything.

## What this means for the plan

Task 8's A/B can run now. It could not before: a decoder that answered a five-key stroke with two
letters would have produced a real number about `COST_UNCONSUMED_FRAME` rather than about the
policy.

What has not been measured at all: latency (the skip cost adds one lookup per frame stepped over, in
the innermost loop of the decoder), accuracy against the Kotlin engine, and anything from a human
finger. Those are Task 8 and the spec's run 3, in that order.
