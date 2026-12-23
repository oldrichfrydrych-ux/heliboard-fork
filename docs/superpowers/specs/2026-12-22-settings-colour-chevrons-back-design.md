# Settings polish: per-section colour, no home chevrons, predictive back — design

**Date:** 2026-12-22
**Status:** approved by Olda, 2026-12-22
**Follows:** `2026-12-21-settings-structure-identity-design.md`, whose home screen this polishes.

## Intent and why

The settings redesign landed and Olda tried it on the phone. Three things he wants changed,
in his words: give the icons some colour so they are easier to tell apart from each other; drop
the arrows, which feel pointless when nothing opens inline; and make the back gesture reveal the
previous screen the way the latest stock Android settings does.

All three are the same complaint the redesign started from, one level finer. The redesign made
rows distinguishable *as groups*. He is asking for them to be distinguishable *as rows*, for the
chrome that distinguishes nothing to go, and for the one interaction he performs most often to
feel like the rest of the phone.

## Goals

- A reader can tell any one of the ten section rows from any other by colour alone, before reading.
- No row carries a chevron that marks nothing.
- Dragging back reveals the previous screen under the one leaving, following the finger, and
  returns if the finger is lifted halfway.

## Non-goals

- New sections, new settings, or any change to what a row opens.
- Touching the keyboard's own theming. This is the settings UI only.
- Colour as the *only* signal: the icon glyph and the row's text still carry it.

## Anti-goals

Things that would make this a failure even if it technically worked:

- Ten colours that stop following the user's theme. The branch's existing rule is that accents
  come from the Material scheme and not from a hex, and that rule is a unit test today.
- A rainbow that reads as decoration rather than as identity.
- Any colour that fails contrast in either light or dark.
- Removing a chevron that was doing work, so a row stops telling you it leaves the screen.

## Constraints

- `minSdk 24`, `targetSdk 37`, Material 3 `1.5.0`, `navigation-compose 2.10.2`,
  `androidx.core:core-ktx 1.20.0`. No new dependency: `androidx.core.graphics.ColorUtils` has the
  colour maths.
- `android:enableOnBackInvokedCallback="true"` is already set on `<application>`, and
  `enableEdgeToEdge()` is already called. The predictive-back opt-in is done.
- Keep honouring the system's transition animation scale, as the current `NavHost` does.
- Fork rule: new behaviour lives in the fork's own files under `settings/sections/`; changes to
  upstream files stay minimal.

## Approaches considered

**Colour, where ten hues come from.** Material You gives roughly three usable hues, not ten, so
they are either fixed or derived.

1. **Derive per section by rotating hue (chosen).** Each section carries a fixed hue shift in
   degrees, applied to `scheme.primary`; saturation and lightness are taken from the scheme so the
   set follows Material You, the user's theme, and light/dark. The colour belongs to the section,
   so moving a section between groups carries its colour with it.
2. **Ten hand-picked colours (rejected).** Most distinguishable and most predictable, but they stop
   following the theme — against the branch's existing rule and against this fork's whole theming
   direction.
3. **Tones of each group's hue (rejected).** Keeps groups legible but three tints of one green are
   harder to tell apart than three hues, which is exactly what was asked for.

**Chevrons.** Removing them everywhere was rejected on a finding: inside the sections the chevron
distinguishes a row that opens a screen from one that opens a dialog in place — on Appearance,
"Theme shape" and "Theme per app" have one and "Colours" and "Style" do not. On the home screen all
ten rows navigate, so there it marks nothing. Remove on the home screen, keep inside sections.

**Back gesture.** The plumbing already exists, so this is a change of look, not of capability: the
pop transitions are already seeked by the gesture, and today they are a flat horizontal slide.
Replace them with the Material forward/backward pattern.

## The design

**Per-section colour.** `SettingsSection` gains a hue shift in degrees, written out per section
rather than computed from list position, so it is stable when the list is reordered. `accentFor`
takes a section instead of a group: it reads `scheme.primary`, converts to HSL, adds the section's
shift, and converts back, keeping saturation and lightness. Ten sections, ten shifts spaced around
the wheel. The tinted circle and the icon keep their current shapes and sizes; only the colour
source changes.

The accent bar under a section's title (`LocalSectionAccent`) becomes that section's colour too, so
the bar matches the icon the user tapped to get there.

**Chevrons.** Drop the trailing chevron from the ten rows the home screen builds. The rows inside
sections, including the reparented ones (dictionaries, layouts, theme editor, gesture data, per-app
themes), keep theirs.

**Back gesture.** The `NavHost`'s four transitions become: entering slides in from the edge and
fades; the screen being covered scales down slightly and fades; coming back, the previous screen
scales back up from its receded size, and the leaving screen slides out to the edge and fades.
Under a drag this reads as the previous screen being revealed beneath the current one, following
the finger, which is what was asked for.

## Left to the builder

- The exact hue spacing, and whether any pair still looks too close once rendered — adjust the
  shifts, not the mechanism.
- The scale factor and fade curve for the back transitions.
- Whether saturation needs a floor, if a user's theme has a near-grey primary that makes all ten
  hues collapse. My call if it comes up: pin a minimum saturation and say so in the code.

## Not covered, and deliberately

Stock also rounds the corners of the leaving screen during the drag and reacts to which edge the
gesture started from. Compose's `NavHost` gives the gesture seeking for free but not those two.
They are out of scope here; if the result feels short of stock, that is where the gap will be.
