package dev.sluide.editors.toml

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/**
 * Shows TOML: `.toml` files, Pipenv's `Pipfile` and the TOML lock files `uv.lock`, `poetry.lock`, `pdm.lock` and
 * `Cargo.lock`.
 */
@Component
class TomlFileViewer :
    CodeFileViewer(
        setOf("toml"),
        CoreHighlighters.toml,
        CommentSyntax.HASH,
        names = setOf("uv.lock", "poetry.lock", "pdm.lock", "cargo.lock", "pipfile"),
    )
