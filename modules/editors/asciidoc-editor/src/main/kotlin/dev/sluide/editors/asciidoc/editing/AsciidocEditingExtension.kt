package dev.sluide.editors.asciidoc.editing

private val ASCIIDOC_SUFFIXES = listOf(".adoc", ".asciidoc")

/** Whether [name] is the name of an AsciiDoc file: `.adoc` or `.asciidoc`, in any case. */
internal fun isAsciidocSource(name: String?): Boolean =
    name != null && ASCIIDOC_SUFFIXES.any { name.endsWith(it, ignoreCase = true) }
