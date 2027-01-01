# Toolbar, panels and the snippet editor

**Why.** The UI audit found the toolbar scrolling sideways through twelve look-alike icons, panels
that each close in another way, a clipboard that forgets after ten minutes and deletes for good on
a swipe, two visible snippets at a time, and a snippet editor that asks for `{input=default:Label}`
to be typed by hand. Olda saw the pictures and approved them on 2026-12-31.

## What is built

- **Toolbar.** Six places plus More, nothing scrolls: Undo, Clipboard, Snippets, Edit text, Paste,
  Settings. A toolbar somebody has arranged keeps their first six. A toolbar that still is the old
  default gets the new order.
- **More.** A panel with a back arrow, a title, "Edit toolbar" and a grid of four columns with icon
  and name: first the enabled keys that did not fit, then the disabled ones. Holding a key moves it
  to the last place on the toolbar, and the one that was there moves to More.
- **Clipboard.** Back arrow and title in the strip, clear and search at its end; one column of rows
  with the age or "Pinned" under the text. What is removed can be put back for six seconds. Clips
  are kept for a day unless the user chose otherwise.
- **Snippets.** Back arrow, folders and New in the strip; four rows at the usual keyboard height; a
  pencil in each row opens that snippet in the editor.
- **Edit text.** With nothing selected it offers Word, Sentence, All and Paste, and with a selection
  it offers Copy next to the edits it has.
- **Snippet editor.** A full screen: abbreviation, text with placeholders drawn as chips that are
  deleted whole, six buttons that put placeholders in, a live preview, and the rest folded away. The
  stored text does not change, `{…}` stays what it was.

## Limits

No `INTERNET`. New code in its own files, new strings in `strings_tactus.xml`. Hooks go next to
hooks the fork already has.

## Approaches

1. **Panels as modes of `KeyboardState`, beside the snippets panel** (chosen). Insets, one-handed
   layout, reloading and the way back come for free, and the hooks are lines next to existing ones.
2. A view laid over the whole input view. Fewer hooks, but it has to repeat the insets, the
   one-handed layout and the closing by hand.
3. A dialog window for More. Nothing to hook, but it takes the focus and does not move with a
   floating keyboard.

The chips are a `VisualTransformation` over the raw text rather than a model of text and chips:
nothing has to be converted when loading and saving, so an existing snippet cannot be damaged.

## Calls made while writing this

- The clipboard keeps its bottom row (space, enter, backspace), because several clips are often
  pasted in a row. The snippets panel loses it: a tap there inserts and closes.
- "Clear" stays next to the search and can be taken back as well.
- What was removed leaves the database at once; only its file waits for the six seconds.
