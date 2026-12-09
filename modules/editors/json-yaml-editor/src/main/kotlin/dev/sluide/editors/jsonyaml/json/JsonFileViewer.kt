package dev.sluide.editors.jsonyaml.json

import dev.sluide.editors.core.CoreHighlighters
import dev.sluide.editors.core.NamedFileViewer
import dev.sluide.editors.core.isTextFile
import dev.sluide.editors.preview.BuiltPage
import dev.sluide.editors.preview.FoldState
import dev.sluide.editors.preview.LiveUpdate
import dev.sluide.editors.preview.Preview
import dev.sluide.editors.preview.PreviewFileViewer
import dev.sluide.editors.preview.loadPage
import dev.sluide.textediting.CommentSyntax
import javafx.scene.web.WebEngine
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path

/**
 * Shows JSON files (`.json`, `.jsonc`, `.geojson`, Terraform's `.tfstate`, the dotfiles `.babelrc` and `.jshintrc`
 * (a name like that counts as an extension), and Pipenv's `Pipfile.lock`) as highlighted source, the side of the JSON
 * preview ([JsonPreview], ADR 0064) a [PreviewFileViewer] shows. The HTTP client's environment files are claimed by
 * their own viewer by name.
 */
@Component
class JsonFileViewer :
    PreviewFileViewer(
        setOf("json", "jsonc", "geojson", "tfstate", "babelrc", "jshintrc"),
        CoreHighlighters.json,
        JsonPreview,
        CommentSyntax.NONE,
    ),
    NamedFileViewer {
    override val fileNames: Set<String> = setOf("Pipfile.lock")

    override fun opensContent(name: String) = hasExtension(name)

    override fun canOpen(file: Path): Boolean {
        val name = file.fileName?.toString() ?: return false
        val known = matchesExtension(file) || fileNames.any { it.equals(name, ignoreCase = true) }
        return known && Files.isReadable(file) && isTextFile(file)
    }
}

/**
 * The JSON as nested, foldable blocks ([JsonRenderer]), scrolling with the source. Opens side by side with the
 * source, which takes the focus (ADR 0050), so the file can be edited at once. The page's folds are read before it is
 * replaced and passed on, so they survive saving and reloading from disk (a theme change only recolours the page).
 */
internal object JsonPreview : Preview {
    override fun load(
        engine: WebEngine,
        file: Path,
        text: String,
        dark: Boolean,
        root: Path,
    ) = engine.loadPage(build(text, file, dark, root, prepare(engine)).html)

    override val liveUpdate get() = LiveUpdate.MORPH

    /** The folds of the page shown. */
    override fun prepare(engine: WebEngine): Any? = FoldState.read(engine)

    @Suppress("UNCHECKED_CAST")
    override fun build(
        text: String,
        file: Path,
        dark: Boolean,
        root: Path,
        state: Any?,
    ): BuiltPage = JsonRenderer.built(text, dark, state as Set<String>? ?: emptySet())

    override val syncsScroll get() = true

    override val folds get() = true

    override val copiesFormatted get() = true

    override fun formatted(text: String) = JsonText.format(text)
}
