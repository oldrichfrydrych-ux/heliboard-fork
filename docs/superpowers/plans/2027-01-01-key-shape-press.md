# E1 · Key shape on press, implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** a pressed key changes its corner radius and springs back, when the theme asks for it.

**Architecture:** the radius is a pure function of the scale `KeyMotion` already holds, so there is no second spring.
A key in motion is drawn from its own set of four backgrounds; the resting ones are never touched.

**Spec:** `docs/superpowers/specs/2027-01-01-key-shape-press-design.md`, approved by Olda on 2027-01-01.

## Global constraints

- `null` token, no `keyRadiusDp`, unsupported style, profile `none` or animations off: drawn exactly as before.
- Main keyboard only. No new dependency, permission, duration or curve. `SCHEMA` stays 1.
- New logic in `theming/motion/KeyShape.kt`; `KeyboardView.java` gets one field, its construction and one selection.
- New texts in `strings_tactus.xml`, English and Czech.

## Review focus

- Release overshoot (scale above 1): the shape stays at rest instead of going past it.
- A target larger than half the key's shorter side: the change uses the whole press, not its first part.
- Resting keys drawn in the same frame as a pressed one keep their radius.
- A key released mid-way is already in its normal state while still returning: it must keep its colour and shape path.
- A theme without `keyRadiusDp`: the editor says why the choice is off, instead of offering one that does nothing.

## Tasks

- [x] **1. Token and file.** `FeedbackTokens(pressedRadiusDp: Float? = null)`, `KbTheme.feedback`,
      `"feedback": {"pressedRadius": …}` in `KbThemeFile`, 0 to 64 dp, otherwise unset. Fix the `MotionTokens` KDoc.
      Tests in `KbThemeFileTest`.
- [x] **2. Shape.** `KeyShape.share(scale)`, `KeyShape.radiusPx(scale, restPx, pressedPx, shorterSidePx)` and
      `MovingKeyBackgrounds.of(context, colors)` with `select(key, scale)`. Tests in `KeyShapeTest`.
- [x] **3. Drawing.** `KeyboardView` picks the moving set for a scaled key. Tests on the real keyboard view.
- [x] **4. Editor.** `PressedShape` (unchanged, squarer 2 dp, rounder 24 dp), chips under Motion, texts.
- [x] **5. Whole suite, lint of the changed files, note in `2026-11-27-motion-design.md`.**
