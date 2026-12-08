# Ribbon swipe trail Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development
> (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use
> checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace HeliBoard's age-only gesture trail with a velocity-driven tapered ribbon, drawn by
fork-owned classes that leave upstream's three `GestureTrail*.java` files untouched.

**Architecture:** Three new Kotlin files in `helium314.keyboard.swipe.trail`, layered so that every
decision is testable off-device: `RibbonGeometry` is pure maths with no Android imports;
`RibbonTrail` owns one finger's point buffer and paints the band onto a `Canvas` (Robolectric-
testable against a real Bitmap); `RibbonTrailDrawingPreview` is the thin `AbstractDrawingPreview`
adapter that reads styleable attrs, keeps one `RibbonTrail` per pointer id and runs the invalidate
loop. The band is a quad strip on offset normals, not a stack of round-cap strokes.

**Tech Stack:** Kotlin, Android `Canvas`/`Paint`, `kotlin.test` + JUnit 4, Robolectric 4.16.1 on a
Java 21 test toolchain.

**Spec:** `docs/superpowers/specs/2026-12-08-ribbon-swipe-trail-design.md`

## Global Constraints

- **Do not touch** `GestureTrailDrawingPoints.java`, `GestureTrailsDrawingPreview.java`, or
  `GestureTrailDrawingParams.java`. They stay in the tree, unused.
- Total footprint in shared files: **four lines** in `MainKeyboardView.java` plus one new one-line
  public method, and **one line** in `LatinIME.java`. Nothing else.
- **No key highlighting.** Explicit anti-goal; the ribbon must not tint, scale or otherwise react to
  the keys the finger crosses.
- **The ribbon must not reach the suggestion strip's chosen word.** It lifts and fades; it does not
  aim at a chip.
- Colour comes from `Settings.getValues().mColors.get(ColorType.GESTURE_TRAIL)` only. No new
  `ColorType`, no edit to `Colors.kt`.
- `WIDTH_SLOW_DP = 10.0f` is a ceiling, not a tuning knob: no painted pixel may sit further than
  `5.0dp` from the centreline.
- No allocation inside the draw path.
- No `INTERNET` permission. No new user-visible string. No new preference.
- New files carry `// SPDX-License-Identifier: GPL-3.0-only` as the first line, matching
  `app/src/main/java/helium314/keyboard/swipe/SwipeScorer.kt`.
- Test command: `./gradlew :app:testDebugNoMinifyUnitTest`. **Baseline is 8 known pre-existing
  failures, not zero.** A task passes when it adds no ninth.
- `build.gradle.kts` carries an unrelated uncommitted AGP bump. **Never `git add` it.**
- Branch off `main` at `7365741e`.

## Review Focus

Failure modes the spec implies that the happy-path tests would not reach. Each has a test in the
task that owns the code.

1. **A gesture with one sampled point.** Normals need two points; naive code divides by a
   zero-length segment. Expect: nothing painted, no crash. *(Task 2)*
2. **Two samples with the same event time.** Speed is distance ÷ 0. Expect: a finite width, never
   `NaN` or `Infinity`, which would paint a band across the whole screen or nothing at all.
   *(Task 1)*
3. **Fadeout duration at or near zero.** `PREF_GESTURE_TRAIL_FADEOUT_DURATION` is user-set and the
   linger divides by it. Expect: clamped, no division by zero. *(Task 1)*
4. **A long slow gesture.** Buffers grow for as long as the finger moves. Expect: points older than
   the linger are dropped, so memory is bounded by duration and not by gesture length. *(Task 2)*
5. **The 10.0dp ceiling at real screen density.** The maths is in dp and the painting is in px; a
   wrong conversion silently blows the one hard constraint. Expect: measured in pixels against a
   known density. *(Task 2)*

---

### Task 1: `RibbonGeometry` — every number the ribbon's shape depends on

**Files:**
- Create: `app/src/main/java/helium314/keyboard/swipe/trail/RibbonGeometry.kt`
- Test: `app/src/test/java/helium314/keyboard/swipe/trail/RibbonGeometryTest.kt`
- Commit (untracked, from the brainstorming step):
  `docs/superpowers/specs/2026-12-08-ribbon-swipe-trail-design.md`

