# 0199. Very long lines: a span budget per line and no soft wrap

- Status: accepted; amends [0130](0130-soft-wrap.md); see [0099](0099-linear-lexing-of-long-lines.md), [0005](0005-syntax-highlighting.md), [0054](0054-keep-source-files-small.md)
- Date: 2026-11-29

## Context
The app froze for good on opening a 2 MiB minified JSON file (one line) and on Minify of a 4 MB JSON file, which makes
one 1.4 MB line. Lexing was not the problem ([ADR 0099](0099-linear-lexing-of-long-lines.md) made it near-linear); a
spike measured the editor:
- **Spans, not length.** RichTextFX creates one `Text` per style span of a paragraph in its `TextFlow`, and `TextFlow`
  lays out its children in quadratic time: 16k nodes 1.0 s, 32k 3.2 s, 64k 12.7 s, and RichTextFX adds a factor of
  3-5 on top. The 2 MiB line has 627,329 spans and never finished (in a UI test it ran out of a 768 MB heap creating
  the `Text` nodes). With one span the real `CodeView` opened 2 MB in 511 ms.
- **Per line in a plain `CodeArea`:** up to 3,000 spans are comfortable (open 1.3 s, caret ~120 ms, typing ~210 ms);
  5,000 spans type in 570 ms, 10,000 in 1.3 s. A 2 MB line whose first N spans are styled and whose rest is one span
  opens in 719 ms with N = 1,000 (typing 343 ms) and in 963 ms with N = 2,000 (typing 404 ms).
- **Every edit lays out the whole paragraph again**, every `Text` of it: at 32k spans one keystroke blocked 11 s,
  and background highlighting's restyle another 9 s.
- **Soft wrap is a second, separate cliff:** wrapping one line takes time quadratic in its characters, even without
  styles: 100 KB 2.6 s, 200 KB 5.7 s, 500 KB 62 s.
- **Overlays add spans too:** find matches, masks, diagnostics underlines and extension layers.
- VS Code stops tokenizing lines over 20,000 characters (`editor.maxTokenizationLineLength`).

## Decision
- **A span budget per line, on the final spans.** `withinSpanBudget` (`code/LongLines.kt`) takes the spans about to
  be set from an offset, adds the styles the touched lines keep before and after them, and keeps the first
  `MAX_SPANS_PER_LINE = 2000` spans of each line as they are; the rest of a line drops every style class but
  `masked` (`capSpansPerLine`, linear in the spans). `masked` is all that hides a `.env` value (transparent text on a
  bar), so dropping it would show a long secret's tail in clear text ([safety.md](../safety.md)); it adds about two
  spans per masked range. Lines within the budget, and restyles that leave every touched line within it, are set
  exactly as before. It runs where the styles reach the area: in `restyleKeepingView`, which every restyle of a code
  view and of `TextAreaEditor` goes through (the first highlighting, background highlighting, masks, find matches,
  error marks, overlay layers), in the display's highlighting (`AreaDisplay.show`) and in the side-by-side diff views
  (`SideBySideDiffView`). So it holds after every layer, not only for the highlighter's tokens. The spans are those of
  the area's own text, which has `\n` for every `\r\n`. 2,000 keeps the measured costs of opening and typing on a
  2 MB line under 1 s and 0.5 s and colours far more than a screen shows of any line.
- **No soft wrap while a line has more than `MAX_WRAP_LINE = 20,000` characters** (`code/LongLineWrap.kt`). The view
  stays unwrapped while the user-wide switch ([ADR 0130](0130-soft-wrap.md)) is on, and the switch stays as the user
  set it (`SoftWrapToggle.held`). While the switch is on, a banner says "Soft wrap is off in this file: line N has M
  characters." (numbers grouped by commas, "1,468,213"). An edit that makes such a line holds wrap off at once, before
  the next layout, measuring only the lines it touched (a paste or Minify into a wrapped view would otherwise lay out
  the line wrapped first). The changes of a multi-change (`applyEdits`, Replace All, and their undo, which reverses
  their order) all arrive after the last one is made, each with the offsets of the text the one before left; whatever
  their order, they leave the text before the smallest offset untouched and the text after the smallest rest behind
  an insertion (counted back from the final length), so the lines between are measured in one pass
  (`longLineTouchedBy`; 40,000 changes take about 8 ms). Once edits pause (300 ms), the whole text is checked again,
  which updates the banner and lets wrap follow the switch again when no line is that long any more. The opened text
  counts as an edit. 20,000 is VS Code's tokenizing limit and well below the 100 KB that wrapping took 2.6 s for.
- **`TextAreaEditor` unwraps too** while a line is that long, without a banner: it always wraps otherwise and is used
  where long lines come in, the file previews of Find in Files and Go to Definition (files up to 2 MiB), Converting,
  value viewers, Read Aloud and Translate.
- **The double layout of `restyleKeepingView` stays**: with the budget, restyling a 2 MB line takes about 200 ms
  in all, so capped lines need no path of their own.

## Consequences
- Measured on the real `CodeView` with the JSON highlighter, 2 MiB on one line: open about 1 s, caret 45-90 ms,
  selecting 35-90 ms, typing about 270-340 ms per key, the background restyle after it 110-200 ms (before: never
  finished). 100 KB of JSON in short lines is unchanged (open about 1 s, typing 60 ms, restyle 35-50 ms) and keeps
  every span. `CodeViewLongLinesUiTest` keeps a 10x margin over these.
- What the user loses: past the first 2,000 spans of a line there is no colour, and find matches, error marks,
  diagnostics underlines and extension layers there do not show (masks of secrets do); the find bar still counts and selects those
  matches. A file with a line over 20,000 characters does not wrap.
- Rejected: **forced wrap** of long lines (measured worse: wrapping is the second cliff); **showing the line
  truncated and read-only** (the file could no longer be edited or saved as it is); **no highlighting at all past
  20,000 characters** (loses the colour of the start of every minified file, which costs nothing with the budget).
- Listed in [../index.md](../index.md); feature pages [soft-wrap.md](../features/soft-wrap.md) and
  [file-viewers.md](../features/file-viewers.md).
