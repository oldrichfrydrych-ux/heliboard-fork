/*
 * Copyright (C) 2026 The Tactus keyboard contributors
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */

#ifndef LATINIME_GESTURE_SUGGEST_POLICY_H
#define LATINIME_GESTURE_SUGGEST_POLICY_H

#include "defines.h"
#include "suggest/core/policy/suggest_policy.h"
#include "suggest/policyimpl/gesture/gesture_scoring.h"
#include "suggest/policyimpl/gesture/gesture_traversal.h"
#include "suggest/policyimpl/gesture/gesture_weighting.h"

namespace latinime {

class Scoring;
class Traversal;
class Weighting;

/**
 * This fork's own gesture policy: the triple `Suggest` asks for when the input is a batch.
 *
 * Mirrors `TypingSuggestPolicy`, which is the only working example of the shape. The instance is a
 * function-local static rather than a static data member, so no .cpp is needed for one line; it is
 * constructed once, thread-safely, and the policy is stateless anyway.
 */
class GestureSuggestPolicy : public SuggestPolicy {
 public:
    static const GestureSuggestPolicy *getInstance() {
        static const GestureSuggestPolicy sInstance;
        return &sInstance;
    }

    GestureSuggestPolicy() {}
    virtual ~GestureSuggestPolicy() {}

    AK_FORCE_INLINE const Traversal *getTraversal() const {
        return GestureTraversal::getInstance();
    }

    AK_FORCE_INLINE const Scoring *getScoring() const {
        return GestureScoring::getInstance();
    }

    AK_FORCE_INLINE const Weighting *getWeighting() const {
        return GestureWeighting::getInstance();
    }

 private:
    DISALLOW_COPY_AND_ASSIGN(GestureSuggestPolicy);
};
} // namespace latinime
#endif // LATINIME_GESTURE_SUGGEST_POLICY_H