**Interfaces:**
- Consumes: nothing.
- Produces: `object RibbonGeometry` with these constants and functions, all in dp and milliseconds:

```kotlin
const val WIDTH_SLOW_DP = 10.0f              // the ceiling; equals upstream's trail start width
const val WIDTH_FAST_DP = 3.5f
const val VELOCITY_SATURATION_DP_PER_MS = 0.8f
const val SMOOTHING = 0.22f
const val AGE_EXPONENT = 0.7f
const val TAIL_TAPER_POINTS = 20
const val TAIL_ALPHA = 40
const val MIN_HALF_WIDTH_DP = 0.35f
const val EXIT_DURATION_MS = 220
const val EXIT_RISE_DP = 28.0f

fun speedDpPerMs(distanceDp: Float, elapsedMs: Int): Float
fun targetWidthDp(speedDpPerMs: Float): Float
fun smooth(currentDp: Float, targetDp: Float): Float
fun ageFactor(elapsedMs: Int, lingerMs: Int): Float
fun tailTaper(indexFromTail: Int): Float
fun halfWidthDp(smoothedWidthDp: Float, ageFactor: Float, tailTaper: Float): Float
fun alpha(ageFactor: Float): Int
fun normalX(aX: Float, aY: Float, bX: Float, bY: Float): Float
fun normalY(aX: Float, aY: Float, bX: Float, bY: Float): Float
fun exitProgress(elapsedSinceEndMs: Int): Float
fun exitRiseDp(progress: Float): Float
fun exitScale(progress: Float): Float
```

`normalX`/`normalY` are two functions rather than one returning a pair so the draw path allocates
nothing.

- [ ] **Step 1: Write the failing tests**

`RibbonGeometryTest.kt`, `kotlin.test`, no Robolectric. A class doc comment explaining *why* these
numbers are tested separately: they decide the whole look and none of them is visible in a
screenshot.

```kotlin
@Test fun aStationaryFingerGetsTheWidestBand() {
    assertEquals(WIDTH_SLOW_DP, targetWidthDp(0f))
}

@Test fun aFingerAtOrPastSaturationGetsTheNarrowestBand() {
    assertEquals(WIDTH_FAST_DP, targetWidthDp(VELOCITY_SATURATION_DP_PER_MS))
    assertEquals(WIDTH_FAST_DP, targetWidthDp(VELOCITY_SATURATION_DP_PER_MS * 10f))
}

@Test fun widthFallsMonotonicallyWithSpeed()                 // 20 samples across 0..saturation
@Test fun noSpeedProducesABandWiderThanTheCeiling()          // incl. negative and huge inputs
@Test fun twoSamplesAtTheSameInstantGiveAFiniteSpeed()       // speedDpPerMs(5f, 0) is finite
@Test fun aZeroLingerDoesNotDivideByZero()                   // ageFactor(0, 0), ageFactor(50, 0)
@Test fun ageFactorIsOneWhenFreshAndZeroWhenExpired()
@Test fun theTailTapersToAPointAndTheBodyDoesNot()           // tailTaper(0) < tailTaper(TAIL_TAPER_POINTS)
@Test fun halfWidthNeverFallsBelowTheVisibleMinimum()
@Test fun alphaRunsFromTheTailValueToOpaque()                // alpha(0f)==TAIL_ALPHA, alpha(1f)==255
@Test fun theNormalOfAStraightRunIsPerpendicularToIt()       // (0,0)->(10,0) gives (0,±1)
@Test fun theNormalIsAUnitVectorOnADiagonal()                // hypot == 1f within 1e-4
@Test fun aZeroLengthSegmentStillYieldsAUsableNormal()       // (5,5)->(5,5): finite, not NaN
@Test fun exitProgressRunsFromZeroToOneAndClamps()
@Test fun exitRiseEasesOutRatherThanRunningLinear()          // rise at half > half of EXIT_RISE_DP
@Test fun exitScaleShrinksTheBandToNothing()                 // exitScale(1f) == 0f
```

