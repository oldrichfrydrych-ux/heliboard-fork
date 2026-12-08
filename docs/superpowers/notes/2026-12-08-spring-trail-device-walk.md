# Spring trail — device walk

**Status: NOT WALKED — but merged and released anyway, on Olda's instruction (2026-12-08).**

The plan's gate said nothing ships until these items are answered, because the ribbon was merged and
released before anyone saw it move and undoing that cost two PRs and two releases. Olda chose to
merge and publish `apk-2026-12-08e` first, so the install path is a GitHub release rather than a
local file. The gate therefore did not hold on this branch, and the items below are still open: a
bad answer to item 2 means another revert, not a held branch. Recording that plainly so the next
person reading this does not mistake a release for a verdict.

Plan: `docs/superpowers/plans/2026-12-08-spring-swipe-trail.md`
Spec: `docs/superpowers/specs/2026-12-08-spring-swipe-trail-design.md`
Branch: `feat/spring-swipe-trail`, 4 commits on `main` at `7ea2ca61`.
Build to install: `app/build/outputs/apk/optimized/TactusKeyboard_4.3-beta2-optimized.apk`

## What the unit tests already settle, so the walk need not

19 tests on the JVM, no Android:

- the spring settles on a held target inside 200 ms, and never overshoots when critically damped
- a 300 dp/s word swipe leaves the trail at most **12 dp** behind the finger; measured 8.3 dp
- a 600 dp/s flick at most 24 dp; measured 22.5 dp
- with animations switched off, at most 12 dp; measured 10 dp
- a half-second stall emits at most 16 points and the following events bring it back onto the finger
- two fingers keep independent springs, neither pulled by the other's coordinates
- a second gesture on the same finger restarts at its own down point
- a duplicate event in the same millisecond emits nothing; a *new position* in the same millisecond
  is still chased

## What only the phone can answer

- [ ] **1. Does it read like SwiftKey's trail** — a smooth curve that rounds the corners you turn —
      rather than a faceted polyline? This is the thing that was asked for.
- [ ] **2. Does typing feel at least as accurate as upstream's trail?** The gate. If it does not,
      the ~8 dp of spring lag is the first suspect: raise `SpringFilter.STIFFNESS` and the ceiling
      test in `SpringFilterTest` proves the lag went down. Do that before touching anything else.
- [ ] **3. Does the trail start where you put your finger down?** It should now — it is seeded from
      the real down point, because the keyboard does not tell the trail about the touch until it has
      decided a gesture is happening. If the trail still begins a key or so in, that fix did not take.
- [ ] **4. Does the trail end where you lifted your finger?** **Expected: no, and by design for now.**
      The spring only advances when a touch event arrives, so on lift it stops 8–16 dp short and
      freezes there while it fades. On a two-letter flick that is a quarter of the stroke missing.
      Say whether it reads as wrong. If it does, the fix is a convergence pass on the drawing timer,
      and it was deliberately left out of the first build rather than added blind.
- [ ] **5. A short, fast flick of two or three letters.** The spec asks whether the spring should be
      skipped for these, where the lag could read as the trail falling behind rather than following.
      Answer it here; add the skip only if the phone asks for it.
- [ ] **6. `adb shell dumpsys gfxinfo cz.olda.keyboard.debug framestats` across a swipe**, against
      the same measurement on the pre-branch build. **The measurement the ribbon never had.** The
      per-event cost here is bounded by construction — at most 16 spring steps per touch event, and
      the drawing is upstream's untouched — so clean frames are expected. Clean frames *plus* a
      still-worse feel means the cause was never frame cost but the trail covering the keys, and the
      answer is then `config_gesture_trail_start_width` (10.0dp) and `_end_width` (2.5dp) in
      `res/values/config-common.xml` — not more tuning of the spring. Those are two lines in a
      shared file and so two future merge conflicts; change them only if the phone says so.
- [ ] **7. A light preset, a dark preset, and Material You.** The trail reads one token,
      `ColorType.GESTURE_TRAIL`, so it should follow all three — confirm.
- [ ] **8. Gesture trail switched off in settings.** Nothing should be drawn.
- [ ] **9. An abandoned swipe** — drag off the edge of the keyboard. The trail must still go away.
- [ ] **10. Two simultaneous swipes** give two independent trails.
- [ ] **11. Is the top of the trail clipped?** The offscreen buffer is cropped to a quarter of a
      keyboard height above the keys, which is upstream's own crop, so it should not be — confirm.
- [ ] **12. The shortest fadeout setting.** Settings → gesture typing → trail fadeout, at its
      minimum. A time-base bug found in review made the trail vanish entirely at this setting; it is
      fixed, and this is where that fix shows.

## What the review found, for context

A fresh whole-branch review found one Critical and four Important defects, all in the one file the
plan deliberately left untested — the Java adapter. Four were fixed before this build: the trail
started late and every point was aged by the gesture-recognition delay (so trails were thinner,
fainter, shorter, and invisible at the minimum fadeout); batched touch events left the newest
coordinate unchased, so the spring ran an event behind on fast swipes; critical damping for
animations-off *raised* the lag to 13.8 dp instead of lowering it; and a resting finger lifting
during someone else's swipe held the 20 ms redraw timer open for the whole linger.

Item 4 is the fifth, left in on purpose. Everything else the reviewer raised was a minor and is
recorded in the branch's ledger.
