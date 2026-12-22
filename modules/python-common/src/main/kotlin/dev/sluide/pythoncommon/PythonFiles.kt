package dev.sluide.pythoncommon

import java.nio.file.Path
import java.util.Locale

/** Sources, stubs and windowed scripts; scripts known only by a shebang are not told apart. */
private val SOURCE_EXTENSIONS = setOf("py", "pyi", "pyw")

private fun extensionOf(file: Path): String? {
    val name = file.fileName ?: return null
    return name.toString().substringAfterLast('.', "").lowercase(Locale.ROOT)
}

/** Whether [file] is Python code by its extension (`.py`, `.pyi`, `.pyw`, any case). */
fun isPythonSource(file: Path): Boolean = extensionOf(file) in SOURCE_EXTENSIONS

/** Whether [file] can be run (`.py`, `.pyw`, any case): a stub cannot. */
fun isRunnablePython(file: Path): Boolean = isPythonSource(file) && extensionOf(file) != "pyi"
