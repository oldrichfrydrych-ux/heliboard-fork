/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "suggest/policyimpl/gesture/gesture_scoring.h"

#include <gtest/gtest.h>

#include "defines.h"
#include "suggest/policyimpl/gesture/gesture_scoring_params.h"

namespace latinime {
namespace {

TEST(GestureScoringTest, aCloserMatchScoresHigher) {
    EXPECT_GT(gestureFinalScore(1.0f, 8), gestureFinalScore(4.0f, 8));
}

TEST(GestureScoringTest, scoresAreComparableAcrossBeamsOfDifferentInputSizes) {
    // Not a tolerance -- exactly equal, and that is the point. The two locale groups of a bilingual
    // layout are separate beams merged by score, so any input-size term in here would reorder
    // languages against each other rather than reorder words within a language.
    //
    // This is also the regression pin for the one place the design spec contradicts itself. It asks
    // for typing's shape, whose denominator grows with inputSize -- but it also asks for
    // needsToNormalizeCompoundDistance true, which means the distance arriving here has ALREADY
    // been divided by the input index. Copying typing literally would normalise twice, and a short
    // stroke and a long one would score the same candidate quite differently.
    EXPECT_EQ(gestureFinalScore(1.0f, 6), gestureFinalScore(1.0f, 24));
    EXPECT_EQ(gestureFinalScore(0.25f, 2), gestureFinalScore(0.25f, 40));
}

TEST(GestureScoringTest, langModelWeightMatchesTapTyping) {
    // The single biggest lever on cross-language ranking, and it is a constant rather than an
    // adjustment: the interface passes no weight in to adjust.
    EXPECT_FLOAT_EQ(1.0f, langModelVsSpatialModelWeight());
}

TEST(GestureScoringTest, aPerfectFitScoresAtTheBase) {
    EXPECT_EQ(static_cast<int>(GestureScoringParams::FINAL_SCORE_BASE
                    * SUGGEST_INTERFACE_OUTPUT_SCALE),
            gestureFinalScore(0.0f, 8));
}

TEST(GestureScoringTest, aHopelessCandidateScoresBelowAPlausibleOne) {
    // The beam can hand over a candidate whose distance is the unreachable value. It must come out
    // ranked last rather than wrapping around into a large positive score.
    const int hopeless = gestureFinalScore(static_cast<float>(MAX_VALUE_FOR_WEIGHTING), 8);
    EXPECT_LT(hopeless, gestureFinalScore(10.0f, 8));
    EXPECT_LT(hopeless, 0);
}

TEST(GestureScoringTest, theScoreFallsSteadilyWithDistance) {
    // Monotonic across the whole plausible range, not just at two points: a gap in the middle would
    // show up as candidates that tie when they should not.
    int previous = gestureFinalScore(0.0f, 10);
    for (int step = 1; step <= 20; ++step) {
        const int current = gestureFinalScore(static_cast<float>(step) * 0.1f, 10);
        EXPECT_LT(current, previous) << "at step " << step;
        previous = current;
    }
}

} // namespace
TEST(GestureScoringTest, theCorrectionTurnsARawDistanceIntoTheNormalisedOne) {
    const float raw = 7.5f;
    const float normalised = 1.5f;
    EXPECT_FLOAT_EQ(normalised, raw + normalisationCorrection(raw, normalised));
}

TEST(GestureScoringTest, theStripRanksTwoCandidatesTheWayTheBeamRankedThem) {
    // The beam keeps whichever candidate has the smaller NORMALISED distance: DicNode::compare
    // reads mNormalizedCompoundDistance, which DicNodeStateScoring divides by the frames the node
    // has consumed. SuggestionsOutputUtils then hands the scoring policy the RAW sum instead, and
    // raw always favours the shorter word -- so without a correction the strip reverses the beam
    // on exactly the comparison gestures turn on, and the word the beam rejected is the one that
    // gets auto-committed.
    //
    // Numbers in the measured per-letter range (0.1 to 12): three letters stopping at frame 5
    // against five letters explaining ten frames.
    const float shortRaw = 6.6f;
    const float shortNormalised = shortRaw / 5.0f;
    const float longRaw = 11.0f;
    const float longNormalised = longRaw / 10.0f;
    ASSERT_LT(longNormalised, shortNormalised) << "the beam prefers the longer candidate";
    ASSERT_LT(shortRaw, longRaw) << "and raw distance alone would prefer the shorter one";

    const int shortScore = gestureFinalScore(
            shortRaw + normalisationCorrection(shortRaw, shortNormalised), 11);
    const int longScore = gestureFinalScore(
            longRaw + normalisationCorrection(longRaw, longNormalised), 11);
    EXPECT_GT(longScore, shortScore);
}

} // namespace latinime