- [ ] **Step 2: Run them and watch them fail**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "*RibbonGeometryTest*"`
Expected: FAIL — unresolved reference `RibbonGeometry`.

- [ ] **Step 3: Implement `RibbonGeometry`**

Pure functions, no Android imports, no state. Three of them are not determined by their signatures:

- `targetWidthDp`: linear interpolation from `WIDTH_SLOW_DP` to `WIDTH_FAST_DP` over
  `0..VELOCITY_SATURATION_DP_PER_MS`, with the input coerced into that range first, so the ceiling
  holds for negative and absurd speeds alike.
- `ageFactor`: `1 - elapsedMs / lingerMs`, coerced to `0f..1f`, with `lingerMs` coerced to at least
  `1` before the division.
- `exitRiseDp`: ease-out, `EXIT_RISE_DP * (1 - (1 - progress).pow(3))`.

`halfWidthDp` is `smoothedWidthDp * ageFactor.pow(AGE_EXPONENT) * tailTaper / 2`, floored at
`MIN_HALF_WIDTH_DP`. `tailTaper(i)` is `min(1f, 0.42f + i / TAIL_TAPER_POINTS.toFloat())`, matching
the prototype's `tip`.

- [ ] **Step 4: Run them and watch them pass**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "*RibbonGeometryTest*"`
Expected: PASS, all 16.

- [ ] **Step 5: Commit, design doc included**

```bash
git add docs/superpowers/specs/2026-12-08-ribbon-swipe-trail-design.md \
        app/src/main/java/helium314/keyboard/swipe/trail/RibbonGeometry.kt \
        app/src/test/java/helium314/keyboard/swipe/trail/RibbonGeometryTest.kt
git commit -m "feat(swipe): the maths behind the ribbon trail"
```

---

### Task 2: `RibbonTrail` — one finger's band, buffered and painted

**Files:**
- Create: `app/src/main/java/helium314/keyboard/swipe/trail/RibbonTrail.kt`
- Test: `app/src/test/java/helium314/keyboard/swipe/trail/RibbonTrailTest.kt`

**Interfaces:**
- Consumes: `RibbonGeometry` (Task 1), all of it.
- Produces:

```kotlin
class RibbonTrail(private val densityDpToPx: Float, private val lingerMs: Int) {
    fun addPoint(xPx: Float, yPx: Float, timeMs: Int)
    fun onGestureEnd(timeMs: Int)
    /** @return true while the trail still has something to draw, i.e. the caller must come back. */
    fun draw(canvas: Canvas, paint: Paint, colour: Int, nowMs: Int): Boolean
    fun clear()
}
```

Times are the trail's own millisecond clock, supplied by the caller, so tests need no `SystemClock`.
Point buffers are `ResizableIntArray` (`helium314.keyboard.latin.common`), the same type upstream
uses, grown once and reused.

- [ ] **Step 1: Write the failing tests**

`RibbonTrailTest.kt`, `@RunWith(RobolectricTestRunner::class)`, painting onto a real
`Bitmap.createBitmap(400, 300, ARGB_8888)` wrapped in a `Canvas`. Assert on pixels. Fix
`densityDpToPx = 2.0f` so dp and px are unambiguous, and `lingerMs = 900` to match the shipped
default.

```kotlin
@Test fun anEmptyTrailPaintsNothingAndAsksNotToBeCalledBack()
@Test fun aSingleSampledPointPaintsNothingAndDoesNotCrash()       // Review Focus 1
@Test fun aStraightStrokePaintsAContinuousBand()                   // no transparent pixel on the centreline
@Test fun aSlowStrokeIsWiderThanAFastOne()                         // same geometry, event times 10x apart
@Test fun noPaintedPixelSitsFurtherThanFiveDpFromTheCentreline()   // Review Focus 5, in px at density 2
@Test fun aRightAngleTurnPaintsNoGapAndNoBulge()                   // width at the corner within 1.5x of the run
@Test fun theBandUsesTheColourItIsGiven()                          // hue of the head pixel
@Test fun theTailIsFainterThanTheHead()                            // alpha of an old pixel < a fresh one
@Test fun pointsOlderThanTheLingerAreDropped()                     // Review Focus 4, buffer length stops growing
@Test fun aTrailLeftAloneStopsAskingToBeRedrawn()                  // draw() false once past the linger
@Test fun theExitLiftsTheBandUpwardsAndThenPaintsNothing()         // topmost painted row rises, then empty
@Test fun twoTrailsDoNotShareABuffer()                             // two instances, one fed, the other empty
```

