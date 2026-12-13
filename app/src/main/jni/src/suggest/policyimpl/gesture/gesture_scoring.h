/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#ifndef LATINIME_GESTURE_SCORING_H
#define LATINIME_GESTURE_SCORING_H

#include "defines.h"
// Before scoring.h, and it has to be: scoring.h names ErrorTypeUtils::ErrorType in
// calculateFinalScore's signature without including it, so it only compiles for an includer that
// pulled this in first. typing_scoring.h gets away with it by including typing_weighting.h, which
// does. Dropping this line gives three errors that all point at scoring.h.
#include "suggest/core/dictionary/error_type_utils.h"
#include "suggest/core/policy/scoring.h"
#include "suggest/policyimpl/gesture/gesture_scoring_params.h"

namespace latinime {

class DicNode;
class DicTraverseSession;
class SuggestionResults;

/**
 * How much the language model counts against the spatial model.
 *
 * One line, and the single biggest lever on cross-language ranking. Three things make it that:
 * DictionaryFacilitatorImpl passes NOT_A_WEIGHT_OF_LANG_MODEL_VS_SPATIAL_MODEL (-1) on every call,
 * so this always runs rather than deferring to something the Kotlin side chose; the value scales
 * language cost against spatial cost inside every candidate's compound distance; and the native
 * side writes it back into a FloatArray SHARED across locale groups, so on a bilingual layout
 * whichever group finishes first sets it for the other.
 *
 * 1.0f is what TypingScoring returns -- equal weight, no adjustment. It is a constant and not an
 * adjustment because the interface hands in no weight to adjust: an earlier draft of the design
 * said "the passed-through weight, unadjusted", which was wrong twice over.
 */
inline float langModelVsSpatialModelWeight() {
    return 1.0f;
}

/**
 * What must be added to a raw compound distance to turn it into the normalised one.
 *
 * The beam and the suggestion strip were ranking candidates by two different numbers, and this is
 * the seam where they are made to agree.
 *
 * DicNodeStateScoring keeps both: mSpatialDistance + mLanguageDistance is the running sum, and
 * mNormalizedCompoundDistance is that sum divided by the frames the candidate has consumed.
 * GestureWeighting::needsToNormalizeCompoundDistance is true, so the beam ranks and prunes by the
 * normalised one -- DicNode::compare reads it, and so does every DicNodePriorityQueue including the
 * terminal queue. Without that, the shortest candidate wins every search.
 *
 * SuggestionsOutputUtils then hands the scoring policy getCompoundDistance(weight), which is the
 * RAW sum; the normalised field is never passed. So the strip was ordering by a number the beam had
 * deliberately rejected, and raw always favours the shorter word: a three-letter candidate stopping
 * at frame 5 beats a five-letter candidate explaining ten frames on raw distance while losing to it
 * on normalised. The beam kept the longer word and the strip put the shorter one first, which is
 * also the one that gets auto-committed. That is the shortest-candidate-wins failure normalisation
 * exists to prevent, reintroduced at the output stage.
 *
 * The fix has to ride on the terminal node, because calculateFinalScore never sees one -- its
 * signature is floats, an int and bools. getDoubleLetterDemotionDistanceCost does see it, and
 * upstream adds whatever it returns straight onto the compound distance before scoring, so it is
 * already a per-terminal distance adjustment. Returning the difference between the two fields there
 * makes the value that reaches gestureFinalScore the normalised distance exactly, with no formula
 * duplicated from DicNodeStateScoring and nothing upstream changed.
 */
inline float normalisationCorrection(const float rawCompoundDistance,
        const float normalisedCompoundDistance) {
    return normalisedCompoundDistance - rawCompoundDistance;
}

/**
 * What a surviving candidate is worth to the suggestion strip.
 *
 * Typing's shape -- a base score less the distance as a fraction of the worst plausible distance,
 * scaled to the strip's integer range -- with one deliberate difference, and it is the difference
 * that matters.
 *
 * **The input size is accepted and not used.** Typing's denominator grows with it:
 * DISTANCE_WEIGHT_LANGUAGE + inputSize * MAX_OUTPUT_SCORE_PER_INPUT, which is how typing turns a
 * running sum of per-letter costs into something comparable between a three-letter word and a
 * ten-letter one. Typing can do that because TypingWeighting::needsToNormalizeCompoundDistance is
 * false, so what arrives there really is a raw sum, and inputSize is the right divisor for it.
 *
 * Ours is normalised before it arrives, by normalisationCorrection above, and per candidate rather
 * than per decode -- divided by the frames that candidate consumed, which is the quantity the beam
 * used. inputSize is a property of the stroke, identical for every candidate in the decode, so
 * dividing by it again would not reorder anything within a decode; it would only make the same
 * candidate score differently on a short stroke and a long one.
 *
 * That is not merely untidy. The two locale groups of a bilingual layout are separate beams merged
 * by score, so an input-size artefact in here reorders Czech against English rather than reordering
 * words within either. Hence a constant denominator, and a test that pins the two sizes as exactly
 * equal rather than close.
 *
 * The promotions typing applies -- exact match, perfect match, force commit -- are all absent, and
 * the parameters they would read are unnamed below. Every gesture candidate carries the same error
 * type, because GestureWeighting::getErrorType answers NOT_AN_ERROR for every matched letter, so
 * each promotion would add the SAME constant to every candidate in the beam. That cannot reorder
 * anything within a gesture decode; all it does is move gesture results as a block against the
 * other sources Suggest.kt mixes into the strip. Whether they should be moved, and by how much, is
 * a measurement, not a guess -- and the scale is already matched to typing's through
 * FINAL_SCORE_BASE and DISTANCE_WEIGHT_LANGUAGE.
 *
 * One promotion is NOT the same constant for every candidate and still does not reach here:
 * DicNode::compare keeps a non-completed word strictly ahead of a completed one in every queue, so
 * the beam protects against over-extended completions in a way the output score does not. Pricing
 * that properly is completionCostForCharacter's job, and that constant is known weak; see its
 * comment.
 */
inline int gestureFinalScore(const float compoundDistance, const int /* inputSize */) {
    const float maxDistance = GestureScoringParams::DISTANCE_WEIGHT_LANGUAGE
            + GestureScoringParams::FINAL_SCORE_PER_INPUT;
    const float score = GestureScoringParams::FINAL_SCORE_BASE - compoundDistance / maxDistance;
    return static_cast<int>(score * SUGGEST_INTERFACE_OUTPUT_SCALE);
}

/**
 * What the beam's survivors are worth to the suggestion strip.
 *
 * Four of the six methods are one line each. getMostProbableString is the interesting one, and what
 * it does is nothing -- see the comment on it in gesture_scoring.cpp, which is also where the proof
 * that the policy ran at all comes from.
 */
class GestureScoring : public Scoring {
 public:
    static const GestureScoring *getInstance() { return &sInstance; }

