/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "suggest/policyimpl/gesture/gesture_traversal.h"

#include <gtest/gtest.h>

#include "defines.h"
#include "suggest/policyimpl/gesture/gesture_alignment.h"
#include "suggest/policyimpl/gesture/gesture_scoring_params.h"

namespace latinime {
namespace {

// Only the dials can be reached from the host: constructing a GestureTraversal would mean linking
// most of the native decoder. The rest --
// getProximityType, shouldNodeLevelCache, isGoodToTraverseNextWord -- need a live session and a
// DicNode, so they are checked on the device in Task 8. What is here is the switch, the bounds and
// the dials: the values a wrong edit would silently change.

TEST(GestureTraversalTest, asksForTwoPointersWhichIsWhatTurnsTheGeometricPipelineOn) {
    // The single most load-bearing value in the policy. initializeProximityInfoStates passes
    // isGeometric = (maxPointerCount == MAX_POINTER_COUNT_G) -- an equality, not a threshold -- and
    // isGeometric is what computes per-frame key probabilities at all. Drop this to 1 and the
    // decoder silently becomes a tap decoder being fed gesture coordinates.
    EXPECT_EQ(MAX_POINTER_COUNT_G, GestureTraversalDials::maxPointerCount());
    EXPECT_GT(GestureTraversalDials::maxPointerCount(), 1);
}

TEST(GestureTraversalTest, doesNotRequireEveryFrameToBeConsumed) {
    // Typing returns true here, which forbids a terminal before every input point is consumed. A
    // gesture's last letter lands near the end of the stroke, not on its final frame, so true
    // would reject almost every correct word. The unconsumed tail is priced instead.
    EXPECT_FALSE(GestureTraversalDials::needsToTraverseAllUserInput());
}

TEST(GestureTraversalTest, keepsEighteenTerminals) {
    EXPECT_EQ(MAX_RESULTS, GestureTraversalDials::terminalCacheSize());
    // The strip shows three; the surplus is what lets scoring reorder rather than truncate.
    EXPECT_GT(GestureTraversalDials::terminalCacheSize(), 3);
}

TEST(GestureTraversalTest, spatialDistanceComesFromTheGestureParams) {
    EXPECT_FLOAT_EQ(GestureScoringParams::MAX_SPATIAL_DISTANCE,
            GestureTraversalDials::maxSpatialDistance());
}

TEST(GestureTraversalTest, cacheSizeComesFromTheGestureParams) {
    EXPECT_EQ(GestureScoringParams::MAX_CACHE_DIC_NODE_SIZE,
            GestureTraversalDials::maxCacheSize(20, 1.0f));
}

TEST(GestureTraversalTest, aLowLocaleWeightShrinksTheCache) {
    const int full = GestureTraversalDials::maxCacheSize(20, 1.0f);
    const int reduced = GestureTraversalDials::maxCacheSize(20, 0.1f);
    EXPECT_LT(reduced, full);
}

TEST(GestureTraversalTest, aSinglePointGetsTheSmallCacheWhateverTheLocaleWeight) {
    // A tap routed here has one sampled frame and nothing to expand into; the large cache would be
    // allocated and thrown away. Review Focus 1's cheap half.
    EXPECT_EQ(GestureScoringParams::MAX_CACHE_DIC_NODE_SIZE_FOR_LOW_PROBABILITY_LOCALE,
            GestureTraversalDials::maxCacheSize(1, 1.0f));
}

TEST(GestureTraversalTest, everyCacheSizeIsBigEnoughToPushOntoSafely) {
    // Not a style check. DicNodePriorityQueue::copyPush falls through to betterThanWorstDicNode
    // once the queue is full, and that calls top() on the underlying std::priority_queue -- which
    // is undefined behaviour when the queue can never hold anything. A max size of zero here is a
    // crash, not a slow decoder.
    EXPECT_GT(GestureTraversalDials::maxCacheSize(1, 1.0f), 0);
    EXPECT_GT(GestureTraversalDials::maxCacheSize(20, 0.1f), 0);
    EXPECT_GT(GestureTraversalDials::maxCacheSize(20, 1.0f), 0);
    EXPECT_GT(GestureTraversalDials::terminalCacheSize(), 0);
}

// The multi-word thresholds. isGoodToTraverseNextWord is unreachable while both space-terminal
// methods are false, but the spec wants it implemented so enabling multi-word is one flag rather
// than a new rule. These pin the values it reads.

TEST(GestureTraversalTest, theNextWordThresholdIsHigherForAShortCappedWord) {
    // A short capitalised word is usually a proper noun the user meant to stop at, not the start of
    // a phrase, so continuing past it has to clear a higher bar.
    EXPECT_GT(GestureScoringParams::THRESHOLD_NEXT_WORD_PROBABILITY_FOR_CAPPED,
            GestureScoringParams::THRESHOLD_NEXT_WORD_PROBABILITY);
}

TEST(GestureTraversalTest, theNextWordThresholdsAreUsableProbabilities) {
    EXPECT_GT(GestureScoringParams::THRESHOLD_NEXT_WORD_PROBABILITY, 0);
    EXPECT_LE(GestureScoringParams::THRESHOLD_NEXT_WORD_PROBABILITY_FOR_CAPPED, MAX_PROBABILITY);
}

TEST(GestureTraversalTest, aShortWordIsShorterThanTypicalSwipedWords) {
    EXPECT_GT(GestureScoringParams::THRESHOLD_SHORT_WORD_LENGTH, 1);
    EXPECT_LT(GestureScoringParams::THRESHOLD_SHORT_WORD_LENGTH, MAX_WORD_LENGTH);
}

// How many children one matched letter may produce. The beam reads this through
// Traversal::getMatchBranchCount, whose default is 1, so this dial is the whole of what makes a
// gesture letter able to sit at more than one frame.
TEST(GestureTraversalTest, theMatchBranchCountIsTheCandidateDial) {
    EXPECT_EQ(GestureScoringParams::MAX_ALIGNMENT_CANDIDATES,
            GestureTraversalDials::matchBranchCount());
}

// A dial above the alignment's own ceiling would have the beam ask for branches that can only come
// back misses: the fan-out would widen and offer nothing, paying for copies that are thrown away.
// Below one it would stop matching letters at all.
TEST(GestureTraversalTest, theMatchBranchCountStaysInsideTheAlignmentCeiling) {
    EXPECT_LE(1, GestureTraversalDials::matchBranchCount());
    EXPECT_GE(GestureAlignment::MAX_CANDIDATES, GestureTraversalDials::matchBranchCount());
}

} // namespace
} // namespace latinime