- [ ] **Step 2: Run them and watch them fail**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "*RibbonTrailTest*"`
Expected: FAIL — unresolved reference `RibbonTrail`.

- [ ] **Step 3: Implement `RibbonTrail`**

The quad strip is the one algorithm the signature does not determine. Per `draw` call: compute each
point's age, half-width (via `RibbonGeometry`) and unit normal from its two neighbours into
preallocated float arrays; then for every adjacent pair emit a four-corner `Path` whose corners sit
on the offset edges, `paint.alpha` set from `RibbonGeometry.alpha()` of the pair's mean age factor,
and fill it. Adjacent quads share
an edge exactly, which is why there is no seam and no corner bulge. Then a filled circle at the
head, and finally one thin low-alpha polyline at 62% of the half-width along one edge — the lift.

During the exit, every point's half-width is multiplied by `exitScale` and every y shifted up by
`exitRiseDp * densityDpToPx`; `draw` returns `false` once `exitProgress` reaches `1f`.

Trim from the front whenever the oldest point is older than `lingerMs`.

- [ ] **Step 4: Run them and watch them pass**

Run: `./gradlew :app:testDebugNoMinifyUnitTest --tests "*RibbonTrailTest*"`
Expected: PASS, all 12.

- [ ] **Step 5: Run the whole suite**

Run: `./gradlew :app:testDebugNoMinifyUnitTest -PskipNetworkTests`
Expected: the 8 known failures and no ninth.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/helium314/keyboard/swipe/trail/RibbonTrail.kt \
        app/src/test/java/helium314/keyboard/swipe/trail/RibbonTrailTest.kt
git commit -m "feat(swipe): paint the ribbon as a quad strip"
```

---

### Task 3: Wire it into the keyboard

**Files:**
- Create: `app/src/main/java/helium314/keyboard/swipe/trail/RibbonTrailDrawingPreview.kt`
- Modify: `app/src/main/java/helium314/keyboard/keyboard/MainKeyboardView.java` — the field and
  constructor at `:100` and `:204-205`, `setGesturePreviewMode` at `:453`, `showGestureTrail` at
  `:479`, plus one new public method
- Modify: `app/src/main/java/helium314/keyboard/latin/LatinIME.java` — `onEndBatchInput` at `:1305`,
  one line
- Test: none that is worth writing. See Verification.

**Interfaces:**
- Consumes: `RibbonTrail` (Task 2) and `RibbonGeometry` (Task 1).
- Produces: `class RibbonTrailDrawingPreview(mainKeyboardViewAttr: TypedArray) :
  AbstractDrawingPreview()`, overriding `setPreviewPosition(PointerTracker)`,
  `drawPreview(Canvas)`, `onDeallocateMemory()`, and adding `fun onGestureEnd()`.
  `MainKeyboardView` gains `public void onBatchInputEnded()`.

- [ ] **Step 1: Write `RibbonTrailDrawingPreview`**

A `SparseArray<RibbonTrail>` keyed by `tracker.mPointerId`. `setPreviewPosition` appends the
tracker's new samples — `tracker.getGestureStrokeDrawingPoints().appendPreviewStroke(…)` then
`interpolateStrokeAndReturnStartIndexOfLastSegment(…)` into reused `ResizableIntArray`s, exactly as
`GestureTrailDrawingPoints.addStroke` does, decaying the previous stroke against
`tracker.getDownTime()` when `getGestureStrokeId()` changes — forwards them to the trail, and calls
`invalidateDrawingView()`.

It must read these itself, because `GestureTrailDrawingParams` is package-private:

- the colour, **at construction**, from `Settings.getValues().mColors.get(ColorType.GESTURE_TRAIL)`
  — same as `GestureTrailDrawingParams:39`. `MainKeyboardView` is rebuilt on a theme change, so a
  value cached here never goes stale.
- the linger, from `Settings.getValues().mGestureTrailFadeoutDuration`
- `R.styleable.MainKeyboardView_gestureTrailUpdateInterval` for the animation period
- the density, from the drawing view's `resources.displayMetrics.density`

