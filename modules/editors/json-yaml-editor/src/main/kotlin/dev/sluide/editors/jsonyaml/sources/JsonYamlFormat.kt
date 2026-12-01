package dev.sluide.editors.jsonyaml.sources

import dev.sluide.editors.intelligence.FormatAction
import dev.sluide.editors.intelligence.FormatRequest
import dev.sluide.editors.intelligence.FormatResult
import dev.sluide.editors.intelligence.FormatSource
import dev.sluide.jsonyaml.FormatIndent
import dev.sluide.jsonyaml.FormatOutcome
import dev.sluide.jsonyaml.FormatScope
import dev.sluide.jsonyaml.JsonDialect
import dev.sluide.jsonyaml.JsonFormat
import dev.sluide.jsonyaml.SortKeys
import dev.sluide.jsonyaml.YamlFormat
import dev.sluide.jsonyaml.jsonDialectOf
import dev.sluide.textediting.IndentStyle
import javafx.scene.control.IndexRange
import java.nio.file.Path

/**
 * Reformat, Minify and Sort Keys of JSON editors (ADR 0198): json-yaml's [JsonFormat] and [SortKeys.json] with the
 * dialect of the file's name, taken at each run, and the editor's indent style.
 */
internal val jsonFormatSource: FormatSource =
    object : FormatSource {
        override val actions get() = listOf(FormatAction.REFORMAT, FormatAction.MINIFY, FormatAction.SORT_KEYS)

        override fun format(
            file: Path,
            action: FormatAction,
            request: FormatRequest,
            cancelled: () -> Boolean,
        ): FormatResult? {
            val dialect = jsonDialectOf(file) ?: JsonDialect.STRICT
            val scope = scopeOf(request.selection)
            val text = request.text
            val caret = request.caret
            return when (action) {
                FormatAction.REFORMAT -> {
                    JsonFormat.reformat(text, dialect, jsonIndentOf(request.indent), scope, caret, cancelled)
                }

                FormatAction.MINIFY -> {
                    JsonFormat.minify(text, dialect, scope, caret, cancelled)
                }

                FormatAction.SORT_KEYS -> {
                    SortKeys.json(text, dialect, scope, caret, cancelled)
                }
            }.toResult()
        }
    }

/** Reformat and Sort Keys of YAML editors (ADR 0198): json-yaml's [YamlFormat] and [SortKeys.yaml]. */
internal val yamlFormatSource: FormatSource =
    object : FormatSource {
        override val actions get() = listOf(FormatAction.REFORMAT, FormatAction.SORT_KEYS)

        override fun format(
            file: Path,
            action: FormatAction,
            request: FormatRequest,
            cancelled: () -> Boolean,
        ): FormatResult? {
            val scope = scopeOf(request.selection)
            return when (action) {
                FormatAction.REFORMAT -> {
                    YamlFormat.reformat(request.text, yamlIndentOf(request.indent), scope, request.caret, cancelled)
                }

                FormatAction.SORT_KEYS -> {
                    SortKeys.yaml(request.text, scope, request.caret, cancelled)
                }

                else -> {
                    FormatOutcome.Refused("YAML has no ${action.verb}.")
                }
            }.toResult()
        }
    }

internal fun jsonIndentOf(style: IndentStyle): FormatIndent = FormatIndent(style.useTabs, style.size)

/** YAML never indents with tabs: a tab style gets as many spaces as a tab is wide. */
internal fun yamlIndentOf(style: IndentStyle): FormatIndent =
    FormatIndent(false, if (style.useTabs) style.tabWidth else style.size)

internal fun scopeOf(selection: IndexRange?): FormatScope? = selection?.let { FormatScope(it.start, it.end) }

internal fun FormatOutcome?.toResult(): FormatResult? =
    when (this) {
        null -> null
        is FormatOutcome.Changed -> FormatResult.Changed(start, end, text, caret)
        FormatOutcome.Unchanged -> FormatResult.Unchanged
        is FormatOutcome.Refused -> FormatResult.Refused(message)
    }
