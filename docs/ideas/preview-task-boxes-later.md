# Clickable task boxes: ideas left for later

[ADR 0214](../adr/0214-clickable-task-boxes.md) lets a click on a task box in a preview flip it in the source, for
previews that implement `Preview.taskBox` (Markdown and AsciiDoc, both built). Left out:
- **Notebook Markdown cells:** the source of a notebook is the `.ipynb` JSON, not the cell's Markdown. A click would
  need a mapping from a cell's page line to its line within the cell's `source` (a JSON array of strings or one
  string) and an edit of an escaped JSON string (the box's character at an offset in the JSON text, after escapes).
- **Live Preview off:** the rule is strict: a click flips a box only while the page shows the editor's text
  (`pageIsCurrent`). With Live Preview off, the first click makes the source differ from the saved page, so only one
  click works until the file is saved. A possible relaxation: also allow the click while the page's text and the
  editor's differ only in box characters (each difference one character inside `[ ]` of a line the page shows), since
  the page's lines still are the source's then.