`drawPreview` returns early unless `isPreviewEnabled()`, draws every trail, and reposts itself after
the update interval while any trail asks to be redrawn — a `Runnable` on a handler, as
`GestureTrailsDrawingPreview` does. No offscreen bitmap: the band is recomputed whole each frame, so
there is nothing to accumulate, and nothing to clip.

- [ ] **Step 2: Swap it in**

In `MainKeyboardView.java`: change the field type at `:100`, construct it at `:204-205` in place of
`GestureTrailsDrawingPreview` (keeping `setDrawingView(drawingPreviewPlacerView)`), leave
`setPreviewEnabled` at `:453` and `setPreviewPosition` at `:479` pointing at the new field, and add:

```java
public void onBatchInputEnded() {
    mGestureTrailsDrawingPreview.onGestureEnd();
}
```

In `LatinIME.onEndBatchInput` (`:1305`), after `mInputLogic.onEndBatchInput(batchPointers)`, one
line that calls it on `mKeyboardSwitcher.getMainKeyboardView()`, null-guarded the way `:1484` does.

Do not remove the three upstream `GestureTrail*.java` files or their imports elsewhere.

**Keep the Hermite interpolation pass.** The spec left this open ("measure before deciding"); this
plan settles it as written rather than leaving the implementer a fork in the road. Upstream
interpolates because its discrete lozenges look chunky, and a quad strip over raw samples may well
be smooth enough — but dropping the pass changes the look, so it is a tuning question for the device
walk, not a decision to take while the thing has never been seen running. If the walk shows the raw
samples are smooth enough, removing the pass is a later commit of its own.

- [ ] **Step 3: Confirm the upstream files are untouched**

Run: `git diff --stat main -- "app/src/main/java/helium314/keyboard/keyboard/internal/GestureTrail*"`
Expected: empty output.

- [ ] **Step 4: Confirm the shared-file footprint**

Run: `git diff --stat main -- app/src/main/java/helium314/keyboard/keyboard/MainKeyboardView.java app/src/main/java/helium314/keyboard/latin/LatinIME.java`
Expected: two files, fewer than 15 lines changed in total.

- [ ] **Step 5: Build and run the suite**

Run: `./gradlew assembleOptimized && ./gradlew :app:testDebugNoMinifyUnitTest -PskipNetworkTests`
Expected: `BUILD SUCCESSFUL`, and the 8 known failures with no ninth.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/helium314/keyboard/swipe/trail/RibbonTrailDrawingPreview.kt \
        app/src/main/java/helium314/keyboard/keyboard/MainKeyboardView.java \
        app/src/main/java/helium314/keyboard/latin/LatinIME.java
git commit -m "feat(swipe): draw the gesture trail as a ribbon"
```

- [ ] **Step 7: Walk it on the phone**

Install `optimized` on the OnePlus CPH2493 and check, by hand, the list the spec's Verification
section fixes:

1. a slow swipe and a fast swipe — the band's width visibly differs
2. a hard turn — no bulge, no gap, no overlap banding
3. a light preset, a dark preset, and Material You — the colour follows the theme every time
4. the trail switched off in settings — nothing is drawn
5. a swipe abandoned off the edge of the keyboard — the ribbon still goes away
6. two fingers swiping at once — two independent bands
7. the lift at the end is not clipped. **This is the one measurement the code cannot answer:**
   `DrawingPreviewPlacerView` is added with `addView(view)` and no layout params
   (`MainKeyboardView.java:373`), so its real bounds are unknown until the phone says. If 28dp does
   not fit, lower `EXIT_RISE_DP` — do not resize someone else's view.

Record what the walk found in `docs/superpowers/notes/2026-12-08-ribbon-trail-device-walk.md`,
including anything retuned and the value it landed on.

---

## Verification

Task 3 ships no unit test, deliberately. Its content is `TypedArray` reads, a `SparseArray` keyed by
pointer id, and five lines in two of upstream's files — a Robolectric test would need a real view
tree and a real `PointerTracker` to say anything, and would then assert little beyond "the method
was called". Every decision worth testing was pushed down into Tasks 1 and 2, which is why they are
separate files. Task 3's gate is the compile, the unchanged test baseline, the two `git diff --stat`
checks that prove the footprint, and the seven-item device walk.