    GestureScoring() {}
    virtual ~GestureScoring() {}

    // The error type, the force-commit flag, the exact-match flag and the zero-probability flag are
    // all deliberately unused; see gestureFinalScore above for why.
    int calculateFinalScore(const float compoundDistance, const int inputSize,
            const ErrorTypeUtils::ErrorType, const bool, const bool, const bool) const {
        return gestureFinalScore(compoundDistance, inputSize);
    }

    // Writes nothing, and says so to the device log. Out of line in gesture_scoring.cpp because the
    // log line needs <android/log.h>, which has no business in a header the unit tests include.
    void getMostProbableString(const DicTraverseSession *const traverseSession,
            const float weightOfLangModelVsSpatialModel,
            SuggestionResults *const outSuggestionResults) const;

    float getAdjustedWeightOfLangModelVsSpatialModel(DicTraverseSession *const, DicNode *const,
            const int) const {
        return langModelVsSpatialModelWeight();
    }

    float getDoubleLetterDemotionDistanceCost(const DicNode *const terminalDicNode) const;

    // Multi-word is off in the traversal, so there is no multi-word suggestion to auto-correct to.
    bool autoCorrectsToMultiWordSuggestionIfTop() const {
        return false;
    }

    // There is no typed word in a gesture. Typing compares the candidate against what the finger
    // literally hit key by key; a stroke has no such sequence, which is the whole reason this
    // decoder exists.
    bool sameAsTyped(const DicTraverseSession *const, const DicNode *const) const {
        return false;
    }

 private:
    DISALLOW_COPY_AND_ASSIGN(GestureScoring);
    static const GestureScoring sInstance;
};
} // namespace latinime
#endif // LATINIME_GESTURE_SCORING_H
