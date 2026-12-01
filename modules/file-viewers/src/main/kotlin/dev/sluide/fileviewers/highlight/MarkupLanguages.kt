package dev.sluide.fileviewers.highlight

import dev.sluide.editors.core.SyntaxHighlighter
import dev.sluide.editors.core.TokenStyle
import dev.sluide.editors.core.highlight.FencedCodeHighlighter
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.editors.core.highlight.WebLanguages
import org.fife.ui.rsyntaxtextarea.SyntaxConstants
import org.fife.ui.rsyntaxtextarea.TokenTypes

/**
 * The highlighters of Markdown, MDX, Mermaid and PlantUML (LaTeX and Protobuf are in editor-core, `CoreMarkupLanguages`).
 * Markdown and MDX take the lookup for their fenced code from [MarkdownHighlighters], which has the registry.
 */
internal object MarkupLanguages {
    /**
     * Markdown: headings and bold as keywords, emphasis as type, inline HTML as markup with component names made
     * tags by [WebLanguages.markupTags]. The lexer reports inline and fenced code as preprocessor, shown as string
     * here, and a link's or image's text and target as regex and annotation, both shown as `attribute`. Fenced code
     * with a language that [languages] knows is highlighted as that language ([FencedCodeHighlighter]), and so is
     * front matter at the very start (YAML or TOML, its marker lines as annotations).
     */
    fun markdown(
        languages: (String) -> SyntaxHighlighter?,
        lineRules: List<Regex> = emptyList(),
    ): SyntaxHighlighter =
        FencedCodeHighlighter(
            RSyntaxHighlighter(
                SyntaxConstants.SYNTAX_STYLE_MARKDOWN,
                tokenStyles =
                    mapOf(
                        TokenTypes.PREPROCESSOR to TokenStyle.STRING,
                        TokenTypes.REGEX to TokenStyle.ATTRIBUTE,
                        TokenTypes.ANNOTATION to TokenStyle.ATTRIBUTE,
                    ),
                lineRules = WebLanguages.markupTags + lineRules,
            ),
            languages,
        )

    /** MDX: Markdown with `import`/`export` lines and JSX components, fenced code highlighted by [languages]. */
    fun mdx(languages: (String) -> SyntaxHighlighter?): SyntaxHighlighter =
        markdown(languages, lineRules = listOf(Regex("""^(?<keyword>import|export)\b""")))

    /** Statements of Mermaid's diagrams, the first word of a line. */
    private const val MERMAID_STATEMENTS =
        "classDef|class|style|linkStyle|subgraph|end|direction|click|participant|actor|loop|alt|else|opt|par|" +
            "and|critical|option|break|rect|box|create|destroy|Note|note|activate|deactivate|autonumber|title|" +
            "section|dateFormat|axisFormat|tickInterval|excludes|includes|todayMarker|weekday|state|namespace|" +
            "commit|branch|checkout|switch|merge|cherry-pick|accTitle|accDescr|showData"

    /** After a word: what makes it a node rather than a statement, a shape (`[`, `(`, …) or a link. */
    private const val MERMAID_NODE = """[\w\[({>-]|\s*+[<|}*o]{0,2}(?:--|==|-\.|\.\.|~~)"""

    /**
     * Mermaid diagrams (`.mmd`, ` ```mermaid `), which no lexer knows: line rules on plain text, earlier rules
     * winning, and the diagram type by [MermaidHighlighter].
     * - `%%` comments (only on lines of their own, as in Mermaid), `%%{init: …}%%` directives and the `---` lines
     *   around front matter (annotations);
     * - strings; statements (`subgraph`, `end`, `classDef`, `participant`, …) as keywords when they start a line
     *   and are not followed by a shape or link (then they are node names), a `direction` and a note's side;
     * - links of every diagram (`-->`, `-.->`, `==>`, `<|--`, `..|>`, `||--o{`, `-. text .->`, …) and the arrows of
     *   sequence diagrams (`->>`, `-)`, `-x`, `--x`) as operators, then `|labels|` as strings. Single-dash arrows
     *   need `>` or `)`, or for `-x` a following `name:`, so that hyphens in names stay plain; dots count only in
     *   pairs, so an ellipsis is no link.
     *
     * Known gaps: statements used as node names without a link on their line, and links inside node text
     * (`A[a -- b]`), are styled anyway.
     */
    val mermaid: SyntaxHighlighter =
        MermaidHighlighter(
            RSyntaxHighlighter(
                SyntaxConstants.SYNTAX_STYLE_NONE,
                lineRules =
                    listOf(
                        Regex("""^\s*(?<annotation>%%\{.*}%%)\s*$"""),
                        Regex("""^\s*(?<comment>%%.*)"""),
                        Regex("""^(?<annotation>---)\s*$"""),
                        Regex("""(?<string>"[^"\n]*+")"""),
                        Regex("""^\s*direction\s+(?<keyword>TB|TD|BT|RL|LR)\b"""),
                        Regex("""^\s*(?<keyword>$MERMAID_STATEMENTS)(?!$MERMAID_NODE)"""),
                        Regex("""^\s*[Nn]ote\s+(?<keyword>right of|left of|over)\b"""),
                        Regex("""(?<![-.=<])(?<operator>--?x)(?=\s*+\w++\s*+:)"""),
                        Regex(
                            """(?<operator>(?:<<|<\|?|[}|][|o]|(?<!\w)[ox*])?""" +
                                """(?:--+|==+|-\.+-|(?<!\.)\.\.(?!\.)|~~~+)""" +
                                """(?:>>|\|>|>|[|o][|{]|[ox](?!\w)|[)*])?)""",
                        ),
                        Regex("""(?<![-.])(?<operator>-\.)(?=\s)"""),
                        Regex("""(?<=\s)(?<operator>\.-+>|\.-+(?=\s))"""),
                        Regex("""(?<operator><<->>|-(?:>>?|\)))"""),
                        Regex("""(?<string>\|[^|\n]++\|)"""),
                    ),
            ),
        )

