/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#ifndef LATINIME_GESTURE_SCORING_PARAMS_H
#define LATINIME_GESTURE_SCORING_PARAMS_H

#include "defines.h"

namespace latinime {

/**
 * Every tunable number the gesture policy uses, in one place.
 *
 * One file so that a sweep has one file to edit, and every value is pinned by
 * gesture_scoring_params_test.cpp so that a sweep is a decision rather than a drift. The reasoning
 * for each value lives beside its definition in the .cpp, not here.
 *
 * These are starting values, not optimised ones. AOSP's own ScoringParams carries the comment
 * "Numerically optimized parameters (currently for tap typing only). TODO: explore optimization of
 * gesture parameters" -- so upstream never tuned the gesture side either, and there is no table to
 * copy from. They will be wrong; they are meant to be defensible and in one file.
 */
class GestureScoringParams {
 public:
    // Pruning and cache size
    static const float MAX_SPATIAL_DISTANCE;
    static const int MAX_CACHE_DIC_NODE_SIZE;
    static const int MAX_CACHE_DIC_NODE_SIZE_FOR_LOW_PROBABILITY_LOCALE;
    static const float LOCALE_WEIGHT_THRESHOLD_FOR_SMALL_CACHE_SIZE;

    // Language model against spatial model
    static const float DISTANCE_WEIGHT_LANGUAGE;

    // The alignment search
    static const int ALIGNMENT_LOOKAHEAD_FRAMES;
    static const int MAX_ALIGNMENT_CANDIDATES;

    // What a word that does not fit the stroke costs
    static const float COST_COMPLETION_PER_CHAR;

    // Skipping a letter the stroke never passes near
    static const int MAX_OMISSIONS_PER_WORD;
    static const float COST_OMISSION;

    // The final score handed to the suggestion strip
    static const float FINAL_SCORE_BASE;
    static const float FINAL_SCORE_PER_INPUT;

    // Continuing into a second word. Unreachable while both space-terminal methods are false, which
    // is v1; implemented so that enabling multi-word gestures is one flag and not a new rule.
    static const int THRESHOLD_NEXT_WORD_PROBABILITY;
    static const int THRESHOLD_NEXT_WORD_PROBABILITY_FOR_CAPPED;
    static const int THRESHOLD_SHORT_WORD_LENGTH;

 private:
    DISALLOW_IMPLICIT_CONSTRUCTORS(GestureScoringParams);
};
} // namespace latinime
#endif // LATINIME_GESTURE_SCORING_PARAMS_H
