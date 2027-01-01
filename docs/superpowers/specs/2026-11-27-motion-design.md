# Motion — design

**Date:** 2026-11-27
**Branch:** `feat/motion`, stacked on `feat/advanced-theming` (PR #1, open and green).
**Depends on:** the theming work's `MotionTokens`, `ThemeStore`, `ThemeResolver`, `ThemeSlots`.

## Intent and why

The keyboard currently does not move. HeliBoard animates almost nothing: one fade on the
language-on-spacebar label, one on the alt-code key, one on a fake toast. Everything else —
pressing a key, the letter bubble, the accent row, the suggestion strip, the toolbar, switching to
`?123`, opening emoji — changes state instantly.

Olda's motion prototype (<https://claude.ai/artifact/GAicQNnEsPVCkTAD9vMer2>) is the target, and
his own words for what the press should feel like are: *"it should feel like the key presses down
under my finger and then it rises up — I would say that material expressive 3 and the movement is
built on is what I am after in a keyboard."*

That names the basis, and it is not the basis the prototype is written on. Material 3 Expressive
defines motion by **spring physics** — a damping ratio and a stiffness — rather than by a duration
and an easing curve. A spring responds to how it was interrupted, carries velocity across a
redirection, and settles on its own; a 180 ms cubic-bezier restarts from zero every time. The
prototype's dominant curve, `cubic-bezier(.2,.9,.3,1.3)` with its slight overshoot, is an
approximation of a spring drawn in the one vocabulary CSS had to hand.

**So: M3 Expressive's spring tokens are the authority for how things move, and the prototype is the
authority for what moves, by how much, and in what order.** Where they disagree, M3 wins. This is
a deliberate departure from the prototype's literal numbers and is the single most important thing
to carry through implementation.

## Goals

1. Every one of the prototype's seven keyboard motion families is implemented: key press, letter
   bubble, accent (more-keys) panel, suggestion chips, toolbar, layout switch, emoji/clipboard
   sheet.
2. Motion is driven by the two knobs the prototype exposes and `MotionTokens` already declares —
   `profile` and `durationMultiplier` — resolved per theme like every other token, and both
   settable from the Theme shape screen.
3. The press feels like the key goes down under the finger and springs back up.
4. It can be turned off: by the theme (`profile = "none"`) and by the system accessibility setting
   for removing animations.
5. New code lives in its own package, with hooks of one or two lines at the upstream call sites, so
   `git merge upstream/main` stays cheap.

## Non-goals

- **New theme tokens beyond the two.** *(Changed on 2027-01-01 by Olda's answer R1 in
  `2027-01-01-expressive-elements-assignment.md`: a theme may also set a `feedback` group, starting
  with the radius of a pressed key. See `2027-01-01-key-shape-press-design.md`.)* `MotionTokens` keeps exactly `profile` and
  `durationMultiplier`. The prototype exposes two props and no more; the per-surface values below
  are constants in the motion spec, not knobs. (The ledger's Task-1 finding already recorded that
  the prototype's props map 1:1 onto the existing schema.)
- **The spec doc's Feedback token group** — press effect (scale/ripple/none), key popup on/off,
  haptic strength, key sound. Olda dropped Feedback from v1 during the theming design on
  2026-11-25 and that still holds, so a theme cannot ask for a ripple or for no press effect while
  keeping the rest of the motion. Turning the press squish off means `profile = "none"`, which
  turns everything off. If Feedback is ever wanted, it is a new token group plus its own controls.
- **Gesture trail motion.** The prototype has none and upstream's trail already animates.
- **Emoji/clipboard content animation** — the grids themselves. Only the sheet's entrance.
- **A motion preview in the settings screen.** `ThemePreview` is a static Compose mock; animating it
  is a separate, later question. The controls land; the preview stays still.
- **Changing what any interaction does.** This is appearance only. No timing change may delay a
  keystroke reaching the input connection.

## Anti-goals

Things that would make this a failure even if every animation shipped:

- **Typing feels slower.** The press animation must never gate input. The character is committed on
  touch-down as it is today; the spring is cosmetic and runs behind it.
- **Dropped frames while typing fast.** A fast typist generates several presses per second, each
  with a running spring; a swiped word crosses a dozen keys. If the keyboard stutters, the feature
  is worse than nothing.
- **A key that lags behind the finger.** Going down, the key must be where the finger is. Only the
  release is allowed to be springy. This is why the duration multiplier does not apply to the
  press-down (below).
- **The board re-rising mid-sentence.** `setKeyboard` runs far more often than a layout switch;
  getting this wrong is the most visible defect the feature could ship.
- **Animation that outlives its subject.** A spring still running on a key that no longer exists
  (layout switched, keyboard rebuilt, view detached) is a leak and a crash risk.
- **Scattered edits through upstream classes.** Motion logic inside `KeyboardView`,
  `MainKeyboardView` or `SuggestionStripView` beyond a hook line is a merge cost paid every month.

## Constraints

1. **The keyboard is one canvas.** `KeyboardView.onDrawKeyboard` loops over
   `keyboard.getSortedKeys()` and calls `onDrawKey` for each; there is no view per key and no view
   per row. Anything that moves a key must move it inside that draw. `onDrawKey` is `private`, but
   that does not matter: the scale goes *inside* it, in `KeyboardView` itself, so every subclass
   inherits the behaviour without the method being widened.
2. **There is no per-key alpha.** `KeyDrawParams.mAnimAlpha` is applied only in
   `onDrawKeyTopVisuals`, to the label and icon. The key background is a shared
   `StateListDrawable` drawn by `onDrawKeyBackground` with no alpha path at all. Fading a whole key
   would mean `canvas.saveLayerAlpha` per key per frame — about forty offscreen layers on a layout
   switch. See the per-key fade decision under surfaces 3 and 6.
3. **`setKeyboard` is not a layout-switch signal.** `KeyboardState.setShifted` and
   `updateAlphabetShiftState` call through to `KeyboardSwitcher.SwitchActions.setKeyboard`, which
   calls `keyboardView.setKeyboard(newKeyboard)` with a different `KeyboardElement` per shift mode.
   So every shift press, every auto-capitalisation at a sentence start, every unshift after it, and
   every caret move rebuilds the keyboard. `PopupKeysKeyboardView`, `MoreSuggestionsView` and
   `EmojiPageKeyboardView` also call it, being `KeyboardView` subclasses.
4. **minSdk 21.** No `java.time`, and no API that needs more.
5. **Two draw paths.** With hardware acceleration (the normal case) `onDraw` → `onDrawKeyboard` and
   `drawAllKeys || isHardwareAccelerated` means every key is redrawn each frame. Without it, the
   keyboard renders to `mOffscreenBuffer` and only `mInvalidatedKeys` are repainted, each after its
   own rect is cleared and the background redrawn behind it. Both paths matter; see the overshoot
   note under Key press.
6. **`invalidateKey(key)` dirties only that key's rectangle** (`invalidate(x, y, x+w, y+h)`). A key
   drawn larger than its own rect gets clipped.
7. **No `INTERNET` permission.** Not at risk here, but the rule stands.
8. **GPL-3.0 notices intact** on every new file (`// SPDX-License-Identifier: GPL-3.0-only`).

## Approaches

### Where the press has to live — not a choice

Three ways to squeeze a key were considered:

- **A view per key.** Would make all of this trivial: standard view animation, no draw-path work.
  Rejected — it is a rewrite of the core rendering path, a permanent conflict against every upstream
  change to key layout or drawing, and 40-odd views where there is now one.
- **A floating copy over the real key.** Animate an overlay the way the letter bubble already works,
  leaving `onDraw` untouched. Rejected — it cannot sit correctly under a finger: the real key stays
  full size beneath, and the copy has to match the key's background drawable, borders and label
  exactly or the swap is visible.
- **A spring inside `onDrawKey`.** A spring drives a scale factor; `canvas.scale` around the key's
  centre; each frame invalidates the key. Chosen, because it is the only one that actually moves the
  key the finger is on, and it costs two hook lines.

That settled, two real approaches remained for the engine.

### A — `androidx.dynamicanimation` (chosen)

`SpringAnimation` on view properties for the bubble, accent panel, chips, toolbar and sheet;
`SpringAnimation` on a `FloatValueHolder` for the per-key scale, its update listener invalidating the
key. `SpringForce.setDampingRatio`/`setStiffness` take the same units as the M3 tokens, so the table
below transfers with no conversion.

- **For:** one engine; interruption and velocity hand-off already correct, so a key pressed again
  mid-release continues from where it was instead of snapping; `dynamicanimation:1.0.0` is three
  classes, minSdk 14, and already in the local Gradle cache.
- **Against:** a new dependency, and the spring itself is not unit-testable without a frame clock.

### B — our own spring

About sixty lines: a damped harmonic oscillator with `advance(dt)`. Self-driving inside `onDraw` —
each draw advances by real elapsed time and schedules the next invalidate — and a pure function, so
tests can assert the actual overshoot.

- **For:** no dependency, total control, testable physics.
- **Against:** interruption and velocity hand-off become ours to get right, and the view surfaces
  still need a `Choreographer` runner. Writing an animation engine is a time sink with a known-good
  alternative sitting in the cache.

### Decision

**A.** The fork's own logic is the token layer — which spring each surface gets, the multiplier
maths, the profile switch, the reduced-motion gate — and all of that is testable without a frame
clock. The spring maths underneath should be somebody else's problem. Chosen by Olda on 2026-11-27.

## The motion token model

### The spring table

Taken from the `material3` source on this machine rather than from documentation or community ports,
which contradict each other: `androidx.compose.material3:material3-android:1.5.0-alpha25`,
`commonMain/androidx/compose/material3/tokens/ExpressiveMotionTokens.kt` and
`StandardMotionTokens.kt`, both marked `VERSION: v0_14_0`.

| Role | Expressive | Standard |
|---|---|---|
| Spatial fast | damping 0.6, stiffness 800 | damping 0.9, stiffness 1400 |
| Spatial default | damping 0.8, stiffness 380 | damping 0.9, stiffness 700 |
| Spatial slow | damping 0.8, stiffness 200 | damping 0.9, stiffness 300 |
| Effects fast | damping 1.0, stiffness 3800 | damping 1.0, stiffness 3800 |
| Effects default | damping 1.0, stiffness 1600 | damping 1.0, stiffness 1600 |
| Effects slow | damping 1.0, stiffness 800 | damping 1.0, stiffness 800 |

Per Compose's own documentation of these roles: **spatial** is for anything that changes an element's
shape, size or position, and is allowed to overshoot; **effects** is for colour and opacity and never
overshoots (damping 1.0 is critical damping). The effects springs are identical in both schemes —
only spatial motion differs between Standard and Expressive. That is what makes Expressive
expressive.

### `profile`

`MotionTokens.profile` is a nullable `String`. Accepted values:

| stored value | shown as | meaning |
|---|---|---|
| `"expressive"` | Expressive | the Expressive column. The fork's default. |
| `"standard"` | Standard | the Standard column — same choreography, less bounce. |
| `"none"` | None | no animation at all. The prototype's "Stock HeliBoard" mode. |
| `"soft"` | Expressive | **alias for `"expressive"`.** |
| anything else, or `null` | Expressive | `"expressive"` |

The `"soft"` alias is not decoration: `ShippedThemes` already writes
`MotionTokens(profile = "soft", durationMultiplier = 1.0f)` for Soft Lavender and Soft Night, and
those themes are seeded on Olda's phone today. Implementation must accept it **and** change
`ShippedThemes` to write `"expressive"` going forward, so new installs get the canonical name while
the existing one keeps working.

The spec doc's token table names these three Soft / Stock / Off. **My call:** use Expressive /
Standard / None instead. "Stock" there meant "no animation", but M3's "standard" means "less
bouncy", and having both would make one word mean two things. Olda named Material 3 Expressive
himself, so the M3 vocabulary is the one he already has.

Resolution follows every other token: a new `ThemeResolver.motion(context)` returning the active
theme's `MotionTokens`, falling through to the fork's defaults when the theme is silent or the slot
holds one of upstream's built-ins.

### `durationMultiplier`

A spring has no duration, so the prototype's `calc(180ms * var(--spd))` does not translate directly.
A spring's period goes as 1/√stiffness, so:

```
effectiveStiffness = tokenStiffness / (multiplier * multiplier)
```

Damping ratio is untouched — it sets the *character* (how much bounce), and the multiplier should
change speed without changing character. Multiplier 2.0 therefore divides every stiffness by 4;
0.5 multiplies by 4. Range 0.5–3.0, default 1.0, matching the prototype's prop.

**The press-down spring is exempt.** It uses the effects-fast stiffness of 3800; at multiplier 3.0
that would become 422 and the key would sink over roughly 200 ms, trailing the finger — directly
against the anti-goal. So the multiplier applies to every spring *except* the press-down, which
always runs at full stiffness. Decided by Olda on 2026-11-27, choosing this over flooring the
stiffness at 1600 or applying the multiplier uniformly. `MotionSpec` therefore exposes the
multiplier per role rather than as one global transform, and the test asserting `token / k²` must
assert the exemption too.

**Stagger delays are different again.** A 45 ms delay between siblings is a delay, not a duration,
and scales linearly: `delay = 45ms * index * multiplier`.

### The off switch

A single gate, consulted by every entry point before any animation starts:

```
motion is enabled  ⟺  profile != "none"
                   ∧  Settings.Global.ANIMATOR_DURATION_SCALE != 0
```

`ANIMATOR_DURATION_SCALE == 0` is what Android's "Remove animations" accessibility setting and the
developer-options animation scale both set, and is the platform's equivalent of the prototype's
`@media (prefers-reduced-motion: reduce)` block. **My call, not Olda's:** honouring it is correct
behaviour and costs one read.

When motion is off, animations must be **skipped**, not run at zero duration — no springs created,
no invalidate loops, no listeners. The disabled path must be exactly today's behaviour.

Read it once per keyboard build and cache it, the way `KeyboardView.mCenteredHints` already is; a
`Settings.Global` read per key per frame is not acceptable.

### Setting the knobs

Without controls, nothing in the app can reach either knob: only Soft Lavender and Soft Night carry
a profile, the other four presets leave it null, and every upstream built-in theme — which is what
a fresh install and the default day slot use — has no bundle at all. Goal 4 would be reachable only
by hand-editing stored JSON. `ThemeTokens.kt` says `MotionTokens` is "deliberately absent from the
editor until then: a control that does nothing is worse than no control" — this work is that
"then".

So `ThemeEditorScreen` gains a **Motion** category, below Typography and above Mode:

- **Profile** — three `FilterChip`s, Expressive / Standard / None, in the same shape as the existing
  four-way mode chips. Writes `MotionTokens.profile`.
- **Speed** — a `TokenSlider`, range 0.5–3.0, formatted `"%.2f ×"`, matching the prototype's prop.
  Writes `MotionTokens.durationMultiplier`.

Both go through the screen's existing `save()`, so they call `setThemeNeedsReload()` and are
disabled for a built-in slot exactly like every other token control. New strings:
`theming_category_motion`, `theming_motion_profile`, `theming_motion_expressive`,
`theming_motion_standard`, `theming_motion_none`, `theming_motion_speed`.

## The seven surfaces

Each entry gives: what moves, the spring role, and the hook. Values in parentheses are the
prototype's, for reference.

### 1. Key press — canvas, the hard one

- **What:** the key scales about its own centre to **0.88** on touch-down and back to **1.0** on
  release (prototype `.key.down { transform: scale(.88) }`).
- **Down:** effects-fast numbers — damping **1.0**, stiffness **3800**, never scaled by the
  multiplier. Critically damped, so it arrives fast and stops dead while the finger is held. This is
  the one place the table's "effects" springs are used for a spatial change, and deliberately: the
  requirement is *no wobble under the finger*, which is what damping 1.0 means. (Prototype: 60 ms.)
- **Up:** spatial fast — damping **0.6**, stiffness **800**. Overshoots slightly past full size and
  settles. This is the "rises up". (Prototype: 180 ms with a 1.5 overshoot curve.)

**Which keys squish — only the one under the pointer.** `PointerTracker.setPressedKeyGraphics`
calls `sDrawingProxy.onKeyPressed` for the pressed key *and* for every other shift key when a shift
key is pressed, *and* for the alt-code key plus its siblings while in typing state;
`setReleasedKeyGraphics` mirrors it. Upstream only swaps a drawable state there, so the extra calls
are invisible today — hooked naively they would squish a shift key on the other side of the board.
The `withPreview` flag cannot discriminate: it is `false` for siblings but also `false` for the
primary key during gesture typing and whenever the preview is suppressed for fast typing, which is
exactly when the squish is most wanted.

So the squish gets its **own signal**: `DrawingProxy` gains `onPrimaryKeyPressed(Key)` and
`onPrimaryKeyReleased(Key)`, called from the primary branch of those two `PointerTracker` methods
only — one line each, and a no-op in any implementation that does not animate. This is the one
place the design accepts a new interface method rather than a pure hook, because the alternative is
a `PointerTracker`-side check, which is the scattered edit the anti-goals forbid.

**Suppressed during gesture typing.** `sInGesture` means the gesture trail is the feedback; a
swiped word crosses a dozen keys and would leave a trail of concurrent springs. Skip the squish
while `sInGesture`.

**Capped.** Dragging a finger across keys fires release-then-press per key crossed, so concurrent
springs are possible even without gesture typing. Cap them at **four**; starting a fifth settles
the oldest to its end state immediately.

**Cancellation is already safe.** `cancelKeyTracking`, `onCancelEventInternal` and the long-press
path all route through `setReleasedKeyGraphics`, so a press whose release never arrives normally
still gets one. No extra hook needed.

**The overshoot problem, which must be solved.** The release spring goes *past* 1.0, so for a few
frames the key draws larger than its own rectangle. `invalidateKey` dirties only that rectangle, and
the software path additionally clears and repaints only that rectangle's background. The overshoot
is small — for damping 0.6 the first peak is about 9.5% of the displacement, so roughly scale 1.011,
about one pixel on a 100 px key — but one pixel of clipped or stale paint is visible. The builder
picks one of: expand the invalidated rect by the maximum overshoot while a spring runs (preferred —
precise and cheap), or `invalidateAllKeys()` per frame while any press spring runs (simple, costs a
full repaint per frame for ~200 ms). Clamping the release to 1.0 is **not** an option: it removes
the feature Olda asked for.

**Which views.** The main keyboard and the accent panel both get it — a panel that springs in
beautifully and then has dead keys inside it is worse than no animation. The accent panel's press
path is its own: `PopupKeysKeyboardView.updatePressKeyGraphics` and `updateReleaseKeyGraphics`,
two private one-line methods, which is a cleaner hook than the main board's. Emoji page keys get it
if the hook is equally cheap; `MoreSuggestionsView` does not — it is a list, not a keyboard.

**State lives per `KeyboardView` instance**, not in a static map. `Key` instances are cached and
shared through `UniqueKeysCache`, so a static map keyed by `Key` could collide between the main
board and an open accent panel, which are visible at the same time. Per-instance state removes
the question.

**Background colour on press** stays upstream's instant `StateListDrawable` swap. The prototype
cross-fades it (`background 180ms`), but the pressed colour comes from a drawable state list, not
a value we can spring. Deferred; noted so it is a known difference rather than an oversight.

**Lifetime:** springs are dropped when they settle, when the keyboard is replaced
(`KeyboardView.setKeyboard`), and when the view detaches.

### 2. Letter bubble — a real view, the easy one

`KeyPreviewView` is a `TextView` added to `DrawingPreviewPlacerView`, so it animates with view
properties.

- **In:** scale from **0.55**, translationY from **+12 px**, alpha from 0, pivot at bottom centre
  (`transform-origin: 50% 100%`). Scale and translation on spatial fast; alpha on effects fast.
  (Prototype: `popIn`, 150 ms, 1.4 overshoot.)
- **Out:** alpha to 0 and scale to 0.8, both on effects fast. **My call** — the prototype has no
  exit animation, and an instant disappearance after a springy entrance reads as a glitch.
- **Correction to an earlier draft of this document:** there is no dismiss delay to respect.
  `TimerHandler.postDismissKeyPreview` exists but nothing calls it, and
  `KeyPreviewChoreographer.dismissKeyPreview` sets the view `INVISIBLE` and returns it to the free
  list synchronously. So the exit genuinely adds bubble lifetime after release where today there is
  none. At effects-fast that is roughly 30 ms, which should be invisible to a fast typist — but if
  it reads as lag on the device, the fallback is to drop the exit and keep the instant dismiss.
- **Hooks:** `KeyPreviewChoreographer.showKeyPreview` and `dismissKeyPreview`. The choreographer
  recycles preview views from a free list, so a view handed back mid-animation must have its
  animation cancelled and its scale, translation and alpha reset, or the next key gets a
  half-scaled bubble.

### 3. Accent / more-keys panel — views **and** canvas

This is a correction to an earlier estimate in the ledger, which called the accent stagger EASY.
The panel is a view and animates easily; **the accent keys inside it are canvas-drawn**, because
`PopupKeysKeyboardView` extends `KeyboardView`. The per-key stagger therefore needs the same
draw-path mechanism as the press, at key-index granularity.

- **Container:** scale from **0.7**, alpha from 0, pivot bottom centre, spatial default + effects
  default. (Prototype: `accIn`, 220 ms.)
- **Each key:** translationY from **+10 px**, spatial default, staggered **45 ms × index ×
  multiplier**. (Prototype: `rise`, 260 ms, `:nth-child(2)` delayed 45 ms.) Implemented as a
  per-key Y offset inside the panel's own `onDrawKey`, sharing `KeyMotion` with the press rather
  than duplicating it.
- **No per-key fade.** The prototype fades each accent key in as it rises, but constraint 2 says
  there is no per-key alpha on the canvas and faking it costs an offscreen layer per key per frame.
  The keys rise without fading; the *container's* view alpha fades, which covers all of them at
  once and is free. **My call.** `KeyDrawParams.mAnimAlpha` could fade labels only, later, if the
  rise alone looks bare.
- **Hook:** `PopupKeysKeyboardView.showPopupKeysPanel` (reached from
  `MainKeyboardView.showPopupKeysKeyboard`).

### 4. Suggestion chips — views

- **Each chip:** translationY from **+8 px**, alpha from 0; spatial default + effects default;
  staggered 45 ms × index × multiplier. The prototype staggers only children 2 and 3; generalise to
  every chip, capped so a long strip does not take visibly longer than three chips did.
  (Prototype: `sugA`/`sugB`, 240 ms, `ease-out` — deliberately *not* overshooting. With a spring, 8 px
  at damping 0.8 overshoots by under a pixel, so spatial default is close enough and keeps one rule:
  the profile picks the scheme.)
- **Correction to an earlier draft:** `SuggestionStripView.setSuggestions` does not build the chip
  views. It calls `clear()` (a bare `removeAllViews()`) and then
  `SuggestionStripLayoutHelper.layoutAndReturnStartIndexOfMoreSuggestions`, and the helper owns a
  fixed `ArrayList<TextView> mWordViews` created once and re-added on each refresh — **centre word
  first**, then the others. So child index is not strip position, and the stagger index must be
  strip position. `SuggestionStripLayoutHelper.java` is therefore a hook site too.
- **Care:** this runs on every keystroke. Chips are rebuilt constantly, so animations must be
  cancelled and properties reset on rebuild, and a stagger must never outlast the next update.
  If this reads as noisy while typing, animating only on the strip *appearing* rather than on every
  refresh is the fallback — a judgement to make on the device.

### 5. Toolbar — views

- **Each button:** translationX from **−14 px**, scale from **0.9**, alpha from 0; spatial default +
  effects default; staggered 45 ms × index × multiplier, up to four. (Prototype: `tbIn`, 300 ms,
  delays 45/90/135 ms.)
- **Chevron:** rotation to 180° on spatial default. (Prototype: 280 ms.)
- **Hook:** wherever `SuggestionStripView` toggles the toolbar's visibility; the buttons are built
  once and shown/hidden, so animate on the show.

### 6. Layout switch (`?123` / `abc` / symbols) — canvas

- **What:** the incoming keyboard's rows rise into place, staggered by row: translationY from
  **+12 px**, scale from **0.97**; spatial default; row *r* delayed 45 ms × r × multiplier.
  (Prototype: `flipA`/`flipB`, 280 ms, two rows.) No per-key or per-row fade, for the reason given
  under surface 3 — and here there is no container view to fade either, since the keyboard view
  stays visible throughout.
- **Hook:** `KeyboardView.setKeyboard`, where `mCenteredHints` is already read. Rows are keys
  sharing a `Key.getY()`.
- **When it fires — the rule constraint 3 demands.** Animate only when the layout's **category**
  changes, where category is derived from `KeyboardElement`: alphabet (`isAlphabet`, which covers
  all four shift variants), symbols (`SYMBOLS`, `SYMBOLS_SHIFTED`), number (`isNumberLayout`),
  `DPAD`, emoji, clipboard. So `ALPHABET → SYMBOLS` animates; `ALPHABET → ALPHABET_AUTOMATIC_SHIFTED`
  does not, and neither does `SYMBOLS → SYMBOLS_SHIFTED`, both being shift changes. Also skip: the
  first `setKeyboard` of a session (no previous element), any call where the previous and next
  element are equal — which covers orientation changes and subtype switches — and any view that is
  not the `MainKeyboardView`, since the popup, more-suggestions and emoji-page views all inherit
  this method. **My call**, following from the anti-goal.
- **The outgoing keyboard is not animated out.** The prototype dims and shrinks the old layout
  (`.keys.dim`, scale 0.93, 320 ms) before the new one appears, but `setKeyboard` replaces the
  `Keyboard` object synchronously — the old layout no longer exists to animate. Holding the previous
  frame as a bitmap to cross-fade would mean a second offscreen buffer and a deviation from what
  upstream draws. **My call:** incoming only. This is the one place the result will read as visibly
  simpler than the prototype, and it is the right trade.

### 7. Emoji / clipboard sheet — views, and the dim *is* possible here

Unlike the layout switch, both views exist at once and in the same parent.
`main_keyboard_frame.xml` puts `MainKeyboardView`, the `emoji_palettes` stub and the
`clipboard_history` stub as overlapping siblings inside `KeyboardWrapperView`, with
`strip_container` a sibling *above* that wrapper in a vertical `LinearLayout`. So the prototype's
full choreography works for the keyboard area, and the strips are a separate matter.

- **The sheet** is `emojiPalettesView` or `clipboardHistoryView`: translationY from its own height
  (prototype `translateY(105%)`), alpha from 0; spatial default + effects default. (Prototype:
  360 ms / 200 ms, a mild 1.05 overshoot.)
- **The keyboard behind it** is `MainKeyboardView` alone: scale to **0.93**, alpha to 0, spatial
  default + effects default. (Prototype: `.keys.dim`, 320 ms / 220 ms.)
- **The strips cross-fade in place.** `suggestionStripView`, `emojiTabStrip` and
  `clipboardStripScrollView` live in a different parent above the wrapper, so they cannot ride up
  with the sheet without reparenting. Alpha only, on effects default. **My call** — the alternative
  is restructuring the layout, which is a bigger change to upstream than this whole feature.
- **Closing:** the reverse, and the keyboard must be made visible *before* its spring starts.
- **Hooks:** the flag flipping is in `KeyboardSwitcher`'s private `inner class SwitchActions` —
  `setEmojiKeyboard()` and `setClipboardKeyboard()` there, not the one-line public delegations at
  lines 501/503 — plus `setMainKeyboardFrame` and the toggle path for the return, which is at least
  two sites.
- **Only one flag is deferred.** `keyboardView.isGone = true` must wait for its dim-out to finish;
  every other flag flips synchronously as today, and the sheet is made visible before its spring
  starts rather than after. Two readers must be checked against that one deferral:
  `isShowingEmojiPalettes`, which is `emojiPalettes?.isShown == true`, and
  `KeyboardWrapperView.onLayout`, which reads `visibleKeyboardView` during one-handed mode.

### Explicitly not implemented

The prototype's `fly`, `toastIn` and `pill.bump` keyframes drive its "Added to Do-day Inbox"
demonstration — text flying off to another app's inbox pill with a toast and a counter bump. That is
furniture for a different product, not keyboard motion. Confirmed with Olda on 2026-11-27.
`blink` is the prototype's own text-field caret.

## Code layout

A new package, `app/src/main/java/helium314/keyboard/theming/motion/`:

| File | Holds |
|---|---|
| `MotionSpec.kt` | the two token columns, `profile` resolution incl. the `"soft"` alias, the per-role multiplier maths with the press-down exemption, stagger scaling, the enabled gate. Pure logic — no Android animation types. |
| `MotionSprings.kt` | builds `SpringForce`/`SpringAnimation` for each role from `MotionSpec`; the view helpers (`springIn`, `springOut`, `stagger`) used by surfaces 2–5 and 7. |
| `KeyMotion.kt` | the canvas side: per-key scale and per-key/per-row Y offset, held per `KeyboardView` instance, with the settle-and-drop lifecycle, the four-spring cap and the row grouping. Used by surfaces 1, 3 and 6. |

New dependency in `app/build.gradle.kts`:
`implementation("androidx.dynamicanimation:dynamicanimation:1.0.0")`.

Upstream hooks:

| File | Hook |
|---|---|
| `KeyboardView.java` | `onDrawKey` (scale and Y offset), `setKeyboard` (category check, row stagger, cache the enabled gate, drop springs), detach (drop springs) |
| `DrawingProxy.java` | `onPrimaryKeyPressed(Key)`, `onPrimaryKeyReleased(Key)` — new, no-op by default |
| `PointerTracker.java` | call those two from the primary branch of `setPressedKeyGraphics` / `setReleasedKeyGraphics`, skipping while `sInGesture` |
| `MainKeyboardView.java` | implement the two new proxy methods |
| `PopupKeysKeyboardView.java` | `showPopupKeysPanel`, `updatePressKeyGraphics`, `updateReleaseKeyGraphics` |
| `KeyPreviewChoreographer.java` | `showKeyPreview`, `dismissKeyPreview` |
| `SuggestionStripView.kt` | `setSuggestions`, the toolbar show |
| `SuggestionStripLayoutHelper.java` | the chip stagger, by strip position |
| `KeyboardSwitcher.kt` | `SwitchActions.setEmojiKeyboard`, `SwitchActions.setClipboardKeyboard`, `setMainKeyboardFrame` and the toggle path |
| `ThemeResolver.kt` | a `motion(context)` accessor |
| `ShippedThemes.kt` | `profile = "expressive"` for the Soft pair |
| `ThemeEditorScreen.kt` | the Motion category: profile chips and the speed slider |
| `strings.xml` | the six new strings listed under Setting the knobs |

## Testing

What we wrote is what gets tested; the spring physics is Google's.

- **`MotionSpecTest`** (Robolectric, like the existing theming tests): profile resolution for each
  accepted value, the `"soft"` alias, an unknown string and `null`; the Expressive and Standard
  tables returning the documented numbers; the multiplier giving `token / k²` for every role
  **except** the press-down, which must stay at 3800 at every multiplier; stagger delays scaling
  linearly; the enabled gate off for `"none"`, off for `ANIMATOR_DURATION_SCALE = 0`, on otherwise.
  Note the existing suite's rule: Robolectric does not reset `SharedPreferences` between methods,
  so every test clears the keys it writes in `@BeforeTest`.
- **`KeyMotionTest`**: a pressed key registers state and a released-and-settled key leaves none;
  replacing the keyboard drops everything; the four-spring cap settles the oldest; the row grouping
  puts keys with equal `getY()` in one row and produces one delay step per row.
- **`MotionLayoutSwitchTest`**: the category rule — alphabet→symbols animates, every
  alphabet→alphabet-shifted pair does not, symbols→symbols-shifted does not, same-element does not,
  and no previous element does not.
- **Not tested:** that a spring overshoots, or by how much. That is `dynamicanimation`'s contract.
- **Manual, on the device** — this is a feel feature and the suite cannot judge it. At minimum:
  typing fast with the press animation on; shift and auto-capitalisation mid-sentence (the board
  must not re-rise); the bubble under a fast typist; long-press for accents and tapping one;
  swiping a word; `?123` both ways; emoji and clipboard open and close; one-handed mode with a
  sheet; profile set to each of the three; multiplier at 0.5 and 3.0; Android's "Remove animations"
  on; and the software-rendering path if it can be forced.

## What is left to the builder

- Whether to expand the invalidated rect or repaint all keys during a press (both named above;
  expanding is preferred).
- How the per-key spring state is stored and pooled within a `KeyboardView` — a `Key`-keyed map, an
  array indexed by sorted position, or state on a wrapper.
- Whether the accent panel's per-key rise and the layout switch's per-row rise share one mechanism
  in `KeyMotion` or are two; one is preferred.
- Exact stagger caps (how many chips, how many toolbar buttons) and whether the chip animation runs
  on every strip refresh or only on its appearance.
- Where in `SuggestionStripView` the toolbar show actually happens.
- Whether emoji page keys get the press squish, which depends on how cheap their press path is.
- The order of work. The recommendation, agreed with Olda: the token layer plus the press plus the
  letter bubble first — the felt core and the only risky part — then surfaces 3 to 7 together.
