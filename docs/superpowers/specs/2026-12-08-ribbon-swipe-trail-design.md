# Ribbon swipe trail — design

**Size: a small change.** One new file plus a small pure-maths companion, four lines in
`MainKeyboardView.java`, one line in `LatinIME.java`. No new strings, no new colour tokens, no new
settings.

## Intent and the why

Olda rebuilt the swipe-typing visual as a browser prototype, picked the "stuha" (ribbon) variant out
of four, and asked for that look in the app. The prototype is at
`C:\Users\Oldas\AppData\Local\Temp\claude\s\623641440788\scratchpad\stuha.html` and as a Claude
artifact (`RGmVNVJFQx59MJRWQ2FNrQ`, "Swipe psaní stuhou").

The prototype's own criticism of today's trail turned out to be literally what the code does.
`GestureTrailDrawingPoints.getWidth` ramps the stroke from `mTrailStartWidth` to `mTrailEndWidth` by
**age alone**:

```java
// GestureTrailDrawingPoints.java
private static float getWidth(final int elapsedTime, final GestureTrailDrawingParams params) {
    final float deltaWidth = params.mTrailStartWidth - params.mTrailEndWidth;
    return params.mTrailStartWidth - (deltaWidth * elapsedTime) / params.mTrailLingerDuration;
}
```

Velocity never enters. The result is a flat line of uniform thickness that thins only as it dies —
10.0dp down to 2.5dp over a 900ms linger (`config-common.xml:35,90,91` plus
`PREF_GESTURE_TRAIL_FADEOUT_DURATION`, default 800). Each point-pair is drawn as its own
`RoundedLine` path at its own alpha, so the trail is a stack of overlapping lozenges rather than one
band.

The ribbon is a different object: **one tapered band whose width tracks how fast the finger is
moving**, pale at the tail and strong at the head, that lifts off the keys and fades when the finger
leaves.

## Goals

- The ribbon look from the prototype: one continuous band, width from finger velocity, colour ramp
  from pale tail to strong head, round head, a thin highlight along one edge.
- Colour comes from the keyboard theme, always. All 16 presets and Material You keep working with no
  change to the theming code.
- Stay mergeable. The renderer is a new fork file; upstream's three `GestureTrail*.java` are not
  touched at all and stay in the tree.
- Degrade to something correct, not to nothing, if the gesture-end signal never arrives.

## Non-goals

- **The ribbon does not reach the chosen suggestion.** Olda chose this explicitly on 2026-12-08 over
  the full prototype ending. It needs the suggestion strip's live geometry and the decoder's result
  at the right moment, and it is a clean later addition on top of this design, not a rewrite.
- **No key highlighting.** The prototype tints the keys the finger crosses. Olda rejected that in so
  many words: *"nepodkresluj klávesy přes které přejedu"*. It is not in this design and must not
  arrive by accident.
- No "classic trail / ribbon" preference. See Constraints for why.
- No change to gesture *recognition*, sampling, or the decoder. This is drawing only.
- No new colour token, and no edit to `Colors.kt`.

## Anti-goals

Failures even if it technically works:

- **The ribbon hides the letters.** It is drawn on an overlay above the keyboard, so it covers key
  labels. Today's trail is at most 10.0dp wide; the ribbon must never exceed that, or a slow
  deliberate swipe will blank out the row it crosses.
- **Jank.** Gesture typing is the one place where a dropped frame is felt directly under the finger.
  A renderer that allocates per frame, or recomputes the whole band when it does not have to, is a
  failure even if it looks right in a screenshot.
- **Seams and bulges.** The reason for a quad strip rather than a stack of round-cap strokes: on a
  hard turn a stack of strokes bulges at the corner and shows overlap bands at low alpha.
- **The trail outliving the gesture.** If the exit animation misses its signal and the ribbon sticks
  on screen, that is worse than today's behaviour.

## Constraints

- **No edits to upstream's `GestureTrail*.java`.** The rule: new features live in their own
  files so `git merge upstream/main` stays clean. Verified: everything the renderer needs is already
  `public` —
  - `PointerTracker.getGestureStrokeDrawingPoints()` (`PointerTracker.java:502`)
  - `PointerTracker.getDownTime()` (`:510`)
  - `GestureStrokeDrawingPoints.appendPreviewStroke(eventTimes, x, y, types)` (`:83`)
  - `GestureStrokeDrawingPoints.getGestureStrokeId()` (`:45`)
  - `GestureStrokeDrawingPoints.interpolateStrokeAndReturnStartIndexOfLastSegment(…)` (`:114`)
  - `ResizableIntArray` is `public` in `helium314.keyboard.latin.common`
