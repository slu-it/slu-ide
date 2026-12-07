# Markdown editing helpers

The source of Markdown files (`.md`, `.markdown`, `.mdx`, any case), in Source and Split mode, has formatting helpers
([ADR 0206](../adr/0206-markdown-editing-helpers.md)). They are a code editor extension of the window
(`MarkdownEditingContribution`); decrypted (confidential) content does not get them. Every action is the user's own
edit: it marks the file as changed, is one undo step and keeps the caret in view. While the editor is read-only or
locked (Read Aloud) the buttons are disabled, the menus say "(not editable)" and the keys do nothing.

## Toolbar
Items of the preview toolbar, after the table of contents toggle and before Read Aloud's controls, shown in Source and
Split mode and hidden in Preview mode, as groups that wrap together in a narrow view: **Bold, Italic, Strikethrough,
Code** | **Heading** (a drop-down: Heading 1 to 6, Paragraph) | **Bullet List, Numbered List, Task List, Quote** |
**Link**. Image and Table buttons join the last group once those helpers exist;
until then they are hidden. The buttons are icon-only, never take the focus (a click leaves it in the text) and have
tooltips that name the key.

## Context menu
After the editor's own items: **Format** with Bold, Italic, Strikethrough, Inline Code, Link, Heading (1 to 6,
Paragraph), Bullet List, Numbered List, Task List, Toggle Task, Quote, Code Block and Horizontal Rule; the keys are
shown next to the items. An **Insert** submenu appears only when it has entries (image or table insertion, pasting an
image).

## Keys
The keys are in [keyboard-shortcuts.md](keyboard-shortcuts.md#markdown-source). On Windows the Shortcut+Alt keys (link,
toggle task, heading levels) are not bound: JavaFX reports AltGr as Ctrl+Alt there, so they would take the characters
AltGr types (`#`, `{`, `@`, `|`). The toolbar and the menus have those actions on every platform, and tooltips and
menus show a key only where it is bound.

## What the actions do
- Inline styles toggle: a selection is wrapped or, when the markers are there already, unwrapped; without a selection
  the word at the caret is used, and without a word `**|**` is inserted. Several lines are handled per line; inline
  code takes a longer backtick run when the text contains backticks.
- Heading level, lists and quote act on all selected lines and toggle off when every line has the style. Toggle Task
  switches `- [ ]` and `- [x]` and turns plain list items and lines into tasks.
- Link makes `[selection](|)`, or `[|]()` without a selection. When the clipboard holds a URL (`http://`, `https://`,
  `mailto:`) it is filled in.
- Pasting a URL over a selected text makes `[selection](url)`. Without a selection, with other text, or when the
  selected text is itself a URL, the editor pastes as usual (the pasted URL replaces the selected one).

## Smart lists
Enter on a bullet, numbered, task or quote line continues it with the same indent and marker (a numbered item gets the
next number, a task continues unchecked); on an empty item it ends the list. Enter with a selection and Shift+Enter are
the editor's own. Tab and Shift+Tab on list items indent or outdent them by one level and renumber; outside lists they
are the editor's own. An open completion popup takes Enter and Tab first. The keys are in
[keyboard-shortcuts.md](keyboard-shortcuts.md#markdown-source).
