package dev.sluide.editors.asciidoc.engine

import java.nio.file.Path

/**
 * What one conversion collects while Asciidoctor runs its extensions and logs on the converting thread. One
 * Asciidoctor instance serves every conversion, so its extensions and log handler find the conversion of their thread
 * in [current].
 */
internal class ConversionContext(
    val root: Path,
    val mainFile: Path,
    val text: String,
) {
    val problems = mutableListOf<AsciidocProblem>()

    companion object {
        private val local = ThreadLocal<ConversionContext?>()

        /** The conversion running on this thread, null outside one. */
        fun current(): ConversionContext? = local.get()

        fun <T> runWith(
            context: ConversionContext,
            block: () -> T,
        ): T {
            local.set(context)
            try {
                return block()
            } finally {
                local.remove()
            }
        }
    }
}