- **`GestureTrailDrawingParams` is package-private.** The fork class cannot use it and must read the
  `MainKeyboardView` styleable attributes itself.
- **No new user-visible string.** A preference would need the string in `values/` *and* in `-rGB`,
  `-rAU`, `-rCA` and `-rIN`, because the phone's locale list is `[en_CZ, cs_CZ, de_CZ]` and Android
  resolves `en_CZ` to `values-en-rGB`. That trap already shipped a visible bug once this week. Not
  worth it for a toggle nobody will use: reverting to upstream's trail is reverting five lines.
- No `INTERNET`. Nothing here goes near the network.
- Draws on the UI thread, inside `onDraw`. No allocation in the draw path.

## Approaches

**A — a fork-owned `AbstractDrawingPreview` subclass (chosen).** A new class registered on the
`DrawingPreviewPlacerView` in place of `GestureTrailsDrawingPreview`
(`MainKeyboardView.java:204-205`), keeping its own point buffer fed through the public API above.
Upstream's trail classes are untouched and unused.

**B — rewrite `GestureTrailDrawingPoints.drawGestureTrailLocked` in place.** Smallest diff, maybe
60 lines: swap the `RoundedLine` loop for a quad strip and add velocity to `getWidth`. Rejected: it
edits the hot path of an upstream file, so every upstream change to that file conflicts, which is
exactly what the project's mergeability rule exists to prevent.

The argument that B inherits upstream's drawing machinery for free does not hold. That machinery —
an offscreen ARGB_8888 bitmap plus a dirty rect — exists because upstream *accumulates* the trail
into the bitmap segment by segment. A ribbon is one band recomputed whole each frame, so it paints
straight onto the overlay canvas and needs no accumulation buffer. Dropping that buffer also drops
its crop: `mOffscreenHeight = height + 0.25 × height`
(`GestureTrailsDrawingPreview.java:54-57`), which would otherwise clip anything drawn more than a
quarter of a keyboard-height above the keys.

**Dropped without detail:** painting inside `MainKeyboardView.onDraw` (clipped to the keyboard, so
even the lift-off is impossible), and replacing only `GestureTrailDrawingPoints` while keeping
upstream's preview (same upstream edits as B, less isolation).

## The design

### Files

- `app/src/main/java/helium314/keyboard/swipe/trail/RibbonGeometry.kt` — **new.** Pure Kotlin, no
  Android imports. All the maths: velocity → width, age → width and alpha, offset normals, exit
  easing. Unit-tested on the JVM, the way `SwipeScorer` is.
- `app/src/main/java/helium314/keyboard/swipe/trail/RibbonTrailDrawingPreview.kt` — **new.** The
  `AbstractDrawingPreview` subclass: point buffer, `drawPreview`, the self-reinvalidating animation
  loop. Thin; it calls `RibbonGeometry` for every number.
- `app/src/test/java/helium314/keyboard/swipe/trail/RibbonGeometryTest.kt` — **new.**
- `MainKeyboardView.java` — **four lines.** The field type and constructor at `:204-205`, the
  `setPreviewEnabled` call at `:453`, the `setPreviewPosition` call at `:479`, and one new one-line
  public method forwarding the gesture-end signal.
- `LatinIME.java` — **one line** in `onEndBatchInput` (`:1305`), calling that method.

### Where the points come from

`setPreviewPosition(tracker)` is already called on every move and on the up event
(`PointerTracker.java:809` and `:1130`). The renderer does what
`GestureTrailDrawingPoints.addStroke` does: `appendPreviewStroke` into its own three
`ResizableIntArray`s (x, y, event time), then
`interpolateStrokeAndReturnStartIndexOfLastSegment` to fill in the Hermite-interpolated points, and
on a new `getGestureStrokeId()` it decays the previous stroke's event times against the new
`getDownTime()`. Multiple pointers each get their own buffer, keyed by `tracker.mPointerId`, as
upstream does.

Event times are already captured, so velocity needs nothing new recorded.

### The band

A quad strip, not a stack of strokes. For each buffered point the renderer computes a unit normal
from its neighbours, and each adjacent pair of points becomes a four-sided path whose corners sit on
the offset edges. Neighbouring quads therefore share an edge exactly: no seam, no bulge on a hard
turn, and the silhouette tapers cleanly. This is the prototype's `ribbon()` function, ported.

On top of the band, a single polyline at ~62% of the half-width along one edge, stroked thin at low
alpha — the "lift" that makes the band read as a ribbon rather than a filled shape. A circle
at the head.

### Width

Width is the product of three factors, in `RibbonGeometry`:

- **Velocity**, smoothed. Per-point speed in dp/ms from consecutive points and their event times,
  low-pass filtered so a single jittery sample cannot spike the band. Slow finger → wide, fast →
  narrow.
