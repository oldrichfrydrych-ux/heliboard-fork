/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "suggest/policyimpl/gesture/gesture_alignment.h"

#include <gtest/gtest.h>

#include <unordered_map>
#include <vector>

#include "suggest/policyimpl/gesture/gesture_scoring_params.h"

namespace latinime {
namespace {

const int KEY = 7;

// A probability source over a hand-written table: the -log probability of a key at a frame, exactly
// as ProximityInfoState::getProbability hands it over, including MAX_VALUE_FOR_WEIGHTING for a key
// the frame does not support. It records which frames were asked about, so a test can prove the
// search stayed in bounds.
struct TableSource {
    std::vector<std::unordered_map<int, float>> frames;
    mutable std::vector<int> queriedFrames;

    float operator()(const int frame, const int keyIndex) const {
        queriedFrames.push_back(frame);
        const std::unordered_map<int, float> &atFrame = frames[frame];
        const std::unordered_map<int, float>::const_iterator it = atFrame.find(keyIndex);
        return it == atFrame.end() ? static_cast<float>(MAX_VALUE_FOR_WEIGHTING) : it->second;
    }
};

// Proves a lookup never happened.
struct NeverCalledSource {
    mutable bool called = false;

    float operator()(const int, const int) const {
        called = true;
        return 0.0f;
    }
};

TableSource emptyFrames(const int count) {
    TableSource source;
    source.frames.resize(count);
    return source;
}

// Production always has a skip cost for every sampled frame: ProximityInfoStateUtils writes
// mCharProbabilities[frame][NOT_AN_INDEX] for each one, and the alignment now charges it for every
// frame it steps past. A table that leaves it out is a table, not a stroke; most tests here do not
// care, but any test about what skipping or abandoning frames costs has to supply it.
TableSource strokeWithSkipCost(const int count, const float skipCost) {
    TableSource source = emptyFrames(count);
    for (int frame = 0; frame < count; ++frame) {
        source.frames[frame][NOT_AN_INDEX] = skipCost;
    }
    return source;
}

TEST(GestureAlignmentTest, picksTheCheapestFrameAtOrAfterTheStart) {
    TableSource source = emptyFrames(3);
    source.frames[0][KEY] = 0.9f;
    source.frames[1][KEY] = 0.8f;
    source.frames[2][KEY] = 0.1f;

    const GestureAlignment::Alignment result =
            GestureAlignment::alignLetter(source, 3, 0, KEY);

    EXPECT_EQ(2, result.frame);
}

TEST(GestureAlignmentTest, neverLooksBackBeforeTheStartingFrame) {
    TableSource source = emptyFrames(4);
    source.frames[0][KEY] = 0.05f; // much cheaper, and behind the start
    source.frames[3][KEY] = 0.70f;

    const GestureAlignment::Alignment result =
            GestureAlignment::alignLetter(source, 4, 2, KEY);

    EXPECT_EQ(3, result.frame);
    EXPECT_LT(0.05f, result.cost);
    for (const int frame : source.queriedFrames) {
        EXPECT_LE(2, frame);
    }
}

TEST(GestureAlignmentTest, aKeyNotOnTheLayoutIsAHardMissAndIsNeverLookedUp) {
    NeverCalledSource source;

    const GestureAlignment::Alignment result =
            GestureAlignment::alignLetter(source, 8, 0, NOT_AN_INDEX);

    EXPECT_EQ(NOT_AN_INDEX, result.frame);
    EXPECT_FALSE(source.called);
}

TEST(GestureAlignmentTest, aFrameThatSupportsNoKeyYieldsNoPlacement) {
    const TableSource source = emptyFrames(6);

    const GestureAlignment::Alignment result =
            GestureAlignment::alignLetter(source, 6, 0, KEY);

    EXPECT_EQ(NOT_AN_INDEX, result.frame);
    EXPECT_FLOAT_EQ(static_cast<float>(MAX_VALUE_FOR_WEIGHTING), result.cost);
}

TEST(GestureAlignmentTest, aSingleFrameStrokeStaysInBounds) {
    TableSource source = emptyFrames(1);
    source.frames[0][KEY] = 0.3f;

    const GestureAlignment::Alignment result =
            GestureAlignment::alignLetter(source, 1, 0, KEY);

    EXPECT_EQ(0, result.frame);
    ASSERT_FALSE(source.queriedFrames.empty());
    for (const int frame : source.queriedFrames) {
        EXPECT_EQ(0, frame);
    }
}

TEST(GestureAlignmentTest, startingPastTheEndYieldsNoPlacement) {
    NeverCalledSource source;

    const GestureAlignment::Alignment result =
            GestureAlignment::alignLetter(source, 4, 4, KEY);

    EXPECT_EQ(NOT_AN_INDEX, result.frame);
    EXPECT_FALSE(source.called);
}

TEST(GestureAlignmentTest, aNegativeStartingFrameYieldsNoPlacement) {
    NeverCalledSource source;

    const GestureAlignment::Alignment result =
            GestureAlignment::alignLetter(source, 4, -1, KEY);

    EXPECT_EQ(NOT_AN_INDEX, result.frame);
    EXPECT_FALSE(source.called);
}

TEST(GestureAlignmentTest, terminalDiffCostRisesWithFramesLeftUnconsumed) {
    TableSource shortStroke = strokeWithSkipCost(4, 0.3f);
    shortStroke.frames[2][KEY] = 0.2f;
    TableSource longStroke = strokeWithSkipCost(20, 0.3f);
    longStroke.frames[2][KEY] = 0.2f;

    const GestureAlignment::Alignment endsNearTheEnd =
            GestureAlignment::alignLetter(shortStroke, 4, 2, KEY);
    const GestureAlignment::Alignment endsLongBefore =
            GestureAlignment::alignLetter(longStroke, 20, 2, KEY);

    ASSERT_EQ(2, endsNearTheEnd.frame);
    ASSERT_EQ(2, endsLongBefore.frame);
    EXPECT_LT(endsNearTheEnd.terminalDiffCost, endsLongBefore.terminalDiffCost);
}

TEST(GestureAlignmentTest, aLetterPlacedOnTheLastFrameOwesNothingForTheStrokeEnd) {
    TableSource source = emptyFrames(5);
    source.frames[4][KEY] = 0.2f;

    const GestureAlignment::Alignment result =
            GestureAlignment::alignLetter(source, 5, 4, KEY);

    ASSERT_EQ(4, result.frame);
    EXPECT_FLOAT_EQ(0.0f, result.terminalDiffCost);
}

// The lookahead is what keeps the search linear in frames rather than quadratic, so its edge is
// behaviour and not an implementation detail: a letter further away than the lookahead cannot be
// placed at all, and the word loses rather than being priced from an arbitrary frame.
TEST(GestureAlignmentTest, aLetterBeyondTheLookaheadCannotBePlaced) {
    TableSource source = emptyFrames(40);
    const int tooFar = GestureScoringParams::ALIGNMENT_LOOKAHEAD_FRAMES + 3;
    source.frames[tooFar][KEY] = 0.1f;

    const GestureAlignment::Alignment result =
            GestureAlignment::alignLetter(source, 40, 0, KEY);

    EXPECT_EQ(NOT_AN_INDEX, result.frame);
    for (const int frame : source.queriedFrames) {
        EXPECT_GT(GestureScoringParams::ALIGNMENT_LOOKAHEAD_FRAMES, frame);
    }
}

// A frame further from the start costs more to reach, so a nearby frame wins a tie on probability.
TEST(GestureAlignmentTest, aNearerFrameWinsWhenTheProbabilitiesAreEqual) {
    TableSource source = emptyFrames(6);
    source.frames[1][KEY] = 0.4f;
    source.frames[5][KEY] = 0.4f;

    const GestureAlignment::Alignment result =
            GestureAlignment::alignLetter(source, 6, 0, KEY);

    EXPECT_EQ(1, result.frame);
}


TEST(GestureAlignmentTest, passingOverAFrameCostsWhatThePipelineChargesForSkippingIt) {
    // The stroke says what skipping a frame is worth: mCharProbabilities[frame][NOT_AN_INDEX] is
    // the -log probability that this frame belongs to no key at all, computed from the speed and
    // the straightness at that point. Frame 2 holds the letter more cheaply than frame 0, but
    // reaching it means passing over two frames the stroke says are expensive to pass over.
    TableSource source = emptyFrames(3);
    source.frames[0][KEY] = 1.0f;
    source.frames[0][NOT_AN_INDEX] = 2.0f;
    source.frames[1][NOT_AN_INDEX] = 2.0f;
    source.frames[2][KEY] = 0.5f;
    source.frames[2][NOT_AN_INDEX] = 2.0f;

    const GestureAlignment::Alignment result =
            GestureAlignment::alignLetter(source, 3, 0, KEY);

    EXPECT_EQ(0, result.frame);
    EXPECT_FLOAT_EQ(1.0f, result.cost);
}

TEST(GestureAlignmentTest, aFrameTheFingerRacedThroughIsCheapToCrossAndOneItPausedOnIsNot) {
    // Two strokes identical in every way except what the pipeline charges for skipping frame 0.
    // A flat per-frame constant cannot tell these apart; that is the reason for the change.
    TableSource raced = emptyFrames(2);
    raced.frames[0][KEY] = 1.0f;
    raced.frames[0][NOT_AN_INDEX] = 0.1f;
    raced.frames[1][KEY] = 0.5f;
    raced.frames[1][NOT_AN_INDEX] = 0.1f;

    TableSource paused = raced;
    paused.frames[0][NOT_AN_INDEX] = 5.0f;

    EXPECT_EQ(1, GestureAlignment::alignLetter(raced, 2, 0, KEY).frame);
    EXPECT_EQ(0, GestureAlignment::alignLetter(paused, 2, 0, KEY).frame);
}
} // namespace
} // namespace latinime
