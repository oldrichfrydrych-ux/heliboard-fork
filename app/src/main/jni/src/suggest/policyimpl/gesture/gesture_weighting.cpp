/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#include "suggest/policyimpl/gesture/gesture_weighting.h"

#include "suggest/core/dicnode/dic_node.h"
#include "suggest/core/layout/proximity_info.h"
#include "suggest/core/layout/proximity_info_state.h"
#include "suggest/core/session/dic_traverse_session.h"
#include "utils/char_utils.h"

namespace latinime {

const GestureWeighting GestureWeighting::sInstance;

float GestureWeighting::getMatchedCost(const DicTraverseSession *const traverseSession,
        const DicNode *const dicNode, DicNode_InputStateG *inputStateG) const {
    const float unreachable = static_cast<float>(MAX_VALUE_FOR_WEIGHTING);
    // Pointer 0 only. MAX_POINTER_COUNT_G is 2 because that is what switches the geometric pipeline
    // on, not because two fingers are supported: one stroke, one word. For a single-pointer gesture
    // traverseSession->getInputSize() is exactly this size, since initializeProximityInfoStates
    // sums the sampled sizes over the pointers actually used.
    const ProximityInfoState *const pInfoState = traverseSession->getProximityInfoState(0);
    const int sampledInputSize = pInfoState->size();

    // Fold to a base lowercase letter before looking up the key. This single call is what makes
    // Czech work at all: the finger draws across the key marked "c", and the dictionary offers
    // "ceský", "cesky", "ceská" with their diacritics. Without the fold, every accented form in the
    // trie looks up a key that does not exist on the keyboard, gets NOT_AN_INDEX, and is dropped --
    // which would read as the decoder simply not knowing Czech words.
    const int codePoint = CharUtils::toBaseLowerCase(dicNode->getNodeCodePoint());
    const int keyIndex = traverseSession->getProximityInfo()->getKeyIndexOf(codePoint);
    const int fromFrame = dicNode->getInputIndex(0);

    // getProbability's second parameter is a KEY INDEX, whatever the header calls it: the
    // declaration in proximity_info_state.h names it charCode, and the definition names it keyIndex
    // and looks it up straight in mCharProbabilities. Passing a code point here would miss on every
    // letter and cost nothing visible.
    //
    // The NOT_AN_INDEX guard inside alignLetter is what makes that safe to say, and it is not
    // defensive programming: mCharProbabilities[frame][NOT_AN_INDEX] is a real entry -- the
    // probability of SKIPPING that frame. A letter the layout does not have would therefore come
    // back with a cheap, entirely plausible number instead of a miss. Do not route around the guard.
    // Which placement to charge, when the beam asked for more than the cheapest. mBranchIndex is
    // zero on every path that did not fan out, including all of tap typing, so this is the old
    // argmin unless suggest.cpp set it. A branch the stroke cannot offer comes back a miss rather
    // than the last placement again -- see alignLetterAt.
    const GestureAlignment::Alignment placed = GestureAlignment::alignLetterAt(
            [pInfoState](const int frame, const int key) {
                return pInfoState->getProbability(frame, key);
            },
            sampledInputSize, fromFrame, keyIndex, inputStateG->mBranchIndex);
    if (placed.frame == NOT_AN_INDEX) {
        // Leave mNeedsToUpdateInputStateG false, so the caller advances the frame index by one as
        // usual rather than jumping to a frame that was never chosen.
        return unreachable;
    }

    // mNeedsToUpdateInputStateG is the whole point of this struct: it tells
    // Weighting::addCostAndForwardInputIndex to call updateInputIndexG and JUMP the frame index to
    // what the alignment chose, instead of forwarding it by one. Without it the beam would walk the
    // stroke one frame per letter, which is the one thing a gesture decoder must not do.
    inputStateG->mNeedsToUpdateInputStateG = true;
    inputStateG->mPointerId = 0;
    // The next letter starts its search after this one, which is what keeps the placement monotonic
    // along the stroke. frame + 1 can equal sampledInputSize, and that is the correct "every frame
    // consumed" state; DicNode::isCompletion reads it that way.
    inputStateG->mInputIndex = static_cast<int16_t>(placed.frame + 1);
    // The original code point, not the folded one: this is what the word is spelled with.
    inputStateG->mPrevCodePoint = dicNode->getNodeCodePoint();
    inputStateG->mTerminalDiffCost = placed.terminalDiffCost;
    // Whether the finger lingered here, which is the only evidence a stroke carries about a
    // repeated letter -- "hello" and "helo" draw the same path, and the difference is that one
    // slows down on the l. refreshBeelineSpeedRates already computed this for every sampled frame
    // during the geometric pipeline; nothing in this fork read it until now. Passing it through
    // inputStateG is what gets it onto the node, via DicNode::updateInputIndexG, where
    // GestureScoring::getDoubleLetterDemotionDistanceCost can act on it. That prices it at zero
    // for now, on purpose: see the comment there.
    inputStateG->mDoubleLetterLevel = pInfoState->getDoubleLetterLevel(placed.frame);
    // How much stroke this letter accounted for. Only the debug dump reads it --
    // DicNodeStateInput::updateInputIndexG takes the parameter and discards it, and the copy in
    // DicNodeStateScoring is read by nothing but DUMP_WORD. Filled in honestly anyway: it costs a
    // subtraction, and a debug dump of zeros would mislead whoever turns FLAG_DBG on.
    inputStateG->mRawLength = static_cast<float>(pInfoState->getLengthCache(placed.frame)
            - pInfoState->getLengthCache(fromFrame));
    return placed.cost;
}

float GestureWeighting::getTerminalSpatialCost(const DicTraverseSession *const traverseSession,
        const DicNode *const dicNode) const {
    // Where "the word must explain the whole gesture" is enforced, and the only place it is:
    // needsToTraverseAllUserInput is false, so nothing stops the beam from calling a word finished
    // halfway along the stroke.
    //
    // ONE term, re-derived from the node, and deliberately not added to the one the alignment
    // recorded. mTerminalDiffCost on the node is terminalCostForUnconsumedFrames taken from the
    // frame the last letter landed on; getInputIndex(0) is that same frame plus one, because that
    // is what getMatchedCost stored and CT_TERMINAL forwards the index by zero. So the recorded
    // value and the re-derived one are the same sum bit for bit on every terminal reached from a
    // match, and adding them charged the unexplained tail twice.
    //
    // Not uniformly, which is what made it harmful rather than merely untidy: a terminal reached
    // after completion steps has an input index at or past the end, so its tail is empty and it
    // paid once. The doubling therefore fell on exactly the words that fit the stroke and spared
    // the ones that ran past it.
    //
    // The re-derived term alone is right in both cases, and it reads nothing that had to be
    // recorded, so a terminal reached by a path that never called getMatchedCost is priced too --
    // which is what the recorded term was there for.
    const int lastConsumedFrame = dicNode->getInputIndex(0) - 1;
    const ProximityInfoState *const pInfoState = traverseSession->getProximityInfoState(0);
    const int sampledInputSize = pInfoState->size();
    return terminalCostForUnconsumedFrames(
            [pInfoState](const int frame, const int key) {
                return pInfoState->getProbability(frame, key);
            },
            lastConsumedFrame, sampledInputSize);
}

float GestureWeighting::getCompletionCost(const DicTraverseSession *const traverseSession,
        const DicNode *const dicNode) const {
    // Typing charges a flat cost for the first completed character and a flat cost per character
    // after it. A gesture wants neither flat: the question is how far past the stroke this word
    // runs, and one character past is a near miss while five is a different word.
    //
    // Plus one, and the plus one matters: this runs BEFORE addCostAndForwardInputIndex forwards the
    // index, so at the first completed character the input index still equals the input size.
    // Without it the first character past the stroke would be free, and a word one letter too long
    // would tie with the word that fits.
    const int charsBeyondStroke =
            dicNode->getInputIndex(0) - traverseSession->getInputSize() + 1;
    return completionCostForCharacter(charsBeyondStroke);
}

float GestureWeighting::getTerminalLanguageCost(const DicTraverseSession *const,
        const DicNode *const, const float dicNodeLanguageImprobability) const {
    // Exactly what typing does, and the reason is that the improbability has already been computed:
    // DicNodeUtils::getBigramNodeImprobability does it on the way in, so bigram context -- the
    // previous word, the personal dictionary, HeliBoard's per-locale weighting -- costs nothing
    // extra to obtain here. That is most of the argument for decoding over the real .dict trie
    // rather than a private index.
    return dicNodeLanguageImprobability * GestureScoringParams::DISTANCE_WEIGHT_LANGUAGE;
}

ErrorTypeUtils::ErrorType GestureWeighting::getErrorType(const CorrectionType correctionType,
        const DicTraverseSession *const, const DicNode *const, const DicNode *const) const {
    switch (correctionType) {
        case CT_MATCH:
            // Not NOT_AN_ERROR unconditionally: a letter the stroke genuinely passed over is no
            // kind of error, and saying otherwise would raise the auto-correct threshold against
            // words the decoder is sure of.
            return ErrorTypeUtils::NOT_AN_ERROR;
        case CT_TERMINAL:
            return ErrorTypeUtils::NOT_AN_ERROR;
        case CT_COMPLETION:
            // Honest about what it is. A completed word really is partly a guess, and
            // ErrorTypeUtils::isCompletion is what increments the node's completion count.
            return ErrorTypeUtils::COMPLETION;
        case CT_OMISSION:
            // Spelled out rather than left to the default below, which returns the same value: this
            // one is now reached on purpose, and it is load-bearing twice over. It keeps a word that
            // skipped a letter out of isExactMatch and so away from the auto-correct threshold --
            // the decoder is genuinely less sure of it. And ErrorTypeUtils::isEditCorrectionError
            // accepts it, which is what increments getEditCorrectionCount and so what enforces
            // GestureOmission::isWithinBudget. Change this to NOT_AN_ERROR and the budget silently
            // becomes unlimited.
            return ErrorTypeUtils::EDIT_CORRECTION;
        default:
            // Every remaining correction type is unreachable: error correction and multi-word are
            // off in the traversal, and each of their costs here returns MAX_VALUE_FOR_WEIGHTING
            // anyway. Typing answers NOT_AN_ERROR in this branch; this says EDIT_CORRECTION for the
            // same reason the costs say maximum. If routing ever reached one of these, an error
            // type of "no error" would let it into isExactMatch and past the auto-correct
            // threshold as though the decoder were certain. EDIT_CORRECTION keeps it out of both.
            return ErrorTypeUtils::EDIT_CORRECTION;
    }
}

} // namespace latinime
