package dev.sluide.ide.editors

import dev.sluide.editors.core.DefaultTextFileViewer
import dev.sluide.editors.core.FileViewer
import dev.sluide.editors.core.FileViewers
import dev.sluide.editors.core.SoftWrap
import dev.sluide.editors.jsonyaml.schema.JsonSchemas
import dev.sluide.editors.preview.LivePreview
import dev.sluide.filewatcher.FileWatcher
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.annotation.ClassPathBeanDefinitionScanner
import org.springframework.core.type.filter.AssignableTypeFilter
import org.springframework.core.type.filter.RegexPatternTypeFilter
import java.nio.file.Path

/**
 * The package whose viewers the application's component scan finds: all editor modules (`dev.sluide.editors.*`: the
 * core, the type modules and simple-editors).
 */
private val VIEWER_PACKAGES = arrayOf("dev.sluide.editors")

private val LIBRARY_AND_SETTINGS = Regex("dev\\.sluide\\.editors\\.core\\.(library|settings)\\..*").toPattern()

/**
 * The editors base modules that hold no viewers, only window parts whose beans need the window (`InstallPrompts`, the
 * tabs): the scan leaves them out.
 */
private val NO_VIEWERS = Regex("dev\\.sluide\\.editors\\.(intelligence|area)\\..*").toPattern()

/**
 * The packages of python-editor, typescript-editor, java-editor and rust-editor: besides their viewers they hold the
 * language server parts (specs, installers, updates, settings and their pages), beans that need the settings store,
 * the tool store and a window, and no viewers.
 */
private val SERVER_PACKAGES = Regex("dev\\.sluide\\.editors\\.(python|typescript|java|rust)\\..*").toPattern()

/**
 * Every viewer bean of those packages, found by a component scan as in the application, so that no viewer needs an
 * import here. In the order Spring lists them, which may differ between builds.
 */
internal val allViewers: List<FileViewer> by lazy {
    AnnotationConfigApplicationContext().use { context ->
        // SoftWrap is the window's soft wrap switch, not a viewer, and it needs the project data store, which this
        // scan does not have.
        ClassPathBeanDefinitionScanner(context).apply {
            addExcludeFilter(AssignableTypeFilter(SoftWrap::class.java))
            // LivePreview is the previews' live switch, no viewer, and it needs the project data store as well.
            addExcludeFilter(AssignableTypeFilter(LivePreview::class.java))
            // JsonSchemas is the schema state of the JSON and YAML editors, no viewer, and it needs the project data
            // store.
            addExcludeFilter(AssignableTypeFilter(JsonSchemas::class.java))
            // The library-code extension and the Editor settings page need the settings store, and are no viewers.
            addExcludeFilter(RegexPatternTypeFilter(LIBRARY_AND_SETTINGS))
            addExcludeFilter(RegexPatternTypeFilter(NO_VIEWERS))
            addExcludeFilter { reader, factory ->
                RegexPatternTypeFilter(SERVER_PACKAGES).match(reader, factory) &&
                    !AssignableTypeFilter(FileViewer::class.java).match(reader, factory)
            }
            scan(*VIEWER_PACKAGES)
        }
        // The AsciiDoc viewer's previews watch the included files with the app's FileWatcher, from a module outside
        // the scan; it watches nothing until a view attaches.
        context.register(FileWatcher::class.java)
        context.refresh()
        context.getBeansOfType(FileViewer::class.java).values.toList()
    }
}

/** [FileViewers] over [allViewers] in Spring's order and reversed: the viewers' ranks, not their order, must decide. */
internal fun allViewersInEitherOrder(): List<FileViewers> {
    val fallback = allViewers.filterIsInstance<DefaultTextFileViewer>().single()
    return listOf(allViewers, allViewers.reversed()).map { FileViewers(it, fallback) }
}

/** The simple class name of the viewer [viewers] picks for [file], also for core viewers this package cannot name. */
internal fun viewerNameFor(
    viewers: FileViewers,
    file: Path,
): String? = viewers.viewerFor(file)?.let { it::class.simpleName }
