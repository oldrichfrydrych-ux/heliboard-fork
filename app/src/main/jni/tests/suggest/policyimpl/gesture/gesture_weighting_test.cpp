/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "suggest/policyimpl/gesture/gesture_weighting.h"

#include <gtest/gtest.h>

#include <vector>

#include "defines.h"
#include "suggest/policyimpl/gesture/gesture_scoring_params.h"

namespace latinime {
namespace {

// getMatchedCost takes a session, so it cannot be reached from here; the arithmetic it wraps can.
// These two functions are where "does this word explain the stroke" is actually priced, and with
// needsToTraverseAllUserInput false they are the ONLY thing pricing it -- nothing else stops a
// three-letter word from winning a stroke that drew eight letters.

// A stroke's own per-frame skip cost, which is what terminalCostForUnconsumedFrames now charges:
// probabilityAt(frame, NOT_AN_INDEX), exactly as ProximityInfoState hands it over. Any other key is
// a hard miss, because this function must never ask about one.
struct SkipSource {
    std::vector<float> perFrame;

    float operator()(const int frame, const int keyIndex) const {
        if (keyIndex != NOT_AN_INDEX) {
            return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
        }
        return perFrame[frame];
    }
};

SkipSource evenStroke(const int frames, const float costPerFrame) {
    SkipSource source;
    source.perFrame.assign(frames, costPerFrame);
    return source;
}

TEST(GestureWeightingTest, unconsumedFramesAreChargedWhatTheStrokeSaysEachOneIsWorth) {
    // The change of 2026-12-13, and the reason for it. A flat constant charged the same for every
    // abandoned frame; the stroke prices them individually, so a tail the finger raced through is
    // cheap to leave and a tail it paused on is not. Here frames 3 and 4 are the unexplained ones.
    SkipSource source;
    source.perFrame = { 9.0f, 9.0f, 9.0f, 0.25f, 0.5f };

    EXPECT_FLOAT_EQ(0.75f, terminalCostForUnconsumedFrames(source, 2, 5));
}

TEST(GestureWeightingTest, unconsumedFramesCostMoreTheMoreAreLeft) {
    // Review Focus 3, the short-word direction. The same letter placed at frame 5 of a 30-frame
    // stroke left 24 frames unexplained; at frame 5 of an 8-frame stroke it left 2.
    EXPECT_LT(terminalCostForUnconsumedFrames(evenStroke(8, 0.4f), 5, 8),
            terminalCostForUnconsumedFrames(evenStroke(30, 0.4f), 5, 30));
}

TEST(GestureWeightingTest, aWordThatEndsWithTheStrokeCostsNothingExtra) {
    EXPECT_FLOAT_EQ(0.0f, terminalCostForUnconsumedFrames(evenStroke(8, 0.4f), 7, 8));
}

TEST(GestureWeightingTest, aLetterPlacedPastTheStrokeEndIsNeverARefund) {
    // The trap in the obvious arithmetic: a frame count of (sampledInputSize - 1 - lastAligned)
    // goes negative once the last aligned frame is at or past the end, and a negative terminal cost
    // would REWARD a word for not fitting the stroke. Summing over an empty range is zero, so the
    // worst case is free and never paid -- and the source is never indexed out of its range.
    EXPECT_FLOAT_EQ(0.0f, terminalCostForUnconsumedFrames(evenStroke(8, 0.4f), 8, 8));
    EXPECT_FLOAT_EQ(0.0f, terminalCostForUnconsumedFrames(evenStroke(8, 0.4f), 40, 8));
}

TEST(GestureWeightingTest, anEmptyStrokeCostsNothingRatherThanSomethingNegative) {
    EXPECT_GE(terminalCostForUnconsumedFrames(evenStroke(0, 0.4f), 0, 0), 0.0f);
    EXPECT_GE(terminalCostForUnconsumedFrames(evenStroke(0, 0.4f), -1, 0), 0.0f);
}

TEST(GestureWeightingTest, aCharacterFurtherPastTheStrokeCostsMoreThanTheOneBeforeIt) {
    EXPECT_FLOAT_EQ(3.0f * GestureScoringParams::COST_COMPLETION_PER_CHAR,
            completionCostForCharacter(3));
    EXPECT_GT(completionCostForCharacter(3), completionCostForCharacter(1));
}

TEST(GestureWeightingTest, aWordThatNeedsNoCompletionCostsNothing) {
    // Review Focus 3, the long-word direction: the per-character charge is what stops the beam from
    // extending a word past the stroke for free.
    EXPECT_FLOAT_EQ(0.0f, completionCostForCharacter(0));
    EXPECT_FLOAT_EQ(0.0f, completionCostForCharacter(-2));
}

TEST(GestureWeightingTest, neitherCostCanReachTheUnreachableValue) {
    // Both are added to a real candidate's distance. If either could reach MAX_VALUE_FOR_WEIGHTING
    // a merely long word would be indistinguishable from an impossible one.
    const float unreachable = static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    EXPECT_LT(terminalCostForUnconsumedFrames(evenStroke(MAX_WORD_LENGTH, 12.0f), 0, MAX_WORD_LENGTH),
            unreachable);
    EXPECT_LT(completionCostForCharacter(MAX_WORD_LENGTH), unreachable);
}

} // namespace
TEST(GestureWeightingTest, runningPastTheStrokeCostsMoreThanOncePerCharacter) {
    // GestureWeighting::getCompletionCost is called once per completed character, and the count it
    // passes grows by one each time, so what a word actually pays is the triangular sum -- not the
    // product the name "cost per char" suggests. Five characters past the stroke cost three times
    // what five flat charges would. That shape is wanted (one character past is a near miss, five
    // is a different word); this test exists so nobody "simplifies" it back to a product.
    float total = 0.0f;
    for (int charsBeyondStroke = 1; charsBeyondStroke <= 5; ++charsBeyondStroke) {
        total += completionCostForCharacter(charsBeyondStroke);
    }
    EXPECT_FLOAT_EQ(15.0f * GestureScoringParams::COST_COMPLETION_PER_CHAR, total);
    EXPECT_GT(total, 5.0f * GestureScoringParams::COST_COMPLETION_PER_CHAR);
}

} // namespace latinime
