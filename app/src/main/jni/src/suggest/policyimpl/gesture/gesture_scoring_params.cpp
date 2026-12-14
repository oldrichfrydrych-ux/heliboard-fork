/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "suggest/policyimpl/gesture/gesture_scoring_params.h"

namespace latinime {

// Typing uses 1.0f. A gesture frame sits between keys far more often than a tap does -- the finger
// is moving through the space between letters, not stopping on them -- so the beam has to tolerate
// more distance before it prunes a branch. Half again as much is a guess with the right sign.
const float GestureScoringParams::MAX_SPATIAL_DISTANCE = 1.5f;

// Deliberately typing's own 170, not more. This is the single biggest latency dial, the 50 ms p95
// budget is the binding constraint, and the facilitator runs one beam per dictionary group
// concurrently -- so the real cost is this number times the number of locales. Start where tap
// typing is known to work and let the measurement argue for more.
//
// It argued against it. With the placement fan-out at K = 3, width 512 costs 50 ms p95 for a whole
// decode against 37 ms at this width -- over the budget, for beam slots that MAX_ALIGNMENT_CANDIDATES
// buys more cheaply. Measured 2026-12-14; the table is on that dial.
const int GestureScoringParams::MAX_CACHE_DIC_NODE_SIZE = 170;

// Typing's value, and the reduction it guards is kept: a locale the user barely writes in should not
// cost the same beam width as the one they are writing now.
const int GestureScoringParams::MAX_CACHE_DIC_NODE_SIZE_FOR_LOW_PROBABILITY_LOCALE = 50;

// Typing's value, because the quantity is not ours: the locale weight comes from the facilitator,
// one per dictionary group, and the question "is this locale unlikely enough to decode narrowly" has
// the same answer whether the input was tapped or drawn.
const float GestureScoringParams::LOCALE_WEIGHT_THRESHOLD_FOR_SMALL_CACHE_SIZE = 0.99f;

// Identical to typing's 1.1214f, and that is the point rather than laziness. The facilitator merges
// the per-locale beams by final score, so gesture scores have to land on the same scale as the ones
// the suggestion strip already shows. Changing this changes cross-language ranking, which is why the
// spec flags it for measurement rather than argument.
const float GestureScoringParams::DISTANCE_WEIGHT_LANGUAGE = 1.1214f;

// Measured, after the design guessed and the phone disagreed. The design assumed about thirty
// sampled frames for a five-letter word, roughly six per letter, and sized this at two letters'
// worth. Driving real touch events through the keyboard on 2026-12-13 gave 11 frames for a stroke
// across five keys, and 14 to 17 for the same path sent with four times as many raw points:
// HeliBoard resamples by distance travelled, not by digitiser rate, so a stroke is about three
// frames per key and no amount of finger detail adds more.
//
// Twelve was therefore not two letters' worth of room, it was the whole gesture. Every letter could
// be placed anywhere in the stroke, so the cheapest placement for the first letter often consumed
// it, and the word had to end early. The phone showed it exactly: of 345 terminals reached on one
// five-key stroke, 344 were one or two letters long, and the first letter was placed on every
// frame from 0 to 11.
//
// The window is not "a letter's worth of frames", because frames are not spaced by letters. The
// resampling is by distance, so the number of frames between two letters is the distance between
// their keys: on the measured stroke h-e-l-l-o the h-to-e leg took about 3 frames, e-to-l about 5,
// and the doubled l none at all. A window has to clear the LONGEST leg a word can ask for, or the
// next letter is simply unreachable and the word ends there -- which is what four did when it was
// tried: it was derived from the average and the average is the wrong statistic.
//
// Eight is the keyboard's own geometry: its diagonal is about seven frames at the measured spacing
// of roughly 165 px per frame, so eight clears any jump between any two keys with one frame to
// spare, while staying under the 11-frame stroke so a letter still cannot be placed at the far end
// of a gesture it has not travelled.
//
// This is a bound, not a tuned value, and a bound is all the alignment can offer: it places each
// letter at its own cheapest frame without regard for what the letters after it will need, so no
// window size makes it right. See the Task 7 note; the A/B in Task 8 is what has the standing to
// replace the greedy placement.
const int GestureScoringParams::ALIGNMENT_LOOKAHEAD_FRAMES = 8;

// How many placements the alignment hands back per letter, and so how many children the beam may
// emit for one matched character. One is the greedy argmin the decoder shipped with: the alignment
// returns its single cheapest frame and the beam takes it, which is the behaviour every measurement
// before 2026-12-13 describes.
//
// Three, from the geometry and the clock, and from neither the recall nor the ranking these 850
// gestures show at each setting.
//
// Geometry: a stroke passing a key has one cost minimum near it, and the placements worth carrying
// are that minimum and its neighbours on either side -- before the turn, at it, after it. A fourth
// is a second minimum, which belongs to a different letter.
//
// The clock, measured over the 850 gestures on an optimised build with two dictionaries live, as the
// p95 of what one whole decode costs. Each pair was run twice, once going up this list and once
// coming back down it, because a single run on this phone drifts by more than the differences it is
// asked to resolve. The two rows that fit the budget carry both passes; the two that break it carry
// one figure each, because the harness refuses the run before it prints the per-dictionary split and
// its failure message rounds to whole milliseconds:
//
//   width 170, K 1    8.9 / 9.1 ms    -- the greedy argmin this replaced
//   width 170, K 3    37.0 / 38.7 ms
//   width 512, K 3    50 ms           -- over, but only just: that is the rounded figure from the
//                                        budget assertion, so somewhere between 0 and 2 per cent
//                                        over, on a phone whose single-run spread is wider than that
//   width 170, K 5    73 ms           -- over, and not a margin call
//
// These are a property of this implementation, not of the algorithm: alignLetterAt rescans the
// lookahead window once per branch, so one child pays the alignment search K times and keeps one
// result each time. Computing it once per child could move both of the verdicts above. Re-sweep
// before trusting them again if that changes.
//
// So three at the upstream width is the largest pair that fits, and widening the beam rather than
// fanning it out is what does not fit. The budget is read on the whole decode rather than on the
// slowest single dictionary: they decode one after another, so the total is what someone waits for.
const int GestureScoringParams::MAX_ALIGNMENT_CANDIDATES = 3;

// COST_SKIPPED_FRAME and COST_UNCONSUMED_FRAME were here, at 0.01f and 0.05f, and they are gone
// rather than retuned. Both priced a frame the word did not explain, against per-letter costs that
// the phone measured between 0.1 and about 12 -- negative log probabilities, because that is what
// ProximityInfoStateUtils leaves in mCharProbabilities. Walking away from nine frames of an
// eleven-frame stroke therefore cost 0.45, less than one mediocre letter, and the decoder answered
// a five-key stroke with two-letter words because abandoning a gesture was cheaper than explaining
// it.
//
// The replacement is not a bigger constant. mCharProbabilities[frame][NOT_AN_INDEX] already holds,
// per frame, the -log probability that this frame belongs to no key, derived from the speed and the
// straightness of the stroke right there; ProximityInfoStateUtils fills it for every sampled frame
// and nothing in this fork read it. It is the same quantity, on the same scale, measured from the
// gesture instead of guessed about it -- and it distinguishes a frame the finger raced through,
// which is nearly free to skip, from one it paused on, which is not. A single constant cannot.
// Between the two, because both readings are true: a letter the finger never drew is a guess, but
// under-drawing the end of a word is something people do constantly. Typing charges 0.00624f per
// completed character; a gesture should charge more than that and less than ignoring the stroke end.
const float GestureScoringParams::COST_COMPLETION_PER_CHAR = 0.02f;

// How many letters of one word the stroke may fail to support at all. See gesture_omission.h for
// what the hatch is for and why its gate is narrower than typing's.
//
// One, and the reason is the flood rather than taste. The hatch fires only where the stroke offers a
// letter no placement, but "no placement" is a property of the stroke, not of the word: on a short
// or scribbled stroke many letters have none, and a budget of two lets a word reach every other word
// sharing a four-letter prefix. The beam then fills with words the stroke says almost nothing about,
// which is the failure AOSP's own processDicNodeAsOmission comment warns of. One keeps the hatch to
// what it was diagnosed for -- the single cut corner in a long word -- and makes the budget itself
// the thing a sweep can move, rather than the thing that has to be right first time.
const int GestureScoringParams::MAX_OMISSIONS_PER_WORD = 1;

// What skipping such a letter costs, on the scale everything else here is on: negative log
// probabilities, which the phone measured between 0.1 and about 12 per letter.
//
// 4.0 sits deliberately high in that band. The hatch has to lose to any word that explains the whole
// stroke -- a skipped letter is real evidence against a word -- while still beating the alternative,
// which is not a worse word but no word at all, since without the hatch the whole branch dies. Below
// about 1.0 it is cheaper than a mediocre matched letter, so the decoder would prefer skipping a
// letter to placing it badly, and start answering long strokes with words that ignore their middles.
// Above about 12 it never wins and the hatch is decoration.
//
// Charged once per skipped letter, and it does NOT earn a larger divisor: CT_OMISSION forwards the
// input index by zero, so DicNodeStateScoring::addDistance adds this to the numerator with the
// denominator unchanged. A word that skips a letter is therefore penalised more than the raw number
// suggests, which is the shape worth having and the reason this is not tuned against the per-letter
// range directly. An untuned starting value, not a measured one: the sweep is its own task.
const float GestureScoringParams::COST_OMISSION = 4.0f;

// Typing's TYPING_BASE_OUTPUT_SCORE and TYPING_MAX_OUTPUT_SCORE_PER_INPUT, for the same reason as
// DISTANCE_WEIGHT_LANGUAGE: the strip mixes these results with other sources, so the scale has to
// match what is already there.
const float GestureScoringParams::FINAL_SCORE_BASE = 1.0f;
const float GestureScoringParams::FINAL_SCORE_PER_INPUT = 0.1f;

// Typing's three values, deliberately unchanged. Every other constant here was reasoned about from
// what a gesture is; these were not, because the question they answer is not a spatial one. "Is this
// word probable enough to keep going past" is a language-model question, and the language model is
// the same one tap typing reads. Picking different numbers would be inventing a difference I cannot
// defend and cannot measure -- multi-word gestures are off in v1, so no harness can reach these.
// When multi-word is enabled they are the first thing to measure, not the first thing to trust.
const int GestureScoringParams::THRESHOLD_NEXT_WORD_PROBABILITY = 40;
const int GestureScoringParams::THRESHOLD_NEXT_WORD_PROBABILITY_FOR_CAPPED = 120;

// Four characters. A short word that is also capitalised is usually a name the user meant to stop
// at rather than the opening of a phrase, so continuing past it clears the higher bar above.
const int GestureScoringParams::THRESHOLD_SHORT_WORD_LENGTH = 4;

} // namespace latinime
