/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "suggest/policyimpl/gesture/gesture_omission.h"

#include <gtest/gtest.h>

#include <unordered_map>
#include <vector>

#include "suggest/policyimpl/gesture/gesture_alignment.h"
#include "suggest/policyimpl/gesture/gesture_scoring_params.h"

namespace latinime {
namespace {

const int KEY = 7;
const int ABSENT_KEY = 9;

// The same hand-written probability table the alignment tests use: the -log probability of a key at
// a frame, MAX_VALUE_FOR_WEIGHTING where the frame does not support it, and a skip cost on every
// frame because ProximityInfoStateUtils writes one for every sampled frame.
struct TableSource {
    std::vector<std::unordered_map<int, float>> frames;

    float operator()(const int frame, const int keyIndex) const {
        const std::unordered_map<int, float> &atFrame = frames[frame];
        const std::unordered_map<int, float>::const_iterator it = atFrame.find(keyIndex);
        return it == atFrame.end() ? static_cast<float>(MAX_VALUE_FOR_WEIGHTING) : it->second;
    }
};

TableSource strokeWithSkipCost(const int count, const float skipCost) {
    TableSource source;
    source.frames.resize(count);
    for (int frame = 0; frame < count; ++frame) {
        source.frames[frame][NOT_AN_INDEX] = skipCost;
    }
    return source;
}

// What strokeSupportsLetter is DEFINED as. Every test below that asserts a verdict also asserts
// this, because the verdict only means anything if the two agree: a disagreement would open the
// hatch on letters the alignment would have placed, and the decoder would answer with words that
// skip letters the finger actually drew.
template <typename Source>
void expectAgreesWithTheAlignment(const Source &source, const int size, const int fromFrame,
        const int keyIndex) {
    GestureAlignment::Alignment candidate[1];
    const bool alignmentFoundOne = GestureAlignment::alignLetterCandidates(
            source, size, fromFrame, keyIndex, candidate, 1) > 0;
    EXPECT_EQ(alignmentFoundOne,
            GestureOmission::strokeSupportsLetter(source, size, fromFrame, keyIndex));
}

TEST(GestureOmissionTest, aLetterTheStrokePassesOverIsSupported) {
    TableSource source = strokeWithSkipCost(3, 0.01f);
    source.frames[1][KEY] = 0.5f;
    EXPECT_TRUE(GestureOmission::strokeSupportsLetter(source, 3, 0, KEY));
    expectAgreesWithTheAlignment(source, 3, 0, KEY);
}

TEST(GestureOmissionTest, aLetterNoFrameSupportsIsNotSupported) {
    // The hatch's whole reason for existing: the finger cut the corner of this key, so no frame
    // carries probability mass for it, and without the hatch the word dies here.
    TableSource source = strokeWithSkipCost(3, 0.01f);
    source.frames[1][ABSENT_KEY] = 0.5f;
    EXPECT_FALSE(GestureOmission::strokeSupportsLetter(source, 3, 0, KEY));
    expectAgreesWithTheAlignment(source, 3, 0, KEY);
}

TEST(GestureOmissionTest, aLetterOnlySupportedBeforeTheStartIsNotSupported) {
    // The beam only ever walks forward, so a frame already consumed is not a placement. This is the
    // overshoot case the fan-out exists to reduce and the hatch exists to survive.
    TableSource source = strokeWithSkipCost(4, 0.01f);
    source.frames[0][KEY] = 0.2f;
    EXPECT_FALSE(GestureOmission::strokeSupportsLetter(source, 4, 2, KEY));
    expectAgreesWithTheAlignment(source, 4, 2, KEY);
}

TEST(GestureOmissionTest, aLetterBeyondTheLookaheadHorizonIsNotSupported) {
    // Pinned against the horizon rather than a literal, so that moving the dial moves the test with
    // it instead of leaving a stale number that still passes.
    const int beyond = GestureScoringParams::ALIGNMENT_LOOKAHEAD_FRAMES + 2;
    TableSource source = strokeWithSkipCost(beyond + 1, 0.01f);
    source.frames[beyond][KEY] = 0.2f;
    EXPECT_FALSE(GestureOmission::strokeSupportsLetter(source, beyond + 1, 0, KEY));
    expectAgreesWithTheAlignment(source, beyond + 1, 0, KEY);
}

TEST(GestureOmissionTest, aLetterThatIsNotAKeyOnThisLayoutIsNotSupported) {
    // Intended, not an accident of the guard: a letter the keyboard does not carry is one no stroke
    // could ever have drawn, so the hatch is exactly right for it. Before the hatch such a word died;
    // now it survives at the omission price. Czech accents do NOT arrive here -- isOmission folds to
    // a base key first -- so this is about the genuinely unreachable character.
    TableSource source = strokeWithSkipCost(3, 0.01f);
    source.frames[1][KEY] = 0.5f;
    EXPECT_FALSE(GestureOmission::strokeSupportsLetter(source, 3, 0, NOT_AN_INDEX));
    expectAgreesWithTheAlignment(source, 3, 0, NOT_AN_INDEX);
}

TEST(GestureOmissionTest, pastTheEndOfTheStrokeNothingIsSupported) {
    // Which is why isOmission checks isCompletion BEFORE asking this. Past the stroke every letter
    // looks skippable, so without that guard the hatch would become a second completion path at a
    // flat price, undercutting CT_COMPLETION's per-character triangular cost.
    TableSource source = strokeWithSkipCost(2, 0.01f);
    source.frames[0][KEY] = 0.2f;
    source.frames[1][KEY] = 0.2f;
    EXPECT_FALSE(GestureOmission::strokeSupportsLetter(source, 2, 2, KEY));
    expectAgreesWithTheAlignment(source, 2, 2, KEY);
}

TEST(GestureOmissionTest, theBudgetIsSpentByTheFirstSkip) {
    EXPECT_TRUE(GestureOmission::isWithinBudget(0));
    EXPECT_FALSE(GestureOmission::isWithinBudget(GestureScoringParams::MAX_OMISSIONS_PER_WORD));
    EXPECT_FALSE(GestureOmission::isWithinBudget(
            GestureScoringParams::MAX_OMISSIONS_PER_WORD + 1));
}

TEST(GestureOmissionTest, theBudgetIsOneAndTheHatchIsNotFree) {
    // Both dials pinned, because both are the defence against the flood and a wrong edit to either
    // is silent: a budget of two lets a word reach every other word sharing a prefix, and a cost
    // near zero makes skipping a letter cheaper than placing it badly.
    EXPECT_EQ(1, GestureScoringParams::MAX_OMISSIONS_PER_WORD);
    EXPECT_GT(GestureScoringParams::COST_OMISSION, 1.0f);
    // Still inside the band the phone measured for a per-letter cost, 0.1 to about 12. Above it the
    // hatch never wins and is decoration.
    EXPECT_LT(GestureScoringParams::COST_OMISSION, 12.0f);
}

} // namespace
} // namespace latinime
