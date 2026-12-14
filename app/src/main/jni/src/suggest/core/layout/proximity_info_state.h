/*
 * Copyright (C) 2012 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

#ifndef LATINIME_PROXIMITY_INFO_STATE_H
#define LATINIME_PROXIMITY_INFO_STATE_H

#include <cstring> // for memset()
#include <unordered_map>
#include <vector>

#include "defines.h"
#include "suggest/core/layout/proximity_info_params.h"
#include "suggest/core/layout/proximity_info_state_utils.h"

namespace latinime {

class ProximityInfo;

class ProximityInfoState {
 public:
    /////////////////////////////////////////
    // Defined in proximity_info_state.cpp //
    /////////////////////////////////////////
    void initInputParams(const int pointerId, const float maxPointToKeyLength,
            const ProximityInfo *proximityInfo, const int *const inputCodes,
            const int inputSize, const int *xCoordinates, const int *yCoordinates,
            const int *const times, const int *const pointerIds, const bool isGeometric,
            const std::vector<int> *locale);

    /////////////////////////////////////////
    // Defined here                        //
    /////////////////////////////////////////
    AK_FORCE_INLINE ProximityInfoState()
            : mProximityInfo(nullptr), mMaxPointToKeyLength(0.0f), mAverageSpeed(0.0f),
              mHasTouchPositionCorrectionData(false), mMostCommonKeyWidthSquare(0),
              mKeyCount(0), mCellHeight(0), mCellWidth(0), mGridHeight(0), mGridWidth(0),
              mIsContinuousSuggestionPossible(false), mHasBeenUpdatedByGeometricInput(false),
              mSampledInputXs(), mSampledInputYs(), mSampledTimes(), mSampledInputIndice(),
              mSampledLengthCache(), mBeelineSpeedPercentiles(),
              mSampledNormalizedSquaredLengthCache(), mSpeedRates(), mDirections(),
              mCharProbabilities(), mCharProbabilityGrid(), mCharProbabilityGridStride(0),
              mSampledSearchKeySets(), mSampledSearchKeyVectors(),
              mTouchPositionCorrectionEnabled(false), mSampledInputSize(0),
              mMostProbableStringProbability(0.0f) {
        memset(mInputProximities, 0, sizeof(mInputProximities));
        memset(mPrimaryInputWord, 0, sizeof(mPrimaryInputWord));
        memset(mMostProbableString, 0, sizeof(mMostProbableString));
    }

    // Non virtual inline destructor -- never inherit this class
    AK_FORCE_INLINE ~ProximityInfoState() {}

    inline int getPrimaryCodePointAt(const int index) const {
        return getProximityCodePointsAt(index)[0];
    }

    int getPrimaryOriginalCodePointAt(const int index) const;

    inline bool sameAsTyped(const int *word, int length) const {
        if (length != mSampledInputSize) {
            return false;
        }
        const int *inputProximities = mInputProximities;
        while (length--) {
            if (*inputProximities != *word) {
                return false;
            }
            inputProximities += MAX_PROXIMITY_CHARS_SIZE;
            word++;
        }
        return true;
    }

    AK_FORCE_INLINE bool existsCodePointInProximityAt(const int index, const int c) const {
        const int *codePoints = getProximityCodePointsAt(index);
        int i = 0;
        while (codePoints[i] > 0 && i < MAX_PROXIMITY_CHARS_SIZE) {
            if (codePoints[i++] == c) {
                return true;
            }
        }
        return false;
    }

    AK_FORCE_INLINE bool existsAdjacentProximityChars(const int index) const {
        if (index < 0 || index >= mSampledInputSize) return false;
        const int currentCodePoint = getPrimaryCodePointAt(index);
        const int leftIndex = index - 1;
        if (leftIndex >= 0 && existsCodePointInProximityAt(leftIndex, currentCodePoint)) {
            return true;
        }
        const int rightIndex = index + 1;
        if (rightIndex < mSampledInputSize
                && existsCodePointInProximityAt(rightIndex, currentCodePoint)) {
            return true;
        }
        return false;
    }

    inline bool touchPositionCorrectionEnabled() const {
        return mTouchPositionCorrectionEnabled;
    }

    bool isUsed() const {
        return mSampledInputSize > 0;
    }

    int size() const {
        return mSampledInputSize;
    }

    int getInputX(const int index) const {
        return mSampledInputXs[index];
    }

    int getInputY(const int index) const {
        return mSampledInputYs[index];
    }

    int getInputIndexOfSampledPoint(const int sampledIndex) const {
        return mSampledInputIndice[sampledIndex];
    }

    bool hasSpaceProximity(const int index) const;

    int getLengthCache(const int index) const {
        return mSampledLengthCache[index];
    }

    bool isContinuousSuggestionPossible() const {
        return mIsContinuousSuggestionPossible;
    }

    // TODO: Rename s/Length/NormalizedSquaredLength/
    float getPointToKeyByIdLength(const int inputIndex, const int keyId) const;
    // TODO: Rename s/Length/NormalizedSquaredLength/
    float getPointToKeyLength(const int inputIndex, const int codePoint) const;

    ProximityType getProximityType(const int index, const int codePoint,
            const bool checkProximityChars, int *proximityIndex = 0) const;

    ProximityType getProximityTypeG(const int index, const int codePoint) const;

    float getSpeedRate(const int index) const {
        return mSpeedRates[index];
    }

    AK_FORCE_INLINE int getBeelineSpeedPercentile(const int id) const {
        return mBeelineSpeedPercentiles[id];
    }

    AK_FORCE_INLINE DoubleLetterLevel getDoubleLetterLevel(const int id) const {
        const int beelineSpeedRate = getBeelineSpeedPercentile(id);
        if (beelineSpeedRate == 0) {
            return A_STRONG_DOUBLE_LETTER;
        } else if (beelineSpeedRate
                < ProximityInfoParams::MIN_DOUBLE_LETTER_BEELINE_SPEED_PERCENTILE) {
            return A_DOUBLE_LETTER;
        } else {
            return NOT_A_DOUBLE_LETTER;
        }
    }

    float getDirection(const int index) const {
        return mDirections[index];
    }
    // get xy direction
    float getDirection(const int x, const int y) const;

    float getMostProbableString(int *const codePointBuf) const;

    // Defined here rather than in the .cpp so it inlines into its callers. Out of line it stayed the
    // most expensive symbol in the library at 26.6% even once its body was a single indexed load,
    // because the beam calls it across a translation-unit boundary millions of times per gesture;
    // the profile showed 6.2% in @plt alongside it. See buildCharProbabilityGrid for the grid and
    // for the measurement that led here.
    float getProbability(const int index, const int keyIndex) const {
        ASSERT(0 <= index && index < mSampledInputSize);
        if (!mCharProbabilityGrid.empty()) {
            const int lastSlot = mCharProbabilityGridStride - 1;
            const size_t rowStart =
                    static_cast<size_t>(index) * static_cast<size_t>(mCharProbabilityGridStride);
            if (rowStart + static_cast<size_t>(lastSlot) < mCharProbabilityGrid.size()) {
                if (keyIndex == NOT_AN_INDEX) {
                    return mCharProbabilityGrid[rowStart + static_cast<size_t>(lastSlot)];
                }
                if (keyIndex >= 0 && keyIndex < lastSlot) {
                    return mCharProbabilityGrid[rowStart + static_cast<size_t>(keyIndex)];
                }
            }
        }
        return getProbabilityFromMap(index, keyIndex);
    }

    bool isKeyInSerchKeysAfterIndex(const int index, const int keyId) const;

 private:
    DISALLOW_COPY_AND_ASSIGN(ProximityInfoState);

    void buildCharProbabilityGrid(const int keyCount);

    // The rare half of getProbability, kept out of line so the common half is small enough to
    // inline. Merely marking the whole thing inline was not enough: with the map fallback in the
    // body the compiler still emitted an out-of-line copy and called it, and the profile still
    // showed the symbol at 24.8% of the library with 6.2% in @plt beside it.
    float getProbabilityFromMap(const int index, const int keyIndex) const;

    inline const int *getProximityCodePointsAt(const int index) const {
        return ProximityInfoStateUtils::getProximityCodePointsAt(mInputProximities, index);
    }

    // const
    const ProximityInfo *mProximityInfo;
    float mMaxPointToKeyLength;
    float mAverageSpeed;
    bool mHasTouchPositionCorrectionData;
    int mMostCommonKeyWidthSquare;
    int mKeyCount;
    int mCellHeight;
    int mCellWidth;
    int mGridHeight;
    int mGridWidth;
    bool mIsContinuousSuggestionPossible;
    bool mHasBeenUpdatedByGeometricInput;

    std::vector<int> mSampledInputXs;
    std::vector<int> mSampledInputYs;
    std::vector<int> mSampledTimes;
    std::vector<int> mSampledInputIndice;
    std::vector<int> mSampledLengthCache;
    std::vector<int> mBeelineSpeedPercentiles;
    std::vector<float> mSampledNormalizedSquaredLengthCache;
    std::vector<float> mSpeedRates;
    std::vector<float> mDirections;
    // probabilities of skipping or mapping to a key for each point.
    std::vector<std::unordered_map<int, float>> mCharProbabilities;
    // A dense mirror of mCharProbabilities, read by getProbability. One row of
    // mCharProbabilityGridStride floats per sampled point: slot k holds key k, the last slot holds
    // the NOT_AN_INDEX entry, and anything absent holds MAX_VALUE_FOR_WEIGHTING. Built by
    // buildCharProbabilityGrid once the maps are final; see it for why this exists.
    std::vector<float> mCharProbabilityGrid;
    int mCharProbabilityGridStride;
    // The vector for the key code set which holds nearby keys of some trailing sampled input points
    // for each sampled input point. These nearby keys contain the next characters which can be in
    // the dictionary. Specifically, currently we are looking for keys nearby trailing sampled
    // inputs including the current input point.
    std::vector<ProximityInfoStateUtils::NearKeycodesSet> mSampledSearchKeySets;
    std::vector<std::vector<int>> mSampledSearchKeyVectors;
    bool mTouchPositionCorrectionEnabled;
    int mInputProximities[MAX_PROXIMITY_CHARS_SIZE * MAX_WORD_LENGTH];
    int mSampledInputSize;
    int mPrimaryInputWord[MAX_WORD_LENGTH];
    float mMostProbableStringProbability;
    int mMostProbableString[MAX_WORD_LENGTH];
};
} // namespace latinime
#endif // LATINIME_PROXIMITY_INFO_STATE_H
