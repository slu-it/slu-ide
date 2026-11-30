package dev.sluide.encryptedfiles.ui

import dev.sluide.fileviewers.SyntaxHighlighters
import org.springframework.context.annotation.AnnotationConfigApplicationContext

/** The registry of all file-viewers languages, built the way Spring builds it, for the viewers under test. */
internal object TestHighlighters {
    val registry: SyntaxHighlighters by lazy {
        AnnotationConfigApplicationContext()
            .apply {
                scan("dev.sluide.fileviewers.highlight")
                register(SyntaxHighlighters::class.java)
                refresh()
            }.getBean(SyntaxHighlighters::class.java)
    }
}