- **Age**, as `remaining / linger` raised to a power below 1, so the band holds its width for most
  of its life and then gives way quickly.
- **Tail taper**, a ramp over the oldest ~20 points so the band ends in a point rather than a
  chopped-off rectangle.

Starting values, to be tuned on the phone: slow `10.0dp` (deliberately equal to upstream's
`config_gesture_trail_start_width`, so the ribbon is never wider than today's trail), fast `3.5dp`,
velocity saturating around `0.8 dp/ms`, smoothing factor `0.22`, age exponent `0.7`. **The 10.0dp
ceiling is a constraint, not a tuning knob** — see Anti-goals.

### Colour

Always from the keyboard theme, as Olda confirmed. One source: `ColorType.GESTURE_TRAIL`, the same
token upstream uses (`Colors.kt:292`). The pale tail is that colour at reduced alpha, interpolated
to full alpha at the head; the edge highlight is that colour at low alpha. Nothing is read from a
second token, so `Colors.kt`, all 16 presets, `DynamicColors` and the day/night split need no change
whatsoever.

### The exit, when the finger lifts

**Upstream gives no "gesture ended" signal.** `sInGesture` is a private static on `PointerTracker`
(`:125`) with no public accessor, and `AbstractDrawingPreview` is told only about positions. Idle
detection was considered and rejected: a deliberate pause on a letter sends no move events, so the
ribbon would start draining with the finger still down.

So the signal is taken from where the gesture definitively ends: one line in
`LatinIME.onEndBatchInput` (`:1305`), forwarded through one new one-line method on
`MainKeyboardView`.

On that signal the renderer stops accepting points and runs an exit over roughly 220ms: the whole
band lifts by about 28dp with an ease-out, widths shrink toward zero, alpha goes to zero, and the
buffer is cleared. It rises into the suggestion-strip area and dies there — it does **not** aim at
any particular word.

**If the signal never arrives** — a cancelled gesture, a path that bypasses `onEndBatchInput` — the
points still age out against the existing linger duration and the ribbon disappears exactly as
today's trail does. The exit animation is an improvement on a correct baseline, never a dependency.

### Settings honoured

Both existing ones, unchanged: `PREF_GESTURE_PREVIEW_TRAIL` turns the whole thing off via
`setPreviewEnabled`, and `PREF_GESTURE_TRAIL_FADEOUT_DURATION` (default 800ms) sets the linger.
`config_gesture_trail_update_interval` (20ms) paces the animation loop.

`gestureTrailBodyRatio` (100) and `gestureTrailShadowRatio` (-1, i.e. off) are read and ignored: the
first is a no-op at its configured value and the second is a feature the ribbon replaces with its
edge highlight. Noted here so a future reader does not think they were missed.

## What is left to the builder

- **Verify on the phone that the overlay is actually big enough to draw 28dp above the keyboard.**
  `DrawingPreviewPlacerView` is added with `addView(view)` and no layout params
  (`MainKeyboardView.java:373`), so its measured bounds are not obvious from reading the code.
  Upstream's trail already draws into a 25%-of-keyboard-height band above the keys, so there is
  room, but the exact ceiling is an on-device measurement, not a deduction. If 28dp does not fit,
  reduce the rise rather than resizing someone else's view.
- The tuning numbers above. They are a starting point derived from the prototype's canvas units; the
  phone is the authority. The 10.0dp ceiling is not negotiable.
- Whether the interpolation pass is worth keeping. Upstream interpolates because a stack of discrete
  lozenges looks chunky; a quad strip over raw samples may already be smooth enough, in which case
  dropping the Hermite pass saves work every frame. Measure before deciding.
- Buffer trimming. The prototype caps at 900 points and drops 300 at a time. The app should trim
  points older than the linger duration instead, so a long slow gesture cannot grow the arrays
  without bound.

## Verification

- `RibbonGeometryTest` on the JVM: velocity → width across the saturation range, age → width and
  alpha at the ends and the middle, offset normals on a straight run and a right-angle turn, exit
  easing at t=0, mid, and end. These are the cases that can be wrong without being visible in a
  screenshot.
- `./gradlew :app:testDebugNoMinifyUnitTest` — baseline is **8 known pre-existing failures, not
  zero**.
- `./gradlew assembleOptimized`, installed on the phone (OnePlus CPH2493, Android 16), then by hand:
  a slow swipe and a fast swipe to see the width differ; a hard turn to check for a bulge; a
  dark-theme and a light-theme preset plus Material You to confirm the colour follows; the trail
  switched off in settings; a swipe abandoned off the edge of the keyboard, to confirm the ribbon
  still goes away without the end signal.
