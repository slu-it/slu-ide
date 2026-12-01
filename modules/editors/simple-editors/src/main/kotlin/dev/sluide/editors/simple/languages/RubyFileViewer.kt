package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows Ruby sources (`.rb`, `.rake`, `.gemspec`, `.ru`, `Gemfile`, `Rakefile` and the like, scripts with a `ruby` shebang) with syntax highlighting. */
@Component
class RubyFileViewer :
    CodeFileViewer(
        setOf("rb", "rake", "gemspec", "ru"),
        RSyntaxHighlighter.ruby,
        CommentSyntax.HASH,
        names = setOf("gemfile", "rakefile", "vagrantfile", "podfile", "brewfile", "fastfile", "guardfile"),
        interpreters = setOf("ruby"),
    )
