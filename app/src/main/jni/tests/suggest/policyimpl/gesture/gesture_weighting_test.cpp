/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "suggest/policyimpl/gesture/gesture_weighting.h"

#include <gtest/gtest.h>

#include "defines.h"
#include "suggest/policyimpl/gesture/gesture_scoring_params.h"

namespace latinime {
namespace {

// getMatchedCost takes a session, so it cannot be reached from here; the arithmetic it wraps can.
// These two functions are where "does this word explain the stroke" is actually priced, and with
// needsToTraverseAllUserInput false they are the ONLY thing pricing it -- nothing else stops a
// three-letter word from winning a stroke that drew eight letters.

TEST(GestureWeightingTest, unconsumedFramesCostMoreTheMoreAreLeft) {
    // Review Focus 3, the short-word direction. The same letter placed at frame 5 of a 30-frame
    // stroke left 24 frames unexplained; at frame 5 of an 8-frame stroke it left 2.
    EXPECT_LT(terminalCostForUnconsumedFrames(5, 8), terminalCostForUnconsumedFrames(5, 30));
}

TEST(GestureWeightingTest, aWordThatEndsWithTheStrokeCostsNothingExtra) {
    EXPECT_FLOAT_EQ(0.0f, terminalCostForUnconsumedFrames(7, 8));
}

TEST(GestureWeightingTest, aLetterPlacedPastTheStrokeEndIsNeverARefund) {
    // The trap in the obvious arithmetic: (sampledInputSize - 1 - lastAligned) goes negative once
    // the last aligned frame is at or past the end, and a negative terminal cost would REWARD a
    // word for not fitting the stroke. Clamped at zero, so the worst case is free, never paid.
    EXPECT_FLOAT_EQ(0.0f, terminalCostForUnconsumedFrames(8, 8));
    EXPECT_FLOAT_EQ(0.0f, terminalCostForUnconsumedFrames(40, 8));
    EXPECT_GE(terminalCostForUnconsumedFrames(40, 8), 0.0f);
}

TEST(GestureWeightingTest, anEmptyStrokeCostsNothingRatherThanSomethingNegative) {
    EXPECT_GE(terminalCostForUnconsumedFrames(0, 0), 0.0f);
    EXPECT_GE(terminalCostForUnconsumedFrames(-1, 0), 0.0f);
}

TEST(GestureWeightingTest, completionCostsPerCharacterBeyondTheStroke) {
    EXPECT_FLOAT_EQ(3.0f * GestureScoringParams::COST_COMPLETION_PER_CHAR, completionCost(3));
    EXPECT_GT(completionCost(3), completionCost(1));
}

TEST(GestureWeightingTest, aWordThatNeedsNoCompletionCostsNothing) {
    // Review Focus 3, the long-word direction: the per-character charge is what stops the beam from
    // extending a word past the stroke for free.
    EXPECT_FLOAT_EQ(0.0f, completionCost(0));
    EXPECT_FLOAT_EQ(0.0f, completionCost(-2));
}

TEST(GestureWeightingTest, neitherCostCanReachTheUnreachableValue) {
    // Both are added to a real candidate's distance. If either could reach MAX_VALUE_FOR_WEIGHTING
    // a merely long word would be indistinguishable from an impossible one.
    const float unreachable = static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    EXPECT_LT(terminalCostForUnconsumedFrames(0, MAX_WORD_LENGTH), unreachable);
    EXPECT_LT(completionCost(MAX_WORD_LENGTH), unreachable);
}

} // namespace
} // namespace latinime
