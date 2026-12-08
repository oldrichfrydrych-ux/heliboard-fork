# Ribbon trail — device walk

**Status on 2026-12-08: NOT WALKED.** The branch is built and its unit tests are green, but the
ribbon has never been seen moving under a real finger. `adb devices` is empty — the wireless
debugging pairing from earlier in the day did not survive, and re-pairing needs the code off the
phone's screen. Everything below is open.

Plan: `docs/superpowers/plans/2026-12-08-ribbon-swipe-trail.md`
Spec: `docs/superpowers/specs/2026-12-08-ribbon-swipe-trail-design.md`
Build to install: `app/build/outputs/apk/optimized/TactusKeyboard_4.3-beta2-optimized.apk`
(22 498 671 bytes, built from `9d5c59be`, the commit that made the exit fade — an earlier build
of this branch ends every swipe on the pop that commit removed, so walk this one).
`optimized` installs *over* the existing debug build and keeps its settings, snippets and
dictionaries; it reports itself as `cz.olda.keyboard.debug`, labelled "Tactus keyboard".

## What the unit tests already settle, so the walk need not

Measured on the JVM against a real rasterised bitmap (Robolectric with native graphics):

- the band is continuous along a straight stroke and into a hard right-angle turn — no gap
- nothing sits further from the path than the band's own half-width — no corner bulge
- a slow stroke is measurably wider than a fast one
- no painted pixel is further than half the 10dp ceiling from the centreline — measured on a
  dense, slow, untrimmed stroke where the taper has saturated, and confirmed to be a real guard
  by doubling the half-width and watching the test fail
- the tail is fainter than the head, and the band carries the colour it is handed
- samples older than the linger are dropped, and the buffer stops growing
- the exit lifts the band, dims it as it rises, and then leaves nothing, and the trail stops
  asking to be redrawn

## What only the phone can answer

- [ ] **1. Slow vs fast.** Swipe a long word slowly, then flick a short one. The band's width should
  visibly differ. The unit test proves the numbers differ; whether the difference *reads* as the
  finger's speed is a judgement. Watch for the difference being *smaller* than it ought to be:
  samples arrive about **9.6dp** apart, so `SMOOTHING = 0.22` per sample is roughly a 40dp lag,
  and a two- or three-letter flick never reaches its full narrow width. If slow and fast feel too
  alike, raise `SMOOTHING` towards 0.45 before touching the velocity range.
- [ ] **2. A hard turn.** Something with a sharp direction change. Look for a bulge, a gap, or
  overlap banding at the corner.
- [ ] **3. The theme.** A light preset, a dark preset, and Material You. The ribbon must follow all
  three — it reads one token, `ColorType.GESTURE_TRAIL`, so it should, but confirm.
- [ ] **4. Switched off.** Turn the gesture trail off in settings. Nothing should be drawn.
- [ ] **5. An abandoned swipe.** Start a gesture and drag off the edge of the keyboard. The ribbon
  must still go away — this is the path where `onEndBatchInput` may never fire and the samples
  have to age out on their own.
- [ ] **6. Two fingers.** Two simultaneous swipes should give two independent bands.
- [ ] **7. Is the lift clipped?** **The one measurement the code cannot answer.**
  `DrawingPreviewPlacerView` is added with `addView(view)` and no layout params
  (`MainKeyboardView.java:373`), so its real bounds are unknown until the phone says. The band
  lifts `EXIT_RISE_DP = 28dp` at the end. If the top of the lift is cut off, lower that constant in
  `RibbonGeometry.kt` — **do not resize someone else's view.** Record the value it lands on.
- [ ] **8. Is a curve faceted?** Added by a ruling, not in the original plan. The Hermite
  interpolation pass that upstream runs was dropped: it rewrites the last segment of its
  accumulated arrays on every call, which only works when those arrays are the thing being drawn,
  and `RibbonTrail` owns its own buffer. **That decision stands, but the reason first written
  beside it was backwards.** `GestureStrokeDrawingPoints` thresholds samples at **9.6dp** apart
  (`config_gesture_trail_min_sampling_distance`, `config-common.xml:83`) — about a third of a key
  — and upstream interpolates *because* that is coarse, not in spite of it. So a curve may well
  look faceted; look closely. A consequence of the same number, worth checking in the same swipe:
  `TAIL_TAPER_POINTS = 20` at 9.6dp spacing is a **192dp** taper, so a 100–200dp word swipe may be
  all wedge and never reach full width. If it is, lower `TAIL_TAPER_POINTS` to about 6–8 — do not
  reach for a smoothing pass to fix a taper that is simply too long.
- [ ] **9. A seam between quads?** Also from a ruling. Antialiased quads that share an edge each
  paint about half coverage there, compositing to roughly three quarters rather than full, so a
  faint 1px dip can appear between quads about 10px apart. Geometric coincidence removes the gap
  and the bulge, which is what the spec's anti-goal is about, but not this. Expected to be
  invisible in motion; look anyway.

## Reverting, if it is bad

Upstream's `GestureTrailDrawingPoints`, `GestureTrailsDrawingPreview` and
`GestureTrailDrawingParams` are untouched and still in the tree. Going back is reverting the 13
changed lines in `MainKeyboardView.java` and `LatinIME.java` — the three new files can stay where
they are and simply go unused.
