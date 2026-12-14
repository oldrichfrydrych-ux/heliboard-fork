/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#ifndef LATINIME_GESTURE_WEIGHTING_H
#define LATINIME_GESTURE_WEIGHTING_H

#include "defines.h"
#include "suggest/core/dictionary/error_type_utils.h"
#include "suggest/core/policy/weighting.h"
#include "suggest/policyimpl/gesture/gesture_alignment.h"
#include "suggest/policyimpl/gesture/gesture_scoring_params.h"

namespace latinime {

class DicNode;
class DicTraverseSession;
struct DicNode_InputStateG;
class MultiBigramMap;

/**
 * What ONE letter beyond the stroke costs, given how far past the end it is.
 *
 * The companion to terminalCostForUnconsumedFrames in gesture_alignment.h, and between them they are
 * the whole answer to "does this word explain this gesture". One charges a word for stopping early,
 * this one charges it for running long. With needsToTraverseAllUserInput false nothing else prices
 * either direction, so without both the beam has no reason to prefer a word that fits.
 *
 * **This is a per-character charge, not a word total, and the two are not proportional.** The beam
 * calls getCompletionCost once per completed character and the count it passes grows by one each
 * time, so a word k characters too long pays the triangular sum, COST_COMPLETION_PER_CHAR * k(k+1)/2
 * -- three times the flat product at k = 5. That is the shape worth having: one character past the
 * stroke is a near miss, five is a different word. The name says "for character" so that nobody
 * reads a total here and folds the loop into a multiplication.
 *
 * The constant itself is weak: at 0.02 it is two orders of magnitude below the per-letter costs it
 * competes with, which the device measured between 0.1 and 12. What actually keeps an over-extended
 * word out of the beam today is DicNode::compare promoting exact matches over completions, not this
 * number. Raising it is a tuning decision and tuning belongs to a sweep on a held-out split, not to
 * a review of the set the A/B already ran on.
 *
 * Clamped at zero for the same reason as its companion: a word needing no completion must cost
 * nothing extra, never less than nothing.
 */
inline float completionCostForCharacter(const int charsBeyondStroke) {
    if (charsBeyondStroke <= 0) {
        return 0.0f;
    }
    return static_cast<float>(charsBeyondStroke) * GestureScoringParams::COST_COMPLETION_PER_CHAR;
}

/**
 * What each step of the beam costs.
 *
 * One letter at a time, priced by where the finger was. getMatchedCost is the whole model: it folds
 * the letter to a base key, asks the alignment search which frame of the stroke best supports it,
 * and charges the per-frame probability plus whatever frames had to be skipped to get there. Every
 * other cost here is either a terminal adjustment or a refusal.
 *
 * The refusals are MAX_VALUE_FOR_WEIGHTING rather than zero, and that is deliberate. All of them are
 * unreachable while error correction and multi-word are off, so a zero would be equally correct
 * today -- and if routing ever changed, a zero would make the wrong answer the cheapest one, while
 * the maximum makes it a word that simply never wins. A mistake that shows up as nothing happening
 * is much easier to find than one that shows up as a plausible wrong word.
 *
 * The overrides are `protected` because that is where `Weighting` declares them.
 * `Weighting::addCostAndForwardInputIndex` is a static member of the base, so it reaches them
 * through a base pointer.
 */
class GestureWeighting : public Weighting {
 public:
    static const GestureWeighting *getInstance() { return &sInstance; }

 protected:
    GestureWeighting() {}
    virtual ~GestureWeighting() {}

    float getTerminalSpatialCost(const DicTraverseSession *const traverseSession,
            const DicNode *const dicNode) const;

    float getMatchedCost(const DicTraverseSession *const traverseSession,
            const DicNode *const dicNode, DicNode_InputStateG *inputStateG) const;

    float getCompletionCost(const DicTraverseSession *const traverseSession,
            const DicNode *const dicNode) const;

    float getTerminalLanguageCost(const DicTraverseSession *const traverseSession,
            const DicNode *const dicNode, float dicNodeLanguageImprobability) const;

    // True, and the spike's stub had this wrong. addDistance DIVIDES the compound distance by the
    // input index when this is on; it does not charge anything. Left off, the distance is a running
    // sum, so a longer word accumulates more of it and the shortest candidate wins every decode --
    // which matters far more here than for taps, because gesture candidates differ in length far
    // more than tap candidates do.
    bool needsToNormalizeCompoundDistance() const {
        return true;
    }

    // There is no proximity-character notion in the gesture model: a key either had probability
    // mass at some frame or it did not.
    bool isProximityDicNode(const DicTraverseSession *const, const DicNode *const) const {
        return false;
    }

    // A gesture match is not a correction, and this must not say otherwise: the error type feeds
    // the auto-correct threshold, so counting a matched letter as an edit would make the decoder
    // look unsure of words it is certain about.
    ErrorTypeUtils::ErrorType getErrorType(const CorrectionType correctionType,
            const DicTraverseSession *const traverseSession, const DicNode *const parentDicNode,
            const DicNode *const dicNode) const;

    // What skipping a letter the stroke never passes near costs. Reachable -- the one correction
    // this policy does make -- through GestureTraversal::isOmission rather than through
    // allowsErrorCorrections; gesture_omission.h holds the argument for both the hatch and its gate.
    //
    // A flat constant, and it has to be: this signature carries no session, so there is no stroke
    // here to price the skip against. That is a real limit rather than a simplification -- skipping
    // the letter under a frame the finger paused on is worse evidence than skipping one it raced
    // through, and nothing here can tell those apart. Pricing it properly would mean reaching the
    // per-frame skip probability the alignment already reads, through a signature change upstream.
    float getOmissionCost(const DicNode *const, const DicNode *const) const {
        return GestureScoringParams::COST_OMISSION;
    }

    // Everything below is unreachable with error correction and multi-word off. Parameters are
    // unnamed because these genuinely ignore them.

    float getTranspositionCost(const DicTraverseSession *const, const DicNode *const,
            const DicNode *const) const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    float getInsertionCost(const DicTraverseSession *const, const DicNode *const,
            const DicNode *const) const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    float getSpaceOmissionCost(const DicTraverseSession *const, const DicNode *const,
            DicNode_InputStateG *const) const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    float getNewWordBigramLanguageCost(const DicTraverseSession *const, const DicNode *const,
            MultiBigramMap *const) const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    float getTerminalInsertionCost(const DicTraverseSession *const, const DicNode *const) const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    float getAdditionalProximityCost() const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    float getSubstitutionCost() const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

    float getSpaceSubstitutionCost(const DicTraverseSession *const, const DicNode *const) const {
        return static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    }

 private:
    DISALLOW_COPY_AND_ASSIGN(GestureWeighting);
    static const GestureWeighting sInstance;
};
} // namespace latinime
#endif // LATINIME_GESTURE_WEIGHTING_H
