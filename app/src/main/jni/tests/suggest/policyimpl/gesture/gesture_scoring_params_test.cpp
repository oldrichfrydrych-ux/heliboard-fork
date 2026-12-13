/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "suggest/policyimpl/gesture/gesture_scoring_params.h"

#include <gtest/gtest.h>

#include <cmath>

namespace latinime {
namespace {

// Pinned on purpose: a sweep must change this test deliberately, not by accident. Every constant
// GestureScoringParams declares appears here, and the reasoning for each value lives beside its
// definition in gesture_scoring_params.cpp.
TEST(GestureScoringParamsTest, constantsHaveTheirChosenValues) {
    EXPECT_FLOAT_EQ(1.5f, GestureScoringParams::MAX_SPATIAL_DISTANCE);
    EXPECT_EQ(170, GestureScoringParams::MAX_CACHE_DIC_NODE_SIZE);
    EXPECT_EQ(50, GestureScoringParams::MAX_CACHE_DIC_NODE_SIZE_FOR_LOW_PROBABILITY_LOCALE);
    EXPECT_FLOAT_EQ(1.1214f, GestureScoringParams::DISTANCE_WEIGHT_LANGUAGE);
    EXPECT_FLOAT_EQ(0.99f, GestureScoringParams::LOCALE_WEIGHT_THRESHOLD_FOR_SMALL_CACHE_SIZE);
    EXPECT_EQ(8, GestureScoringParams::ALIGNMENT_LOOKAHEAD_FRAMES);
    EXPECT_FLOAT_EQ(0.01f, GestureScoringParams::COST_SKIPPED_FRAME);
    EXPECT_FLOAT_EQ(0.05f, GestureScoringParams::COST_UNCONSUMED_FRAME);
    EXPECT_FLOAT_EQ(0.02f, GestureScoringParams::COST_COMPLETION_PER_CHAR);
    EXPECT_FLOAT_EQ(1.0f, GestureScoringParams::FINAL_SCORE_BASE);
    EXPECT_FLOAT_EQ(0.1f, GestureScoringParams::FINAL_SCORE_PER_INPUT);
}

TEST(GestureScoringParamsTest, costsAreFiniteAndNonNegative) {
    for (const float cost : { GestureScoringParams::COST_SKIPPED_FRAME,
                              GestureScoringParams::COST_UNCONSUMED_FRAME,
                              GestureScoringParams::COST_COMPLETION_PER_CHAR }) {
        EXPECT_TRUE(std::isfinite(cost));
        EXPECT_LE(0.0f, cost);
    }
}

// The ordering is the reasoning, so it is worth a test of its own: skipping a frame in the middle of
// a word is the normal case and must be nearly free; a letter the finger never drew is a guess; and
// leaving the tail of the stroke unexplained is the real error, because with
// needsToTraverseAllUserInput false this cost is the only thing that prices it at all.
TEST(GestureScoringParamsTest, skippingAFrameIsCheaperThanGuessingALetterIsCheaperThanIgnoringTheStrokeEnd) {
    EXPECT_LT(GestureScoringParams::COST_SKIPPED_FRAME,
              GestureScoringParams::COST_COMPLETION_PER_CHAR);
    EXPECT_LT(GestureScoringParams::COST_COMPLETION_PER_CHAR,
              GestureScoringParams::COST_UNCONSUMED_FRAME);
}

// A gesture frame sits between keys far more often than a tap does, so the beam has to tolerate more
// distance before it prunes. If this ever drops to typing's 1.0f, that is a decision, not a tidy-up.
TEST(GestureScoringParamsTest, toleratesMoreSpatialDistanceThanTapTyping) {
    EXPECT_LT(1.0f, GestureScoringParams::MAX_SPATIAL_DISTANCE);
}

// The lookahead bounds the alignment search, so it bounds the whole decode's cost. Zero would make
// every letter land on the parent's own frame; unbounded would make the search quadratic in frames.
TEST(GestureScoringParamsTest, theAlignmentLookaheadIsBoundedAndUsable) {
    EXPECT_LT(0, GestureScoringParams::ALIGNMENT_LOOKAHEAD_FRAMES);
    EXPECT_GE(32, GestureScoringParams::ALIGNMENT_LOOKAHEAD_FRAMES);
}

// The locale weight is a probability-like number the facilitator hands down per dictionary group, so
// the threshold that calls a locale unlikely belongs on the same scale tap typing uses. At or above
// 1.0f it would call every locale unlikely and shrink every beam.
TEST(GestureScoringParamsTest, theLowLocaleWeightThresholdIsOnTheSameScaleAsTapTyping) {
    EXPECT_LT(0.0f, GestureScoringParams::LOCALE_WEIGHT_THRESHOLD_FOR_SMALL_CACHE_SIZE);
    EXPECT_GT(1.0f, GestureScoringParams::LOCALE_WEIGHT_THRESHOLD_FOR_SMALL_CACHE_SIZE);
}

} // namespace

// Measured on the phone on 2026-12-13, driving real touch events through the keyboard: a stroke
// across five keys samples to 11 frames, and still only 14-17 when the same path is sent with four
// times as many raw points. HeliBoard resamples a stroke by distance travelled, not by how often
// the digitiser fired, so this frame count is a property of the gesture, not of the instrument.
//
// That makes the window the alignment searches the decisive number. A letter may be placed anywhere
// in [fromFrame, fromFrame + ALIGNMENT_LOOKAHEAD_FRAMES]. If that window reaches the far half of
// the stroke, the first letter can be placed almost anywhere in the gesture, nothing is left for
// the letters after it, and the word has to end early -- which is exactly what the phone showed: of
// 345 terminals reached on one stroke, 344 were one or two letters long.
//
// The window is bounded on both sides, and the first value tried here got one of them wrong.
//
// Too large and it spans the gesture: the second letter is placed at whichever frame is cheapest
// anywhere in the stroke, often the last, and nothing is left for the letters after it.
//
// Too small and the next letter is unreachable. Frames are spaced by distance travelled, so the
// frames between two letters are the distance between their keys -- on the measured stroke the
// h-to-e leg took about 3 frames and e-to-l about 5. A window sized from the average of those
// (four was tried, on 2026-12-13) cannot reach across the longest leg, and the word ends at two
// letters for the opposite reason.
//
// So: at least the longest leg a word can ask for, and strictly inside the shortest stroke.
TEST(GestureScoringParamsTest, theAlignmentWindowClearsTheLongestLegAndStaysInsideAStroke) {
    const int longestMeasuredLegBetweenTwoKeys = 5;
    const int shortestMeasuredStroke = 11;
    EXPECT_LE(longestMeasuredLegBetweenTwoKeys,
            GestureScoringParams::ALIGNMENT_LOOKAHEAD_FRAMES);
    EXPECT_LT(GestureScoringParams::ALIGNMENT_LOOKAHEAD_FRAMES, shortestMeasuredStroke);
}
} // namespace latinime
