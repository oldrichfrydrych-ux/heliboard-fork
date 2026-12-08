# Spring Swipe Trail Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Smooth the gesture trail's input through a damped spring so the drawn path rounds its
corners like SwiftKey's, while upstream's own renderer keeps doing the drawing.

**Architecture:** Two pure-Kotlin classes in the fork's own package hold all the maths and all the
per-pointer bookkeeping, and are tested on the JVM with no Android at all. One thin Java adapter in
upstream's `keyboard.internal` package feeds raw pointer coordinates through them into a *synthetic*
`GestureStrokeDrawingPoints`, hands that to an upstream `GestureTrailDrawingPoints`, and mirrors
`GestureTrailsDrawingPreview`'s offscreen-buffer and dirty-rect drawing. `MainKeyboardView` swaps
two lines. Nothing upstream is edited.

**Tech Stack:** Kotlin (maths, JVM tests via `kotlin.test`), Java (the adapter, to match the
package it lives in and to be certain of access to upstream's package-private types), Gradle,
JDK 21 toolchain.

**Spec:** `docs/superpowers/specs/2026-12-08-spring-swipe-trail-design.md`

## Global Constraints

- **No `INTERNET` permission, ever.** If a feature seems to need the network, stop and flag it.
- **Keep HeliBoard's GPL-3.0 license and notices intact.** New Kotlin files start with
  `// SPDX-License-Identifier: GPL-3.0-only`; new files in upstream's package keep upstream's
  `Apache-2.0 AND GPL-3.0-only` header style only if they contain upstream code — ours do not, so
  GPL-3.0-only.
- **Upstream's `GestureTrailDrawingPoints.java`, `GestureTrailsDrawingPreview.java`,
  `GestureTrailDrawingParams.java`, `GestureStrokeDrawingPoints.java` and
  `GestureStrokeDrawingParams.java` must not be edited.** A new file in their package is allowed.
- **`MainKeyboardView.java` changes exactly two lines** — 103 and 204. The field keeps its name
  `mGestureTrailsDrawingPreview`, so lines 205, 453 and 479 are untouched. `LatinIME.java` is not
  touched at all.
- **`RibbonGeometry.kt`, `RibbonTrail.kt` and `RibbonTrailDrawingPreview.kt` stay in the tree,
  unedited and unreferenced.** Do not delete them; approach B in the spec depends on them surviving.
- **Anti-goals, from the spec:** no lift, no flight into the suggestion, no key highlighting, no new
  preference, no new colour token. Colour stays `ColorType.GESTURE_TRAIL`.
- **Never commit `build.gradle.kts`.** It carries an unrelated, undecided AGP bump. Every `git add`
  in this plan names its files explicitly; `git add -A` and `git commit -a` are forbidden.
- Test command: `./gradlew :app:testDebugNoMinifyUnitTest -PskipNetworkTests`. **Baseline is 721
  tests with 8 known pre-existing failures** (`CharacterIteratorTest`, `ParserTest`,
  `InputLogicTest`, `StringUtilsTest`) — green means 8, not 0.
- Branch: `feat/spring-swipe-trail`, cut from `main` at `7ea2ca61`.

### Decomposition note

The spec says "one new file". This plan uses three: the two Kotlin files hold everything testable
without a device, which is what makes the lag ceiling below provable at all, and leaves the file in
upstream's package as a thin adapter — the smallest thing that can conflict on an upstream merge.
That is a builder call the spec's "What is left to the builder" leaves open.

### Spring constants — a ruling made from arithmetic, not from the prototype

The prototype used stiffness 420, damping ratio 0.75. For a unit-mass spring the steady-state lag
behind a finger moving at constant speed `v` is `2ζ/√k · v`. At 420 that is **22 dp** of lag at a
realistic 300 dp/s word swipe — over half a key, which is precisely the "feels laggy and less
accurate" the ribbon was reverted for. **Start at stiffness 1600, damping ratio 0.75**: 11 dp of
lag, ~133 ms settling, corners still visibly rounded. Task 1 pins this with a test so the pair
cannot regress to something that drags. The final feel is still the phone's call (Task 3).

Note for whoever tunes it: semi-implicit Euler at these step sizes damps noticeably harder than the
continuous ratio implies — 0.75 behaves like about 0.87, so the overshoot is well under a pixel.
The damping ratio is a knob to turn on the phone, not a figure the maths guarantees. The lag
ceiling, which the test measures from behaviour rather than from a formula, is the figure that holds.

## Review Focus

Five things the spec implies, that nothing would exercise on its own, most likely to bite first:

1. **A long gap between touch events** (a stall, a slow finger, a hiccup on the UI thread). A single
   explicit integration step over 200 ms diverges; a naive substep loop over 500 ms emits thousands
   of points on the UI thread. Expected: bounded work, finite output, and the trail catches up over
   the following events. → Task 2, `aLongGapBetweenEventsStaysBoundedAndCatchesUp`.
2. **Two fingers swiping at once.** Expected: two independent trails, neither one's spring pulled by
   the other's coordinates. → Task 2, `twoPointersDoNotDisturbEachOther`.
3. **The same pointer id starting a second gesture.** Expected: the new stroke starts exactly at the
   new down point — not a line drawn from where the last word ended. → Task 2,
   `aNewGestureOnTheSamePointerRestartsAtItsDownPoint`.
4. **A move event with no movement and no elapsed time** (duplicate event, same millisecond).
   Expected: no NaN, no divide-by-zero, nothing emitted beyond the down point. → Task 2,
   `aZeroLengthStepEmitsNothingNew`.
5. **The trail dragging behind the finger.** Expected: visibly smoothed, but never so far behind that
   it reads as lag — the ribbon's actual failure. → Task 1, `theLagAtWordSwipeSpeedStaysUnderTwelveDp`.

---

### Task 1: `SpringFilter` — one pointer's spring, as pure maths

**Files:**
- Create: `app/src/main/java/helium314/keyboard/swipe/trail/SpringFilter.kt`
- Test: `app/src/test/java/helium314/keyboard/swipe/trail/SpringFilterTest.kt`
- Commit also: `docs/superpowers/specs/2026-12-08-spring-swipe-trail-design.md` and this plan file
  (both are currently untracked)

**Interfaces:**
- Consumes: nothing.
- Produces: `class SpringFilter(stiffness: Float, dampingRatio: Float)` with `val x: Float`,
  `val y: Float`, `fun reset(xPx: Float, yPx: Float)`,
  `fun step(targetXPx: Float, targetYPx: Float, dtSeconds: Float)`; and
  `companion object { const val STIFFNESS = 1600f; const val DAMPING_RATIO = 0.75f; const val CRITICAL_DAMPING_RATIO = 1f }`.

- [ ] **Step 1: Create the branch**

```bash
git checkout -b feat/spring-swipe-trail
```

- [ ] **Step 2: Write the failing tests**

```kotlin
// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.trail

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpringFilterTest {
    private val density = 3f  // a typical phone; the dp assertions below are density-independent
    private fun filter(dampingRatio: Float = SpringFilter.DAMPING_RATIO) =
        SpringFilter(SpringFilter.STIFFNESS, dampingRatio)

    @Test fun resetPutsTheFilterExactlyOnThePointAndStopsIt() {
        val f = filter()
        f.reset(100f, 200f)
        assertEquals(100f, f.x); assertEquals(200f, f.y)
        // with no target movement a stopped filter does not drift
        repeat(20) { f.step(100f, 200f, 0.004f) }
        assertEquals(100f, f.x, 0.001f); assertEquals(200f, f.y, 0.001f)
    }

    @Test fun aStepTowardsANewTargetMovesPartWayNotAllTheWay() {
        val f = filter(); f.reset(0f, 0f)
        f.step(100f, 0f, 0.004f)
        assertTrue(f.x > 0f && f.x < 100f, "one 4ms step jumped to ${f.x}")
    }

    @Test fun theFilterSettlesOnAHeldTargetWithinOneFifthOfASecond() {
        val f = filter(); f.reset(0f, 0f)
        repeat(50) { f.step(100f, 50f, 0.004f) }  // 200 ms
        assertTrue(hypot(100f - f.x, 50f - f.y) < 1f, "still ${hypot(100f - f.x, 50f - f.y)}px out")
    }

    @Test fun theDefaultRatioReachesTheTargetSoonerThanCriticalDampingDoes() {
        fun stepsToWithinOnePixel(dampingRatio: Float): Int {
            val f = filter(dampingRatio); f.reset(0f, 0f)
            for (i in 1..500) { f.step(100f, 0f, 0.004f); if (abs(100f - f.x) < 1f) return i }
            return Int.MAX_VALUE
        }
        val quick = stepsToWithinOnePixel(SpringFilter.DAMPING_RATIO)
        val critical = stepsToWithinOnePixel(SpringFilter.CRITICAL_DAMPING_RATIO)
        assertTrue(quick < critical, "the default pair ($quick) is no quicker than critical ($critical)")
    }

    @Test fun criticalDampingNeverOvershoots() {
        val f = filter(SpringFilter.CRITICAL_DAMPING_RATIO); f.reset(0f, 0f)
        repeat(400) { f.step(100f, 0f, 0.004f); assertTrue(f.x <= 100.0001f, "overshot to ${f.x}") }
    }

    @Test fun theLagAtWordSwipeSpeedStaysUnderTwelveDp() {
        // 300 dp/s is a 150dp word swipe in half a second. 12dp is about a third of a key.
        // The lag is proportional to speed, so this dp ceiling holds at any density.
        val speedPxPerSecond = 300f * density
        val dt = 0.004f
        val f = filter(); f.reset(0f, 0f)
        var target = 0f
        repeat(250) { target += speedPxPerSecond * dt; f.step(target, 0f, dt) }  // 1 s
        val lagDp = (target - f.x) / density
        assertTrue(lagDp <= 12f, "the trail trails the finger by ${lagDp}dp")
    }

    @Test fun aZeroLengthTimeStepChangesNothing() {
        val f = filter(); f.reset(10f, 10f)
        f.step(500f, 500f, 0f)
        assertEquals(10f, f.x); assertEquals(10f, f.y)
    }

    @Test fun theFilterStaysFiniteOverALongFastStroke() {
        val f = filter(); f.reset(0f, 0f)
        repeat(2000) { i -> f.step(i * 5f, (i % 7) * 20f, 0.004f) }
        assertTrue(f.x.isFinite() && f.y.isFinite(), "diverged to ${f.x}, ${f.y}")
    }
}
```

- [ ] **Step 3: Run the tests to verify they fail**

Run: `./gradlew :app:testDebugNoMinifyUnitTest -PskipNetworkTests --tests "*SpringFilterTest*"`
Expected: FAIL — compilation error, `SpringFilter` unresolved.

- [ ] **Step 4: Implement `SpringFilter` in `app/src/main/java/helium314/keyboard/swipe/trail/SpringFilter.kt`**

Semi-implicit (symplectic) Euler on a unit-mass damped spring, which is what keeps it stable at the
step sizes Task 2 feeds it — velocity updated from the current position, then position from the new
velocity:

```kotlin
private val dampingCoefficient = 2f * dampingRatio * sqrt(stiffness)
// per axis, per step:
//   velocity += (stiffness * (target - position) - dampingCoefficient * velocity) * dtSeconds
//   position += velocity * dtSeconds
```

`step` returns early when `dtSeconds <= 0f`. `reset` sets position and zeroes velocity.

- [ ] **Step 5: Run the tests to verify they pass**

Run: `./gradlew :app:testDebugNoMinifyUnitTest -PskipNetworkTests --tests "*SpringFilterTest*"`
Expected: PASS, 8 tests.

- [ ] **Step 6: Commit, with both documents**

```bash
git add docs/superpowers/specs/2026-12-08-spring-swipe-trail-design.md \
        docs/superpowers/plans/2026-12-08-spring-swipe-trail.md \
        app/src/main/java/helium314/keyboard/swipe/trail/SpringFilter.kt \
        app/src/test/java/helium314/keyboard/swipe/trail/SpringFilterTest.kt
git commit -m "feat(swipe): a damped spring filter, with a lag ceiling"
```

---

### Task 2: `SpringTrailSmoother` — per-pointer springs that emit smoothed points

**Files:**
- Create: `app/src/main/java/helium314/keyboard/swipe/trail/SpringTrailSmoother.kt`
- Test: `app/src/test/java/helium314/keyboard/swipe/trail/SpringTrailSmootherTest.kt`

**Interfaces:**
- Consumes: `SpringFilter(stiffness, dampingRatio)`, `reset(x, y)`, `step(targetX, targetY, dt)`,
  `x`, `y`, `SpringFilter.STIFFNESS`, `SpringFilter.DAMPING_RATIO` — from Task 1.
- Produces, both used from Java in Task 3:
  - `fun interface SmoothedPointSink { fun onSmoothedPoint(pointerId: Int, xPx: Int, yPx: Int, elapsedMs: Int) }`
  - `class SpringTrailSmoother(stiffness: Float, dampingRatio: Float)` with
    `fun onDown(pointerId: Int, xPx: Int, yPx: Int, elapsedMs: Int, sink: SmoothedPointSink)`,
    `fun onMove(pointerId: Int, xPx: Int, yPx: Int, elapsedMs: Int, sink: SmoothedPointSink)`,
    `fun forgetAll()`
  - `companion object { const val MAX_STEP_SECONDS = 0.004f; const val MAX_CATCHUP_SECONDS = 0.064f }`

Contract the tests below pin: `onDown` resets that pointer's spring to the down point and emits
exactly that point. `onMove` splits the interval since that pointer's last event into substeps of
at most `MAX_STEP_SECONDS`, with the interval itself clamped to `MAX_CATCHUP_SECONDS`, steps the
spring once per substep, and emits the spring's rounded position after each, with `elapsedMs`
interpolated across the substeps. An `onMove` for a pointer that has had no `onDown`, or whose
`elapsedMs` is not after that pointer's last event, emits nothing. Coordinates are rounded to `Int`
only on the way out; the spring keeps its own float state.

- [ ] **Step 1: Write the failing tests**

```kotlin
// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.swipe.trail

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpringTrailSmootherTest {
    private data class Pt(val pointerId: Int, val x: Int, val y: Int, val t: Int)

    private class Recorder : SmoothedPointSink {
        val points = mutableListOf<Pt>()
        override fun onSmoothedPoint(pointerId: Int, xPx: Int, yPx: Int, elapsedMs: Int) {
            points.add(Pt(pointerId, xPx, yPx, elapsedMs))
        }
        fun of(pointerId: Int) = points.filter { it.pointerId == pointerId }
    }

    private fun smoother() =
        SpringTrailSmoother(SpringFilter.STIFFNESS, SpringFilter.DAMPING_RATIO)

    @Test fun theDownPointIsEmittedExactlyAsGiven() {
        val r = Recorder()
        smoother().onDown(0, 120, 340, 0, r)
        assertEquals(listOf(Pt(0, 120, 340, 0)), r.points)
    }

    @Test fun aMoveEmitsSeveralPointsAlongTheWayNotJustTheDestination() {
        val r = Recorder(); val s = smoother()
        s.onDown(0, 0, 0, 0, r)
        s.onMove(0, 100, 0, 16, r)
        val moved = r.of(0).drop(1)
        assertEquals(4, moved.size, "16ms at 4ms steps should be four substeps")
        assertTrue(moved.first().x < moved.last().x, "the substeps do not advance")
        assertTrue(moved.last().x < 100, "reached the raw point with no smoothing at all")
        assertEquals(16, moved.last().t)
        assertTrue(moved.first().t in 1..15, "elapsed time not interpolated: ${moved.first().t}")
    }

    @Test fun aLongGapBetweenEventsStaysBoundedAndCatchesUp() {
        val r = Recorder(); val s = smoother()
        s.onDown(0, 0, 0, 0, r)
        s.onMove(0, 400, 0, 500, r)          // half a second with no events at all
        val afterGap = r.of(0).drop(1)
        assertTrue(afterGap.size <= 16, "a 500ms gap emitted ${afterGap.size} points")
        assertTrue(afterGap.all { it.x.toFloat().isFinite() })
        assertTrue(afterGap.last().x in 1..400, "diverged to ${afterGap.last().x}")
        // the following ordinary events bring it back onto the finger
        var t = 500
        repeat(20) { t += 16; s.onMove(0, 400, 0, t, r) }
        assertTrue(abs(400 - r.of(0).last().x) <= 2, "never caught up: ${r.of(0).last().x}")
    }

    @Test fun twoPointersDoNotDisturbEachOther() {
        val r = Recorder(); val s = smoother()
        s.onDown(0, 0, 0, 0, r); s.onDown(1, 600, 0, 0, r)
        var t = 0
        repeat(20) { t += 16; s.onMove(0, 100, 0, t, r); s.onMove(1, 500, 0, t, r) }
        assertTrue(r.of(0).last().x in 90..110, "pointer 0 pulled to ${r.of(0).last().x}")
        assertTrue(r.of(1).last().x in 490..510, "pointer 1 pulled to ${r.of(1).last().x}")
    }

    @Test fun aNewGestureOnTheSamePointerRestartsAtItsDownPoint() {
        val r = Recorder(); val s = smoother()
        s.onDown(0, 0, 0, 0, r)
        var t = 0
        repeat(10) { t += 16; s.onMove(0, 100, 0, t, r) }
        s.onDown(0, 700, 400, 0, r)
        assertEquals(Pt(0, 700, 400, 0), r.points.last())
        s.onMove(0, 710, 400, 16, r)
        // no point is drawn back near where the previous gesture was
        assertTrue(r.of(0).drop(r.of(0).indexOfLast { it.x == 700 }).all { it.x > 600 },
            "the new gesture drew back towards the old one")
    }

    @Test fun aZeroLengthStepEmitsNothingNew() {
        val r = Recorder(); val s = smoother()
        s.onDown(0, 50, 50, 7, r)
        s.onMove(0, 50, 50, 7, r)
        assertEquals(1, r.points.size, "a same-millisecond duplicate emitted ${r.points.size}")
    }

    @Test fun aMoveWithNoPrecedingDownIsIgnored() {
        val r = Recorder()
        smoother().onMove(3, 10, 10, 16, r)
        assertTrue(r.points.isEmpty())
    }

    @Test fun forgetAllDropsEveryPointersState() {
        val r = Recorder(); val s = smoother()
        s.onDown(0, 0, 0, 0, r)
        s.forgetAll()
        r.points.clear()
        s.onMove(0, 100, 0, 16, r)
        assertTrue(r.points.isEmpty(), "state survived forgetAll")
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew :app:testDebugNoMinifyUnitTest -PskipNetworkTests --tests "*SpringTrailSmootherTest*"`
Expected: FAIL — compilation error, `SpringTrailSmoother` and `SmoothedPointSink` unresolved.

- [ ] **Step 3: Implement `SmoothedPointSink` and `SpringTrailSmoother` in `app/src/main/java/helium314/keyboard/swipe/trail/SpringTrailSmoother.kt`**

Per pointer, hold a `SpringFilter` and the `elapsedMs` of its last event, in a plain
`HashMap<Int, …>` (at most a handful of pointers; no Android `SparseArray`, so the file stays
Android-free and JVM-testable). Substep count is
`ceil(clampedDt / MAX_STEP_SECONDS)`, each substep's `dt` being `clampedDt / substeps`, and each
substep's emitted `elapsedMs` interpolated from the previous event's time to this one's. The target
handed to `step` is this event's raw coordinate, held constant across the substeps.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :app:testDebugNoMinifyUnitTest -PskipNetworkTests --tests "*SpringTrailSmootherTest*"`
Expected: PASS, 8 tests.

- [ ] **Step 5: Run the whole suite**

Run: `./gradlew :app:testDebugNoMinifyUnitTest -PskipNetworkTests`
Expected: 16 new tests pass; total failures still exactly the 8 known ones.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/helium314/keyboard/swipe/trail/SpringTrailSmoother.kt \
        app/src/test/java/helium314/keyboard/swipe/trail/SpringTrailSmootherTest.kt
git commit -m "feat(swipe): per-pointer spring smoothing of the raw trail samples"
```

---

### Task 3: `SpringTrailDrawingPreview` — the adapter, and the two-line swap

**Files:**
- Create: `app/src/main/java/helium314/keyboard/keyboard/internal/SpringTrailDrawingPreview.java`
- Modify: `app/src/main/java/helium314/keyboard/keyboard/MainKeyboardView.java:103` and `:204`
- Read, do not edit: `internal/GestureTrailsDrawingPreview.java` (the structure to mirror)

**Interfaces:**
- Consumes: `SpringTrailSmoother` and `SmoothedPointSink` from Task 2, and `SpringFilter.STIFFNESS`,
  `SpringFilter.DAMPING_RATIO`, `SpringFilter.CRITICAL_DAMPING_RATIO` from Task 1.
- Produces: `public final class SpringTrailDrawingPreview extends AbstractDrawingPreview implements Runnable`
  with `public SpringTrailDrawingPreview(Context context, TypedArray mainKeyboardViewAttr)`.

Why Java: the class must declare `package helium314.keyboard.keyboard.internal` to see
package-private `GestureTrailDrawingPoints` and `GestureTrailDrawingParams`, and it mirrors a Java
class line for line. The upstream API it uses, all of it already public:
`tracker.getLastCoordinates(int[])`, `tracker.getDownTime()`,
`tracker.getGestureStrokeDrawingPoints().getGestureStrokeId()`,
`new GestureStrokeDrawingPoints(new GestureStrokeDrawingParams(attr))`, its
`onDownEvent(int,int,int)` / `onMoveEvent(int,int,int)`, and
`GestureTrailDrawingPoints.addStroke(stroke, downTime)` /
`drawGestureTrail(canvas, paint, outBounds, params)`.

**This task has no unit test, deliberately.** Everything in it is either upstream's code called
through its public API or a line-for-line mirror of `GestureTrailsDrawingPreview`, and upstream has
no test for that class either. Every decision worth testing was moved into Tasks 1 and 2 so it could
be. The gates here are the compiler, the footprint diffs, the unchanged suite, and the walk.

- [ ] **Step 1: Write `SpringTrailDrawingPreview.java`**

Structure, mirroring `GestureTrailsDrawingPreview` exactly for everything about the buffer — the
`mOffscreenWidth/Height/OffsetY` computation in `setKeyboardViewGeometry`, `freeOffscreenBuffer`,
`mayAllocateOffscreenBuffer`, the dirty-rect clear-and-union in `drawGestureTrails`, the
`Handler.postDelayed(this, mDrawingParams.mUpdateInterval)` redraw loop, and the `drawPreview`
blit. Its own parts:

- a private static nested `PointerState` holding this pointer's synthetic
  `GestureStrokeDrawingPoints`, its `GestureTrailDrawingPoints`, and the last stroke id seen from
  the tracker (initialised to a value no real stroke id takes, so the first event counts as a down).
- a `SparseArray<PointerState>` keyed by `tracker.mPointerId`, in place of upstream's
  `SparseArray<GestureTrailDrawingPoints>`.
- one `SpringTrailSmoother`, built with `SpringFilter.STIFFNESS` and a damping ratio chosen once in
  the constructor: `SpringFilter.CRITICAL_DAMPING_RATIO` when
  `android.provider.Settings.Global.getFloat(context.getContentResolver(), android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f`,
  else `SpringFilter.DAMPING_RATIO`. Fully qualify `android.provider.Settings` — `Settings` in this
  package means `helium314.keyboard.latin.settings.Settings`.
- one `SmoothedPointSink` field, a lambda that calls `onMoveEvent` on the addressed pointer's
  synthetic stroke.
- `setPreviewPosition(tracker)`: return when `!isPreviewEnabled()`; read the tracker's stroke id and
  `getLastCoordinates`; `elapsedMs = (int)(SystemClock.uptimeMillis() - tracker.getDownTime())`;
  when the stroke id differs from the stored one, call the synthetic stroke's `onDownEvent` and the
  smoother's `onDown` and store the new id, otherwise the smoother's `onMove`; then
  `state.trail.addStroke(state.stroke, tracker.getDownTime())` and `invalidateDrawingView()`.
- `onDeallocateMemory()`: `freeOffscreenBuffer()` and `mSmoother.forgetAll()`.

The elapsed-time base is this pointer's own `getDownTime()`, not upstream's first-down-of-the-batch
clock, and the same base is passed to `addStroke` — self-consistent, and independent per pointer.

- [ ] **Step 2: Swap the two lines in `MainKeyboardView.java`**

Line 103: `private final SpringTrailDrawingPreview mGestureTrailsDrawingPreview;`
Line 204: `mGestureTrailsDrawingPreview = new SpringTrailDrawingPreview(getContext(), mainKeyboardViewAttr);`

The field name does not change, so lines 205, 453 and 479 stay exactly as they are.

- [ ] **Step 3: Verify it compiles**

Run: `./gradlew :app:compileDebugNoMinifyKotlin :app:compileDebugNoMinifyJavaWithJavac`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 4: Verify the footprint in shared and upstream files**

```bash
git diff --stat main -- app/src/main/java/helium314/keyboard/keyboard/MainKeyboardView.java
git diff --stat main -- app/src/main/java/helium314/keyboard/latin/LatinIME.java \
  app/src/main/java/helium314/keyboard/keyboard/internal/GestureTrail*.java \
  app/src/main/java/helium314/keyboard/keyboard/internal/GestureStroke*.java \
  app/src/main/java/helium314/keyboard/swipe/trail/Ribbon*.kt
```

Expected: the first shows `2 insertions(+), 2 deletions(-)`; the second shows **no output at all**.

- [ ] **Step 5: Run the whole suite**

Run: `./gradlew :app:testDebugNoMinifyUnitTest -PskipNetworkTests`
Expected: failures still exactly the 8 known ones — the integration adds no tests and must break none.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/helium314/keyboard/keyboard/internal/SpringTrailDrawingPreview.java \
        app/src/main/java/helium314/keyboard/keyboard/MainKeyboardView.java
git commit -m "feat(swipe): draw the spring-smoothed trail through upstream's renderer"
```

- [ ] **Step 7: Build the installable APK and hand it to Olda**

Run: `./gradlew assembleOptimized`
Expected: BUILD SUCCESSFUL, APK under `app/build/outputs/apk/optimized/`.

- [ ] **Step 8: The device walk — BEFORE any merge or release**

The ribbon was merged and released before anyone saw it move, and undoing that cost two PRs and two
releases. Nothing from this branch is merged, released, or offered for merge until Olda has typed on
it and answered these. Record the answers in
`docs/superpowers/notes/2026-12-08-spring-trail-device-walk.md`, and commit that note.

- [ ] Does it read like SwiftKey's trail — a smooth curve that rounds corners — rather than a
      faceted polyline?
- [ ] **Does typing feel at least as accurate as upstream's trail?** This is the gate. If it does
      not, the 11 dp of spring lag is the first suspect: raise `SpringFilter.STIFFNESS` (the Task 1
      ceiling test then proves the lag went down) before touching anything else.
- [ ] A short, fast flick of two or three letters. The spec asks whether the spring should be
      skipped for these, where the lag could read as the trail falling behind rather than following.
      Answer it here; add the skip only if the phone asks for it.
- [ ] `adb shell dumpsys gfxinfo cz.olda.keyboard.debug framestats` across a swipe, against the same
      measurement on the pre-branch build. **This is the measurement the ribbon never had.** Clean
      frames plus a still-worse feel means the cause was never frame cost but the trail covering the
      keys, and the answer is then `config_gesture_trail_start_width` (10.0dp) and `_end_width`
      (2.5dp) in `res/values/config-common.xml` — not more tuning of the spring. Those are two lines
      in a shared file and so two future merge conflicts; change them only if the phone says so.
- [ ] A light preset, a dark preset, and Material You: the trail follows `ColorType.GESTURE_TRAIL`
      in all three.
- [ ] Gesture trail switched off in settings: nothing is drawn.
- [ ] An abandoned swipe — drag off the edge of the keyboard — leaves no trail behind.
- [ ] Two simultaneous swipes give two independent trails.
- [ ] Is the top of the trail clipped? The offscreen buffer is cropped to a quarter of a keyboard
      height above the keys, which is upstream's own crop, so it should not be — confirm.
