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

// About thirty sampled frames carry a five-letter word, so roughly six frames per letter. Twelve is
// two letters' worth of room: enough to find a letter the finger lingered on, while keeping the
// search linear in frames rather than quadratic.
const int GestureScoringParams::ALIGNMENT_LOOKAHEAD_FRAMES = 12;

// Skipping frames between letters is the normal case, not an error -- most frames belong to the
// travel between keys. So this must be nearly free. Typing's cheapest per-unit cost, COST_COMPLETION
// at 0.00624f, is the scale to sit near.
const float GestureScoringParams::COST_SKIPPED_FRAME = 0.01f;

// Five times a skipped frame. Leaving the tail of the stroke unexplained is a real error: the finger
// went somewhere and the word does not account for it. With needsToTraverseAllUserInput false,
// nothing else prices that at all, so this cost is what keeps a three-letter word from winning a
// stroke that drew eight letters.
const float GestureScoringParams::COST_UNCONSUMED_FRAME = 0.05f;

// Between the two, because both readings are true: a letter the finger never drew is a guess, but
// under-drawing the end of a word is something people do constantly. Typing charges 0.00624f per
// completed character; a gesture should charge more than that and less than ignoring the stroke end.
const float GestureScoringParams::COST_COMPLETION_PER_CHAR = 0.02f;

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
