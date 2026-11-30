package dev.sluide.fileviewers

import dev.sluide.fileviewers.highlight.Highlighted
import dev.sluide.fileviewers.highlight.RSyntaxHighlighter
import java.io.File
import java.net.URLClassLoader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

class HighlightersTest {
    @Test
    fun `known languages get the code views' highlighters`() {
        assertSame(RSyntaxHighlighter.json, Highlighters.forLanguage("json"))
        assertSame(RSyntaxHighlighter.xml, Highlighters.forLanguage("xml"))
        assertSame(RSyntaxHighlighter.html, Highlighters.forLanguage("html"))
        assertSame(RSyntaxHighlighter.javaScript, Highlighters.forLanguage("js"))
    }

    @Test
    fun `the named highlighters are those of their languages`() {
        val named =
            mapOf(
                "json" to Highlighters.json,
                "xml" to Highlighters.xml,
                "html" to Highlighters.html,
                "markdown" to Highlighters.markdown,
                "mermaid" to Highlighters.mermaid,
                "plantuml" to Highlighters.plantuml,
                "puml" to Highlighters.plantuml,
                "bicep" to Highlighters.bicep,
                "groovy" to Highlighters.groovy,
                "kotlin" to Highlighters.kotlin,
            )
        for ((language, highlighter) in named) assertSame(Highlighters.forLanguage(language), highlighter, language)
        assertSame(RSyntaxHighlighter.cookies, Highlighters.cookies)
        assertSame(RSyntaxHighlighter.pem, Highlighters.pem)
    }

    @Test
    fun `the core highlighters are the code views' shared instances`() {
        val core =
            mapOf(
                "java" to (CoreHighlighters.java to RSyntaxHighlighter.java),
                "c" to (CoreHighlighters.c to RSyntaxHighlighter.c),
                "cpp" to (CoreHighlighters.cpp to RSyntaxHighlighter.cpp),
                "csharp" to (CoreHighlighters.csharp to RSyntaxHighlighter.csharp),
                "go" to (CoreHighlighters.go to RSyntaxHighlighter.go),
                "goMod" to (CoreHighlighters.goMod to RSyntaxHighlighter.goMod),
                "rust" to (CoreHighlighters.rust to RSyntaxHighlighter.rust),
                "d" to (CoreHighlighters.d to RSyntaxHighlighter.d),
                "scala" to (CoreHighlighters.scala to RSyntaxHighlighter.scala),
                "dart" to (CoreHighlighters.dart to RSyntaxHighlighter.dart),
                "visualBasic" to (CoreHighlighters.visualBasic to RSyntaxHighlighter.visualBasic),
                "pascal" to (CoreHighlighters.pascal to RSyntaxHighlighter.pascal),
                "fortran" to (CoreHighlighters.fortran to RSyntaxHighlighter.fortran),
                "assembler" to (CoreHighlighters.assembler to RSyntaxHighlighter.assembler),
                "vhdl" to (CoreHighlighters.vhdl to RSyntaxHighlighter.vhdl),
                "kotlin" to (CoreHighlighters.kotlin to RSyntaxHighlighter.kotlin),
                "groovy" to (CoreHighlighters.groovy to RSyntaxHighlighter.groovy),
                "python" to (CoreHighlighters.python to RSyntaxHighlighter.python),
                "ruby" to (CoreHighlighters.ruby to RSyntaxHighlighter.ruby),
                "php" to (CoreHighlighters.php to RSyntaxHighlighter.php),
                "perl" to (CoreHighlighters.perl to RSyntaxHighlighter.perl),
                "lua" to (CoreHighlighters.lua to RSyntaxHighlighter.lua),
                "clojure" to (CoreHighlighters.clojure to RSyntaxHighlighter.clojure),
                "lisp" to (CoreHighlighters.lisp to RSyntaxHighlighter.lisp),
                "tcl" to (CoreHighlighters.tcl to RSyntaxHighlighter.tcl),
                "batch" to (CoreHighlighters.batch to RSyntaxHighlighter.batch),
                "sql" to (CoreHighlighters.sql to RSyntaxHighlighter.sql),
                "shell" to (CoreHighlighters.shell to RSyntaxHighlighter.shell),
                "powerShell" to (CoreHighlighters.powerShell to RSyntaxHighlighter.powerShell),
                "javaScript" to (CoreHighlighters.javaScript to RSyntaxHighlighter.javaScript),
                "javaScriptReact" to (CoreHighlighters.javaScriptReact to RSyntaxHighlighter.javaScriptReact),
                "typeScript" to (CoreHighlighters.typeScript to RSyntaxHighlighter.typeScript),
                "typeScriptReact" to (CoreHighlighters.typeScriptReact to RSyntaxHighlighter.typeScriptReact),
                "json" to (CoreHighlighters.json to RSyntaxHighlighter.json),
                "xml" to (CoreHighlighters.xml to RSyntaxHighlighter.xml),
                "html" to (CoreHighlighters.html to RSyntaxHighlighter.html),
                "protobuf" to (CoreHighlighters.protobuf to RSyntaxHighlighter.protobuf),
                "latex" to (CoreHighlighters.latex to RSyntaxHighlighter.latex),
                "handlebars" to (CoreHighlighters.handlebars to RSyntaxHighlighter.handlebars),
                "jsp" to (CoreHighlighters.jsp to RSyntaxHighlighter.jsp),
                "dtd" to (CoreHighlighters.dtd to RSyntaxHighlighter.dtd),
                "htaccess" to (CoreHighlighters.htaccess to RSyntaxHighlighter.htaccess),
                "singleFileComponent" to
                    (CoreHighlighters.singleFileComponent to RSyntaxHighlighter.singleFileComponent),
                "css" to (CoreHighlighters.css to RSyntaxHighlighter.css),
                "less" to (CoreHighlighters.less to RSyntaxHighlighter.less),
                "scss" to (CoreHighlighters.scss to RSyntaxHighlighter.scss),
                "sass" to (CoreHighlighters.sass to RSyntaxHighlighter.sass),
                "yaml" to (CoreHighlighters.yaml to RSyntaxHighlighter.yaml),
                "dockerfile" to (CoreHighlighters.dockerfile to RSyntaxHighlighter.dockerfile),
                "makefile" to (CoreHighlighters.makefile to RSyntaxHighlighter.makefile),
                "ini" to (CoreHighlighters.ini to RSyntaxHighlighter.ini),
                "properties" to (CoreHighlighters.properties to RSyntaxHighlighter.properties),
                "codeowners" to (CoreHighlighters.codeowners to RSyntaxHighlighter.codeowners),
                "gitattributes" to (CoreHighlighters.gitattributes to RSyntaxHighlighter.gitattributes),
                "mailmap" to (CoreHighlighters.mailmap to RSyntaxHighlighter.mailmap),
                "ignoreFile" to (CoreHighlighters.ignoreFile to RSyntaxHighlighter.ignoreFile),
                "blameIgnoreRevs" to (CoreHighlighters.blameIgnoreRevs to RSyntaxHighlighter.blameIgnoreRevs),
                "sshConfig" to (CoreHighlighters.sshConfig to RSyntaxHighlighter.sshConfig),
                "caddyfile" to (CoreHighlighters.caddyfile to RSyntaxHighlighter.caddyfile),
                "cookies" to (CoreHighlighters.cookies to RSyntaxHighlighter.cookies),
                "env" to (CoreHighlighters.env to RSyntaxHighlighter.env),
                "pem" to (CoreHighlighters.pem to RSyntaxHighlighter.pem),
            )
        for ((name, pair) in core) assertSame(pair.second, pair.first, name)
    }

