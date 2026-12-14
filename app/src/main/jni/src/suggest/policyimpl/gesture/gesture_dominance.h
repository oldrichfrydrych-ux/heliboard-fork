/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#ifndef LATINIME_GESTURE_DOMINANCE_H
#define LATINIME_GESTURE_DOMINANCE_H

#include <cstring>
#include <stdint.h>

#include "defines.h"

namespace latinime {

/**
 * Which (prefix, input index) pairs are already live, and at what cost.
 *
 * The beam emits one child per placement a letter has in the stroke, so a prefix can arrive at one
 * frame by more than one route: "ab" at frame 5 comes from "a" at frame 2 with a three-frame jump
 * and from "a" at frame 3 with a two-frame one. Those are the **same state**, and nothing upstream
 * collapses them -- `copyPush` pushes unconditionally and `DicNode::compare` only orders. Left
 * alone, the live nodes for an L-letter prefix grow as K^L rather than K, and the beam spends its
 * width carrying one word at many frames instead of many words.
 *
 * So: the first node to reach a pair is kept, and a later one is kept only if it is strictly
 * cheaper. Comparing at one input index is also the only comparison the cost model leaves
 * undistorted. `DicNodeStateScoring::addDistance` divides by the input index, which was measured on
 * 2026-12-13 to be load-bearing and strongly positive, and which therefore favours a node that ran
 * further ahead -- but two nodes at the same index divide by the same number, so the bias cancels
 * exactly here and nowhere else.
 *
 * One instance lives for one `Suggest::expandCurrentDicNodes` call, which is the whole of what is
 * needed: the beam advances one **letter** per round, so every node of a given prefix is produced in
 * the same round as its twins.
 *
 * Keyed on a 64-bit hash rather than the letters themselves, because storing the letters would mean
 * MAX_WORD_LENGTH ints per slot. A collision would refuse a word that deserved to live; at 64 bits
 * and a few thousand keys per round that is around one chance in 10^14 per round, which is further
 * below the measurement's resolution than anything else in this decoder.
 */
class GestureDominance {
 public:
    // A power of two, so the probe can mask instead of divide.
    //
    // This is a budget, not a bound, and the difference matters. Insertions in one round are not
    // (beam width x K): they are (active nodes x the children of each that come back MATCH_CHAR x K),
    // and getProximityTypeG answers MATCH_CHAR for any key in the sampled search-key vector, so one
    // node routinely has several. At the committed dials a dense, wandering stroke can cross the
    // three-quarters mark partway through a round, after which admit() stops refusing for the rest of
    // it. That is deliberate and it cannot lose a word -- see admit() -- but it does mean pruning is
    // not guaranteed, only usual. Raising this to make it a bound would cost stack for a mechanism
    // measured at +0.004 top-3, which is not a trade worth making; what the threshold is, and that
    // crossing it stops pruning, is pinned by a test instead.
    static constexpr int CAPACITY = 2048;

    // The table is zeroed on first use, not here. One instance is constructed per
    // Suggest::expandCurrentDicNodes call whether or not the traversal fans out, and tap typing
    // never fans out -- it must not pay to clear a table it will not touch.
    GestureDominance() : mReady(false), mUsed(0), mRefused(0) {}

    /**
     * Whether this node should be pushed, recording it when so.
     *
     * `codePoints` and `count` are the word so far -- `DicNode::getOutputWordBuf` and
     * `getNodeCodePointCount` -- `inputIndex` is where in the stroke it has reached, and `cost` is
     * what it has accumulated. Lower cost wins; a tie goes to the node already live, since there is
     * nothing to choose between them and keeping the newcomer would only churn.
     */
    bool admit(const int *const codePoints, const int count, const int inputIndex,
            const float cost) {
        // Past three quarters full the table stops refusing rather than starts guessing. That
        // degrades to the behaviour the decoder had before dominance existed: it costs the latency
        // dominance was there to save, and it cannot lose a word.
        // A cost the stroke cannot reach is not a state. Every unreachable branch of one parent
        // arrives at the same key -- getMatchedCost leaves mNeedsToUpdateInputStateG false, so the
        // caller forwards the input index by one for all of them -- so recording the first and
        // refusing the rest would report twins the fan-out never found. The node is dropped
        // downstream either way, by the guards at suggest.cpp:231 and :262.
        if (cost >= static_cast<float>(MAX_VALUE_FOR_WEIGHTING)) {
            return true;
        }
        if (!mReady) {
            memset(mEntries, 0, sizeof(mEntries));
            mReady = true;
        }
        if (mUsed >= CAPACITY - CAPACITY / 4) {
            return true;
        }
        const uint64_t key = keyFor(codePoints, count, inputIndex);
        int slot = static_cast<int>(key & (CAPACITY - 1));
        while (mEntries[slot].key != 0) {
            if (mEntries[slot].key == key) {
                if (cost < mEntries[slot].cost) {
                    mEntries[slot].cost = cost;
                    return true;
                }
                ++mRefused;
                return false;
            }
            slot = (slot + 1) & (CAPACITY - 1);
        }
        mEntries[slot].key = key;
        mEntries[slot].cost = cost;
        ++mUsed;
        return true;
    }

    // How many nodes this refused. Nothing in the decoder reads it: the beam has no channel out, and
    // adding one would mean JNI plumbing for a number only a probe wants. It exists for that probe,
    // and the tests hold it to its meaning. What tells a working dominance from an inert one in the
    // measurement is the before/after pair at one K -- identical tables would mean it never fired.
    int refused() const {
        return mRefused;
    }

 private:
    DISALLOW_COPY_AND_ASSIGN(GestureDominance);

    struct Entry {
        uint64_t key; // zero means empty, which is why keyFor never returns zero
        float cost;
    };

    // FNV-1a over the letters, the length and the frame. The length is folded in so that a prefix
    // and the word it starts are different states: "ab" and "a" must not share a slot.
    static uint64_t keyFor(const int *const codePoints, const int count, const int inputIndex) {
        uint64_t hash = 14695981039346656037ULL;
        const int folded[2] = { count, inputIndex };
        for (int i = 0; i < count; ++i) {
            hash = mix(hash, codePoints[i]);
        }
        hash = mix(hash, folded[0]);
        hash = mix(hash, folded[1]);
        return hash == 0 ? 1 : hash;
    }

    static uint64_t mix(uint64_t hash, const int value) {
        const uint32_t bits = static_cast<uint32_t>(value);
        for (int byte = 0; byte < 4; ++byte) {
            hash ^= static_cast<uint64_t>((bits >> (byte * 8)) & 0xFF);
            hash *= 1099511628211ULL;
        }
        return hash;
    }

    Entry mEntries[CAPACITY];
    bool mReady;
    int mUsed;
    int mRefused;
};
} // namespace latinime
#endif // LATINIME_GESTURE_DOMINANCE_H
