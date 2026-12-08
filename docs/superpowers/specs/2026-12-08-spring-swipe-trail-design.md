# Spring swipe trail — design

**Size: a small change.** One new file, a two-line swap in `MainKeyboardView`, possibly two dimen
values. Supersedes the ribbon trail, which was reverted on 2026-12-08 after one walk on the phone.

## Intent, and why

The ribbon was built, merged, installed and used, and it failed on the phone: it looked like a
wedge rather than a band, and the keyboard felt slower and less accurate. It was reverted the same
day in `7ea2ca61`. What the walk actually taught us is narrower than "the idea was wrong":

- The **lift** — the band flying 28dp upwards at the end — was intrusive and pointless. It was also
  the only reason the renderer could not use an offscreen buffer, because that buffer is cropped to
  a quarter of a keyboard height above the keys.
- The **drawing loop** was ours and was expensive: the whole band rebuilt every frame as one
  antialiased `Path` fill per segment, with the entire overlay invalidated on every incoming
  sample. Upstream instead appends into an offscreen bitmap and repaints only `mDirtyRect`.

So the goal now is the thing Olda asked for after the walk: a trail that **resembles SwiftKey's**
and takes its colour from the keyboard theme — delivered without writing our own drawing loop
again. From the prototype he picked the **spring** variant: the stroke follows the finger through a
damped spring, so it lags slightly, catches up, and smooths its own corners.

## Goals

- The drawn path is spring-smoothed, so corners round off and the tail eases in behind the finger.
- The trail costs no more per frame than upstream's does today.
- Colour continues to come from `ColorType.GESTURE_TRAIL`, which resolves to the theme's accent.
- Upstream's `GestureTrail*.java` files stay untouched, so `git merge upstream/main` stays clean.

## Non-goals

- No lift, no flight into the chosen suggestion, no key highlighting. The first was tried and
  rejected; the other two were anti-goals already.
- No new preference. The existing gesture-trail on/off and fadeout settings keep working.
- No new colour token.
- Not reproducing the prototype's exact taper. The spring is what was chosen; the width curve is
  upstream's and is only retuned if the phone asks for it.

## Anti-goals

Things that would make this a failure even if it ships:

- The keyboard feels slower, or recognition gets worse, in any way attributable to drawing.
- The trail covers the key being crossed badly enough that aiming suffers — the second candidate
  explanation for the lost accuracy, and still unsettled.
- The trail outlives its gesture, or a second finger disturbs the first one's trail.

## Constraints

Verified by reading the code, not assumed:

- `GestureTrailsDrawingPreview` is `public final` — it cannot be subclassed. Its offscreen-buffer
  and dirty-rect handling has to be mirrored in our own class, not inherited.
- `GestureTrailDrawingPoints` and `GestureTrailDrawingParams` are **package-private**. Our class
  must therefore live in `helium314.keyboard.keyboard.internal` — its own new file in upstream's
  package, which is allowed; editing upstream's files is not.
- `GestureStrokeDrawingPoints` is `public final` with a **public constructor** taking
  `GestureStrokeDrawingParams`, and public `onDownEvent(x, y, elapsed)` / `onMoveEvent(...)`. This
  is what makes the whole approach possible: a synthetic stroke of smoothed points can be built and
  handed to `GestureTrailDrawingPoints.addStroke(stroke, downTime)`.
- `GestureStrokeDrawingParams.mMinSamplingDistance` is `final`, read from the theme attribute, and
  is **9.6dp**. Our synthetic stroke is re-sampled at that distance; the spring runs before it, so
  the jitter is gone before sampling and upstream's Hermite pass then interpolates the rest.
- No `INTERNET`. GPL-3.0 notices intact. The `.debug` applicationId stays.

## Approaches

**A — smooth the input, let upstream draw it. Chosen.** A spring filter sits between
`PointerTracker` and a synthetic `GestureStrokeDrawingPoints`; upstream's own
`GestureTrailDrawingPoints` draws it with its own width, fade and dirty-rect machinery. Least new
code, and the per-frame cost is upstream's, already tuned for years on low-end phones. The price is
that the width curve is upstream's model, so the prototype's exact taper is not reproducible.

**B — our own drawing, restructured.** Keep `RibbonGeometry` and `RibbonTrail` with their 32 tests
and rewrite only how they paint: offscreen bitmap, dirty rect, plain round-capped strokes. Full
control of the look, but the performance is ours to get right again — and that is exactly what went
wrong. Rejected for now; `RibbonGeometry` stays in the tree, so B remains open if A looks too plain.

**C — retune upstream's dimens and write nothing.** Cheapest of all, but gives no spring, which is
the one thing that was actually chosen. Dropped.

## The design

One new file, `app/src/main/java/helium314/keyboard/keyboard/internal/SpringTrailDrawingPreview.java`
(or `.kt`), extending `AbstractDrawingPreview`. Per pointer it holds:

- a **spring filter**: position and velocity, stepped toward the latest raw sample each frame.
  Stiffness and damping are this fork's constants, not upstream's. The prototype used stiffness 420
  and damping 0.75; the phone decides the final pair. Under `prefers-reduced-motion` — or Android's
  animator-duration-scale of zero — the spring is critically damped so it does not overshoot.
- a **synthetic `GestureStrokeDrawingPoints`**, fed the spring's output through `onDownEvent` and
  `onMoveEvent`. A new gesture resets it, which also bumps its stroke id, which is what
  `addStroke` uses to tell strokes apart.
- an upstream **`GestureTrailDrawingPoints`**, handed that synthetic stroke.

Drawing mirrors `GestureTrailsDrawingPreview`: an ARGB_8888 offscreen buffer allocated in
`setKeyboardViewGeometry`, freed in `onDeallocateMemory`, the dirty rectangle cleared and reunioned
each frame, and the buffer blitted to the overlay. The redraw loop stops when
`drawGestureTrail` reports nothing left.

`MainKeyboardView` swaps the preview's type and construction — the same two lines the ribbon used,
so the footprint stays at two touched lines in one shared file, and `LatinIME` is not touched at
all this time, because there is no exit animation to trigger.

Colour, width and fade come from the existing theme attributes and
`Settings.getValues().mColors.get(ColorType.GESTURE_TRAIL)`, exactly as upstream reads them.

## What is left to the builder

- The spring constants, and whether the spring runs on its own clock or on the drawing frames.
- Whether `config_gesture_trail_start_width` (10.0dp) and `_end_width` (2.5dp) need retuning once
  the path is smooth. Change them only if the phone says so: it is a two-line edit to a shared
  file, and every such line is a future merge conflict.
- Whether the spring should be skipped entirely for very fast flicks, where the lag could read as
  the trail falling behind rather than following.
- Whether `dumpsys gfxinfo` across a swipe actually shows the frame cost back at upstream's level.
  This is the measurement the ribbon never had, and it is what tells us whether the lost accuracy
  was frame cost or the band covering the keys. If frames are now clean and typing still feels
  less accurate, the cause was occlusion, and the answer is a narrower or more transparent trail.

## Verification

Unit tests can cover the spring filter as pure maths, the way `RibbonGeometry` was: step response,
no overshoot when critically damped, settling. They cannot judge the look or the feel.

The phone decides the rest, and this time the walk comes **before** the merge, not after: does it
read like SwiftKey's trail, does typing feel at least as accurate as upstream's, and does
`gfxinfo` agree.
