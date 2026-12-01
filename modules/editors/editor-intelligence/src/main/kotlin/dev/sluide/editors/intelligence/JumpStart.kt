package dev.sluide.editors.intelligence

import dev.sluide.editors.intelligence.binding.DocumentBinding

/** Where a jump that a window-wide popup makes later starts: the focused bound editor when captured (the jump starts from its caret at the time of the jump). */
class JumpStart internal constructor(
    internal val from: DocumentBinding?,
)