    @Test
    fun `the language of a fence is its info string's first word, lower case`() {
        assertEquals("ts", Highlighters.fenceLanguage(" TS title=\"x\""))
        assertEquals("", Highlighters.fenceLanguage(""))
    }

    @Test
    fun `a known language highlights`() {
        val json = Highlighted("""{"a": 1}""", Highlighters.forLanguage("json") ?: error("no json"))

        assertEquals(setOf(TokenStyle.PROPERTY), json.stylesOf("\"a\""))
        assertEquals(setOf(TokenStyle.NUMBER), json.stylesOf("1"))
    }

    @Test
    fun `unknown languages have none`() {
        assertNull(Highlighters.forLanguage("cobol"))
        assertNull(Highlighters.forLanguage(""))
    }

    @Test
    fun `the core highlighters may be the first highlighters touched`() {
        // The languages are created on class initialization: a fresh class loader makes CoreHighlighters the first.
        val classPath = System.getProperty("java.class.path").split(File.pathSeparator).map { File(it).toURI().toURL() }
        URLClassLoader(classPath.toTypedArray(), ClassLoader.getPlatformClassLoader()).use { loader ->
            fun valueOf(
                className: String,
                holder: String,
            ): Any? {
                val instance = Class.forName(className, true, loader).getField(holder).get(null)
                return instance.javaClass.getMethod("getGroovy").invoke(instance)
            }

            val groovy = valueOf("dev.sluide.fileviewers.CoreHighlighters", "INSTANCE")

            assertNotNull(groovy)
            assertSame(groovy, valueOf("dev.sluide.fileviewers.highlight.RSyntaxHighlighter", "Companion"))
        }
    }
}