    /** Statements of PlantUML's diagrams, the first words of a line; those of several words first. */
    private const val PLANTUML_STATEMENTS =
        "left to right direction|top to bottom direction|end note|end fork|end box|end ref|participant|actor|" +
            "boundary|control|entity|database|collections|queue|class|interface|abstract|enum|annotation|package|" +
            "namespace|component|node|folder|frame|cloud|rectangle|state|usecase|object|artifact|card|agent|" +
            "storage|file|person|label|note|hnote|rnote|endnote|alt|elseif|else|opt|loop|par|break|critical|" +
            "group|box|ref|endlegend|endwhile|endif|endfork|endswitch|end|activate|deactivate|return|autonumber|" +
            "title|header|footer|legend|skinparam|hide|show|start|stop|if|then|while|repeat|fork|split|detach|" +
            "kill|switch|case|backward|newpage"

    /** A head on the left of an arrow that a single dash may follow: `<`, `<<`, `<|`, and after a blank `\` or `/`. */
    private const val PLANTUML_LEFT = """(?:<<|<\||<|(?<=\s)(?:\\\\?|//?))"""

    /** A head that needs two dashes or a head on the right: `*`, `+`, `o`, `x`, … (`x-ray` is no arrow). */
    private const val PLANTUML_LEFT_STRONG = """(?:(?<!\w)[ox]|[*+#^}{])"""

    /** A head on the right of an arrow with a single dash or two dots (`>`, `>>`, `|>`; `\` and `/` end a word). */
    private const val PLANTUML_RIGHT = """(?:>>?|\|>|(?:\\\\?|//?)(?=\s|$))"""

    /**
     * An arrow's line: dashes with an optional `[#red]` or direction word in them (`-[#red]-`, `-up-`), or two dots.
     * No arrow starts inside a run of dashes, and a bracket's text ends at the next bracket (both keep long lines
     * of dashes or brackets from taking quadratic time).
     */
    private const val PLANTUML_BODY =
        """(?:(?<!-)-(?:\[[^\]\[\n]*+]|(?:up|down|left|right|u|d|l|r)(?=[-.]))?-*+|(?<!\.)\.\.(?!\.))"""

    /** At least two dashes or two dots. */
    private const val PLANTUML_DOUBLE = """(?:(?<!-)--++|(?<!\.)\.\.(?!\.))"""

    /**
     * PlantUML diagrams (`.puml`, ` ```plantuml `, ` ```puml `), which no lexer knows: line rules on plain text,
     * earlier rules winning, and `/' … '/` block comments over lines by [PlantUmlHighlighter].
     * - `'` comments, only when `'` starts the line (after blanks; later it is text, as in a label), and block
     *   comments;
     * - `@startuml`, `@enduml` and every `@start…`/`@end…` marker as keywords, a name after them stays plain;
     * - preprocessor directives (`!include`, `!define`, `!theme`, …: the word with its `!`) as annotations;
     * - strings in double quotes; statements ([PLANTUML_STATEMENTS]) as keywords when they start a line and no
     *   longer word does (`classic` is no `class`);
     * - arrows as operators: dashes or two dots with an optional `[#red]` or direction word (`-up->`) and a head on
     *   either side (`<|--`, `*--`, `o--`, `-->`, `->>`, `-\\`, `-/`, `..>`, `<->`), and plain `--`, `..`, `--*`,
     *   `--o`. A single dash needs a head on the right, or `<`, `\`, `/` on the left; a left `*`, `o`, `x`, … needs
     *   two dashes or a right head, so that hyphens in names (`x-ray`, `C++-style`) stay plain.
     *
     * Known gaps: a statement word used as a name at the start of a line (`end -> B`) is a keyword, and words like
     * `then` count only first on their line; a `/'` inside a string or a label starts a block comment; arrows
     * without a head that have a colour or direction (`-[#red]-`, `-up-`), `...>`, a head `x` or `o` on the right
     * of a single dash (`->x`) are not or only partly marked; the one-dash class links `A *- B` and `A o- B` stay
     * plain; a URL in a label ending in `-/` (`http://x/y-/`) marks that `-/`; `$var` assignments, the arguments of
     * `!` lines, skinparam settings and the content of JSON, YAML, salt, gantt and mindmap diagrams are plain.
     */
    val plantuml: SyntaxHighlighter =
        PlantUmlHighlighter(
            RSyntaxHighlighter(
                SyntaxConstants.SYNTAX_STYLE_NONE,
                lineRules =
                    listOf(
                        Regex("""^\s*+(?<comment>'.*)"""),
                        Regex("""^\s*+(?<annotation>![a-z_]++)"""),
                        Regex("""^\s*+(?<keyword>@(?:start|end)\w++)"""),
                        Regex("""(?<string>"[^"\n]*+")"""),
                        Regex("""^\s*+(?<keyword>$PLANTUML_STATEMENTS)(?!\w)"""),
                        Regex(
                            """(?<operator>$PLANTUML_LEFT$PLANTUML_BODY$PLANTUML_RIGHT?|""" +
                                """$PLANTUML_LEFT_STRONG$PLANTUML_DOUBLE$PLANTUML_RIGHT?|""" +
                                """(?:$PLANTUML_LEFT|$PLANTUML_LEFT_STRONG)?$PLANTUML_BODY$PLANTUML_RIGHT)""",
                        ),
                        Regex("""(?<operator>$PLANTUML_DOUBLE(?:[*o+#^x}{](?!\w))?)"""),
                    ),
            ),
        )
}
