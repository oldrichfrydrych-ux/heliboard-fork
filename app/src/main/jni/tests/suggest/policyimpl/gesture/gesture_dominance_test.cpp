/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "suggest/policyimpl/gesture/gesture_dominance.h"

#include <gtest/gtest.h>

#include "defines.h"

namespace latinime {
namespace {

// Two prefixes that differ, and one that matches the first, as the beam would hand them over:
// a code point array and the count of code points in it.
const int AB[] = { 'a', 'b' };
const int AC[] = { 'a', 'c' };

TEST(GestureDominanceTest, aFirstSightingIsAlwaysAdmitted) {
    GestureDominance dominance;

    EXPECT_TRUE(dominance.admit(AB, 2, 5, 1.5f));
    EXPECT_EQ(0, dominance.refused());
}

TEST(GestureDominanceTest, aCostlierTwinIsRefused) {
    GestureDominance dominance;
    ASSERT_TRUE(dominance.admit(AB, 2, 5, 1.5f));

    EXPECT_FALSE(dominance.admit(AB, 2, 5, 2.0f));
    EXPECT_EQ(1, dominance.refused());
}

TEST(GestureDominanceTest, anEquallyCostlyTwinIsRefused) {
    GestureDominance dominance;
    ASSERT_TRUE(dominance.admit(AB, 2, 5, 1.5f));

    // Nothing to choose between them, so the one already live stays and the copy goes.
    EXPECT_FALSE(dominance.admit(AB, 2, 5, 1.5f));
}

TEST(GestureDominanceTest, aCheaperTwinIsAdmittedAndBecomesTheOneToBeat) {
    GestureDominance dominance;
    ASSERT_TRUE(dominance.admit(AB, 2, 5, 1.5f));

    EXPECT_TRUE(dominance.admit(AB, 2, 5, 0.9f));
    // The recorded best dropped with it: what the costlier one would have beaten now loses.
    EXPECT_FALSE(dominance.admit(AB, 2, 5, 1.2f));
}

// The key is not the frame alone. Were it, every word reaching one frame would collapse into one,
// which is an accuracy bug that shows up as a quietly shorter answer list rather than a crash.
TEST(GestureDominanceTest, differentWordsAtOneFrameBothLive) {
    GestureDominance dominance;
    ASSERT_TRUE(dominance.admit(AB, 2, 5, 1.5f));

    EXPECT_TRUE(dominance.admit(AC, 2, 5, 2.0f));
}

// Nor the word alone: the whole point is to keep one word at several placements.
TEST(GestureDominanceTest, differentFramesOfOneWordBothLive) {
    GestureDominance dominance;
    ASSERT_TRUE(dominance.admit(AB, 2, 5, 1.5f));

    EXPECT_TRUE(dominance.admit(AB, 2, 6, 2.0f));
}

// A prefix of a word is not the word: "ab" and "a" must not share a slot.
TEST(GestureDominanceTest, aShorterPrefixOfTheSameLettersIsItsOwnState) {
    GestureDominance dominance;
    ASSERT_TRUE(dominance.admit(AB, 2, 5, 1.5f));

    EXPECT_TRUE(dominance.admit(AB, 1, 5, 2.0f));
}

// Past capacity the table stops refusing rather than starts guessing: a full table degrades to the
// behaviour the decoder had before dominance existed, which loses latency and never loses a word.
TEST(GestureDominanceTest, aFullTableAdmitsEverything) {
    GestureDominance dominance;
    int word[] = { 'a', 'a' };
    for (int i = 0; i < GestureDominance::CAPACITY + 8; ++i) {
        word[1] = 'a' + (i % 64);
        dominance.admit(word, 2, i, 1.0f);
    }

    // Whatever it has room for, a twin it cannot record is admitted, not dropped.
    EXPECT_TRUE(dominance.admit(AB, 2, 4242, 9.0f));
    EXPECT_TRUE(dominance.admit(AB, 2, 4242, 9.5f));
}

// A branch the stroke cannot offer comes back at MAX_VALUE_FOR_WEIGHTING, and every such branch of
// one parent lands on the same key: getMatchedCost leaves mNeedsToUpdateInputStateG false, so
// addCostAndForwardInputIndex forwards the index by one for all of them. Counting those as dominated
// duplicates would say the fan-out found twins where it found nothing at all -- and the refusal rate
// is the figure used to argue whether dominance is doing any work.
TEST(GestureDominanceTest, anUnreachableCostIsNeitherRecordedNorRefused) {
    GestureDominance dominance;
    const float unreachable = static_cast<float>(MAX_VALUE_FOR_WEIGHTING);

    EXPECT_TRUE(dominance.admit(AB, 2, 5, unreachable));
    EXPECT_TRUE(dominance.admit(AB, 2, 5, unreachable));
    EXPECT_EQ(0, dominance.refused());

    // Nor did it take the key: a real node arriving there is still a first sighting.
    EXPECT_TRUE(dominance.admit(AB, 2, 5, 1.5f));
    EXPECT_FALSE(dominance.admit(AB, 2, 5, 2.0f));
    EXPECT_EQ(1, dominance.refused());
}

// Where recording stops. This is a budget, not a bound -- see the comment on CAPACITY -- and the
// arithmetic is pinned here so that raising the capacity cannot silently move it.
TEST(GestureDominanceTest, pruningStopsOnceTheTableIsThreeQuartersFull) {
    GestureDominance dominance;
    const int threshold = GestureDominance::CAPACITY - GestureDominance::CAPACITY / 4;
    int word[] = { 'a', 'a' };
    for (int i = 0; i < threshold - 1; ++i) {
        word[1] = 'a' + (i % 64);
        ASSERT_TRUE(dominance.admit(word, 2, i, 1.0f));
    }

    // One short of the threshold it is still pruning: that last key has a costlier twin refused.
    EXPECT_FALSE(dominance.admit(word, 2, threshold - 2, 2.0f));

    // The insertion that reaches the threshold is the last one recorded; after it nothing is
    // refused, including a twin of a key the table is still holding.
    word[1] = 'z';
    ASSERT_TRUE(dominance.admit(word, 2, threshold, 1.0f));
    EXPECT_TRUE(dominance.admit(word, 2, threshold, 2.0f));
}

} // namespace
} // namespace latinime
