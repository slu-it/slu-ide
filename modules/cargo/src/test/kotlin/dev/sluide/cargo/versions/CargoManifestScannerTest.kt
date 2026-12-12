package dev.sluide.cargo.versions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.Duration

class CargoManifestScannerTest {
    /** The dependencies as `key crate requirement`, after checking that each offset pair cuts out its requirement. */
    private fun scan(text: String): List<String> =
        CargoManifestScanner.dependencies(text).map {
            assertEquals(it.requirement, text.substring(it.start, it.end), "offsets of ${it.key}")
            "${it.key} ${it.crate} ${it.requirement}"
        }

    private fun ripgrep() =
        javaClass.getResourceAsStream("/manifests/ripgrep.Cargo.toml")!!.readAllBytes().toString(Charsets.UTF_8)

    @Test
    fun `reports the offsets of the requirement between its quotes`() {
        val text = "[dependencies]\nserde = \"1.0\"\n"
        assertEquals(listOf(CrateDependency("serde", "serde", "1.0", 24, 27)), CargoManifestScanner.dependencies(text))
    }

    @Test
    fun `finds nothing in an empty or dependency free manifest`() {
        assertEquals(emptyList<String>(), scan(""))
        assertEquals(emptyList<String>(), scan("[package]\nname = \"x\"\nversion = \"1.0.0\"\nedition = \"2021\"\n"))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "dependencies", "dev-dependencies", "build-dependencies", "dev_dependencies", "build_dependencies",
            "workspace.dependencies", "target.'cfg(unix)'.dependencies", "target.\"cfg(windows)\".dev-dependencies",
            "target.'cfg(all(unix, target_pointer_width = \"64\"))'.build-dependencies",
            "target.x86_64-pc-windows-msvc.dependencies", " dependencies ", "target . 'cfg(unix)' . dependencies",
        ],
    )
    fun `reads a plain entry of each dependencies table`(table: String) {
        assertEquals(listOf("serde serde 1.0"), scan("[$table]\nserde = \"1.0\"\n"))
    }

    @Test
    fun `reads the string forms of an entry`() {
        val text =
            """
            [dependencies]
            a = '1.0'
            "b-b" = "2"
            'c_c' = " 3 "
            d = { version = '4' }
            """.trimIndent()
        assertEquals(listOf("a a 1.0", "b-b b-b 2", "c_c c_c  3 ", "d d 4"), scan(text))
    }

    @Test
    fun `reads an inline table with the version anywhere`() {
        val text =
            """
            [dependencies]
            a = { version = "1.0", features = ["x", "y"] }
            b = { features = ["x", "y"], default-features = false, version = "2.0", optional = true }
            c = {version="3"}
            d = { features = [ "v = \"9\"", "[x]" ], version = "4" }
            """.trimIndent()
        assertEquals(listOf("a a 1.0", "b b 2.0", "c c 3", "d d 4"), scan(text))
    }

    @Test
    fun `reads dotted keys`() {
        val text =
            """
            [dependencies]
            a.version = "1.0"
            a.features = ["x"]
            b.default-features = false
            b.version = "2"
            c.version = "3"
            c.package = "real-c"
            """.trimIndent()
        assertEquals(listOf("a a 1.0", "b b 2", "c real-c 3"), scan(text))
    }

    @Test
    fun `reads per-dependency tables`() {
        val text =
            """
            [dependencies.a]
            version = "1.0"
            features = ["x"]

            [dev-dependencies.b]
            features = ["x"]
            version = "2"

            [target.'cfg(unix)'.dependencies.c]
            version = "3"

            [workspace.dependencies.d]
            version = "4"
            package = "real-d"
            """.trimIndent()
        assertEquals(listOf("a a 1.0", "b b 2", "c c 3", "d real-d 4"), scan(text))
    }

    @Test
    fun `lets package win over the key`() {
        val text =
            """
            [dependencies]
            a = { package = "real-a", version = "1" }
            b = { version = "2", package = 'real-b' }
            """.trimIndent()
        assertEquals(listOf("a real-a 1", "b real-b 2"), scan(text))
    }

    @Test
    fun `skips path, git and registry dependencies in every form`() {
        val text =
            """
            [dependencies]
            a = { version = "1", path = "../a" }
            b = { git = "https://example.com/b", version = "1" }
            c = { version = "1", registry = "internal" }
            d.version = "1"
            d.path = "../d"
            e.path = "../e"
            e.version = "1"
            f = { version = "1" }

            [dependencies.g]
            version = "1"
            path = "../g"

            [dependencies.h]
            git = "https://example.com/h"
            version = "1"

            [dependencies.i]
            registry = "internal"
            version = "1"
            """.trimIndent()
        assertEquals(listOf("f f 1"), scan(text))
    }

    @Test
    fun `skips workspace dependencies and entries without a version`() {
        val text =
            """
            [dependencies]
            a = { workspace = true }
            b = { workspace = true, features = ["x"] }
            c.workspace = true
            d = { features = ["x"] }
            e = { default-features = false }
            f = 5
            g = true
            h = ["1"]
            i = ""
            j = "   "
            k.features = ["x"]

            [dependencies.l]
            workspace = true

            [dependencies.m]
            features = ["x"]

            [dependencies.n]
            version = "1"
            """.trimIndent()
        assertEquals(listOf("n n 1"), scan(text))
    }

    @Test
    fun `skips a version with an escape or in a multi-line string`() {
        val text =
            "[dependencies]\n" +
                "a = \"1\\u002e0\"\n" +
                "b = { version = \"1\\.0\" }\n" +
                "c = \"\"\"1.0\"\"\"\n" +
                "d = '''1.0'''\n" +
                "e = \"5\"\n"
        assertEquals(listOf("e e 5"), scan(text))
    }

    @Test
    fun `ignores tables that only look like dependencies`() {
        val text =
            """
            [package]
            version = "1.0.0"
            [features]
            serde = ["dep:serde"]
            [patch.crates-io]
            foo = "1.0"
            [lib]
            version = "1"
            [[bin]]
            name = "x"
            version = "1"
            [workspace.package]
            version = "1.0.0"
            [workspace.dev-dependencies]
            foo = "1"
            [profile.dependencies]
            foo = "1"
            [target.'cfg(unix)'.dependencies.foo.bar]
            version = "1"
            [dependencies.a.b]
            version = "1"
            [package.metadata.dependencies]
            foo = "1"
            """.trimIndent()
        assertEquals(emptyList<String>(), scan(text))
    }

    @Test
    fun `ignores comments and finds entries beside them`() {
        val text =
            """
            # a = "1"
            [dependencies] # the list
            # b = "2"
            c = "3" # trailing "4"
            d = { version = "5" } # { version = "6" }
              # e = "7"
            f = { version = "8" } # not a comment end }
            g = "9"
            """.trimIndent()
        assertEquals(listOf("c c 3", "d d 5", "f f 8", "g g 9"), scan(text))
    }

    @Test
    fun `keeps a hash inside a string`() {
        assertEquals(listOf("a a 1#x"), scan("[dependencies]\na = \"1#x\"\n"))
    }

    @Test
    fun `does not read a table header out of a multi-line array`() {
        val text =
            """
            [dependencies.a]
            features = [
              "x",
              # [dependencies.skipme]
              "[dependencies.b]",
            ]
            version = "1"

            [dependencies]
            c = { version = "2", features = [
              "y",
            ] }
            d = "3"
            """.trimIndent()
        assertEquals(listOf("a a 1", "c c 2", "d d 3"), scan(text))
    }

    @Test
    fun `finds the right offsets with CRLF line ends`() {
        val text =
            "[dependencies]\r\na = \"1.0\"\r\nb = { version = \"2\" }\r\n\r\n" +
                "[dev-dependencies.c]\r\nversion = \"3\"\r\n"
        assertEquals(listOf("a a 1.0", "b b 2", "c c 3"), scan(text))
    }

    @Test
    fun `finds the right offsets after non-ASCII text`() {
        val text =
            "# Grüße 🦀 😀\n[package]\ndescription = \"日本語 🦀\"\n[dependencies]\n" +
                "é = \"1\" # ü🦀\nb = { version = \"2\" }\n\"ключ\" = '3'\n"
        assertEquals(listOf("é é 1", "b b 2", "ключ ключ 3"), scan(text))
    }

    @Test
    fun `reads the same dependency in several tables`() {
        val text = "[dependencies]\na = \"1\"\n[dev-dependencies]\na = \"2\"\n[build-dependencies]\na = \"3\"\n"
        assertEquals(listOf("a a 1", "a a 2", "a a 3"), scan(text))
    }

    @Test
    fun `lists entries in document order`() {
        val text =
            "[dependencies]\nz = \"1\"\n[dependencies.m]\nversion = \"2\"\n" +
                "[dev-dependencies]\na = \"3\"\nb.version = \"4\"\n"
        assertEquals(listOf("z z 1", "m m 2", "a a 3", "b b 4"), scan(text))
    }

    @Test
    fun `skips malformed lines and reads the rest`() {
        val text =
            "[dependencies]\n" +
                "a = \"1\n" +
                "= \"2\"\n" +
                "b\n" +
                "c = \n" +
                "e = { version = }\n" +
                "\"g = \"5\"\n" +
                "h = 'unterminated\n" +
                "i = \"6\"\n" +
                "j = { = \"7\" }\n" +
                "k = { version = \"8\" } trailing\n" +
                "l.version\n" +
                "m = \"9\"\n" +
                "d = { version = \"3\"\n" +
                "lost = \"10\"\n"
        assertEquals(listOf("i i 6", "k k 8", "m m 9"), scan(text))
    }

    @Test
    fun `survives broken table headers`() {
        val text =
            "[dependencies\na = \"1\"\n[]\nb = \"2\"\n[dependencies.]\nversion = \"3\"\n[[dependencies]]\nc = \"4\"\n" +
                "[dependencies]\nd = \"5\"\n[\n[dependencies]]\ne = \"6\"\n"
        assertEquals(listOf("d d 5"), scan(text))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "foo.dependencies", "workspace.dependency", "workspace.dependencies2", "target.x.features",
            "target.x.dependency", "a.b.dependencies", "dependencies2", "workspace", "target", "target.dependencies",
            "workspace.dependencies.a.b", "target.x.dependencies.c.d", "x.dependencies.c.d", "foo.dev-dependencies.c",
            "workspace.foo.c", "foo.dependencies.c", "dependencies.a.b.c", "'dependencies.a'", "foo.x.dependencies.c",
            "target.x.features.c",
        ],
    )
    fun `ignores a table that is no dependencies table`(table: String) {
        assertEquals(emptyList<String>(), scan("[$table]\nversion = \"1\"\na = \"2\"\nb = { version = \"3\" }\n"))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "[dependencies]", "[dependencies] # c", "[dependencies]\t", "[dependencies]\r", "[ dependencies\t]   ",
        ],
    )
    fun `ends a header at a line end, a comment or the end of the text`(header: String) {
        assertEquals(listOf("a a 1"), scan("$header\na = \"1\"\n"))
        assertEquals(emptyList<String>(), scan(header))
    }

    @ParameterizedTest
    @ValueSource(strings = ["[dependencies] a", "[dependencies] \"x\"", "[dependencies] ]", "[dependencies] ="])
    fun `ignores a table whose header has something after it`(header: String) {
        assertEquals(emptyList<String>(), scan("$header\na = \"1\"\n"))
    }

    @Test
    fun `reads tabs and spaces around keys and values`() {
        val text =
            "[dependencies]\n\ta\t=\t\"1\"\nb\t.\tversion\t=\t\"2\"\n" +
                "c = {\tversion\t=\t\"3\"\t,\tpackage = 'x'\t}\n"
        assertEquals(listOf("a a 1", "b b 2", "c x 3"), scan(text))
    }

    @Test
    fun `reads dotted keys with quoted parts and spaces`() {
        val text = "[dependencies]\n\"a\".version = \"1\"\n'b' . 'version' = \"2\"\nc.\"version\" = \"3\"\n"
        assertEquals(listOf("a a 1", "b b 2", "c c 3"), scan(text))
    }

    @Test
    fun `reads a trailing comma, scalars and nested values in an inline table`() {
        val text =
            """
            [dependencies]
            a = { version = "1", }
            b = { optional = true, version = "2", n = 5, f = 1.5, d = 1979-05-27 }
            c = { x = { y = [1, 2], z = "}" }, version = "3" }
            d = { x = [ [1], { a = "]" } ], version = "4" }
            e = { x = ["a\"]", 'b\'], version = "5" }
            f = { version = "6" , package = "p" , }
            """.trimIndent()
        assertEquals(listOf("a a 1", "b b 2", "c c 3", "d d 4", "e e 5", "f p 6"), scan(text))
    }

    @Test
    fun `skips an inline table that is not closed or separated`() {
        val text =
            """
            [dependencies]
            a = { version = "1" version = "2" }
            b = { version = "3"; x = 1 }
            d = { version = "5" ,, }
            e = { version = 6 }
            f = { version = "7", x = }
            g = { version = "8", x }
            ok = "11"
            h = { version = "9", x = "unterminated }
            lost = "12"
            """.trimIndent()
        assertEquals(listOf("ok ok 11"), scan(text))
    }

    @Test
    fun `skips a package that is no plain string`() {
        val text =
            """
            [dependencies]
            a = { package = 5, version = "1" }
            b = { package = "x\u0041", version = "2" }
            c = { package = ${Q3}x$Q3, version = "3" }
            d = { package = "", version = "4" }
            e = { package = "  ", version = "5" }
            f = { package = { }, version = "6" }
            """.trimIndent()
        assertEquals(listOf("d d 4", "e e 5"), scan(text))
    }

    @Test
    fun `leaves out an entry whose version is not a string`() {
        val text = "[dependencies]\na = { version = 5 }\nb.version = 6\n[dependencies.c]\nversion = true\n"
        assertEquals(emptyList<String>(), scan(text))
    }

    @Test
    fun `keeps backslashes of literal strings and escaped quotes of basic ones out of the way`() {
        val text =
            """
            [dependencies]
            a = { features = ["x\"y", "z"], version = "1" }
            b = { features = ['x\y', 'z'], version = '2' }
            c = { features = ["x\\"], version = "3" }
            d = "4"
            """.trimIndent()
        assertEquals(listOf("a a 1", "b b 2", "c c 3", "d d 4"), scan(text))
    }

    @Test
    fun `skips a basic string that ends in a backslash at the line end`() {
        assertEquals(listOf("b b 2"), scan("[dependencies]\na = \"1\\\nb = \"2\"\n"))
    }

    @Test
    fun `reads past multi-line strings`() {
        val text =
            """
            [package]
            description = $Q3
            [dependencies]
            a = "9"
            $Q3
            readme = '''
            [dependencies]
            b = "8"
            '''
            [dependencies]
            c = "1"
            """.trimIndent()
        assertEquals(listOf("c c 1"), scan(text))
    }

    @Test
    fun `skips a key that is a multi-line string or unterminated`() {
        val text = "[dependencies]\n${Q3}k$Q3 = \"1\"\n'''k''' = \"2\"\n\"k = \"3\"\n'k = \"4\"\nz = \"5\"\n"
        assertEquals(listOf("z z 5"), scan(text))
    }

    @Test
    fun `ignores a closing bracket without an opening one`() {
        assertEquals(listOf("a a 1", "b b 2"), scan("[dependencies]\na = \"1\" ]\nb = \"2\"\n"))
        assertEquals(listOf("b b 2"), scan("[dependencies]\na = ] [ ]\nb = \"2\"\n"))
    }

    @Test
    fun `reads the end of a value after an array with strings and comments`() {
        val text =
            """
            [dependencies]
            a = ["x", # ] not closed
              "y"]
            b = "2"
            c = [
            "z]" ] # tail ]
            d = "4"
            """.trimIndent()
        assertEquals(listOf("b b 2", "d d 4"), scan(text))
    }

    @Test
    fun `skips a dependency that says workspace, path, git or registry next to a version`() {
        val text =
            """
            [dependencies]
            a = { workspace = true, version = "1" }
            b.workspace = true
            b.version = "2"
            c = { path = "p", version = "3" }
            d = { git = "g", version = "4" }
            e = { registry = "r", version = "5" }
            f = { version = "6" }
            [dependencies.g]
            workspace = true
            version = "7"
            """.trimIndent()
        assertEquals(listOf("f f 6"), scan(text))
    }

    @Test
    fun `reads only the keys of the dependency itself`() {
        val text =
            """
            [dependencies]
            a.b.version = "1"
            c.version.x = "2"
            d = { version.minor = "3" }
            e = { package.name = "p", version = "4" }
            f = { version = 5, n = 5 }
            [dependencies.g]
            version.x = "6"
            version = 7
            """.trimIndent()
        assertEquals(listOf("e e 4"), scan(text))
    }

    @Test
    fun `reads a literal string that ends in a backslash`() {
        assertEquals(listOf("a a 1\\", "b b 2"), scan("[dependencies]\na = '1\\'\nb = \"2\"\n"))
    }

    @Test
    fun `skips a table that is cut off inside a value, wherever the text starts`() {
        // the text starts with a closing brace, which a wrong index 0 would read as the end of the table
        listOf(", x =", ", x = [", ", ", ", # c", " # c").forEach {
            assertEquals(emptyList<String>(), scan("}\n[dependencies]\na = { version = \"1\"$it"), it)
        }
        assertEquals(emptyList<String>(), scan("}\n[dependencies]\nc = { version = \"1\", x ,\"9\" }\n"))
    }

    @Test
    fun `ignores a table whose header is not closed on its line`() {
        assertEquals(emptyList<String>(), scan("[dependencies\n\na = \"1\"\n"))
        assertEquals(emptyList<String>(), scan("[dependencies  \n  \na = \"1\"\n"))
        assertEquals(emptyList<String>(), scan("[dependencies # ]\n\na = \"1\"\n"))
    }

    @Test
    fun `skips an inline table that ends with the text`() {
        assertEquals(emptyList<String>(), scan("[dependencies]\na = { version = \"1\""))
        assertEquals(emptyList<String>(), scan("[dependencies]\na = { version = \"1\","))
        assertEquals(emptyList<String>(), scan("[dependencies]\na = { version = \"1\", "))
    }

    @Test
    fun `reads strings with separators in an inline table`() {
        val text =
            """
            [dependencies]
            a = { desc = "x, y } z", version = "1" }
            b = { desc = 'x, y } z', version = "2" }
            c = { list = [1, # ] comment
            ], version = "3" }
            """.trimIndent()
        assertEquals(listOf("a a 1", "b b 2", "c c 3"), scan(text))
    }

    @ParameterizedTest
    @ValueSource(strings = ["version", "package", "path", "git", "registry", "workspace"])
    fun `tells the keys apart by their text and not by their hash code`(key: String) {
        // another string with the same hashCode: the first two chars move by +1 and -31
        val other = "" + (key[0] + 1) + (key[1] - 31) + key.substring(2)
        assertEquals(key.hashCode(), other.hashCode())
        assertEquals(listOf("a a 1"), scan("[dependencies]\na = { version = \"1\", $other = \"z\" }\n"))
        assertEquals(listOf("a a 1"), scan("[dependencies.a]\nversion = \"1\"\n$other = \"z\"\n"))
    }

    @Test
    fun `stays fast on unclosed strings and tables of 1 MB`() {
        val inputs =
            listOf(
                "[dependencies]\nfoo = \"" + "\\\"".repeat(500_000),
                "[dependencies]\nfoo = { a = [\"" + "\\\"".repeat(500_000),
                "[dependencies]\nfoo = '" + "'".repeat(1) + "\\".repeat(1_000_000),
                "[dependencies]\n" + "x = { a = {\n".repeat(80_000),
                "[dependencies]\n" + "x = [ \"a\n".repeat(120_000),
                "[dependencies]\n" + "x = { a = [ \"b\n".repeat(80_000),
                // an open bracket over a very long dotted line: the swallow path must stay linear too
                "[dependencies]\nx = [\n[" + "a.".repeat(500_000) + "a\nserde = \"1\"\n",
                // a bare value with a quote: the table reader and the value skipper must agree where it ends
                "[dependencies]\n" + "x = { a = v\", b = \"}, k = \", m = \", z = 1, #\",\n".repeat(22_000),
            )
        inputs.forEach { input ->
            assertTimeoutPreemptively(Duration.ofSeconds(3)) { CargoManifestScanner.dependencies(input) }
        }
    }

    @Test
    fun `reads a multi-line inline table as one dependency`() {
        val text = "[dependencies]\nserde = {\n  version = \"1.0\",\n  features = [\"derive\"],\n}\nnext = \"2\"\n"
        assertEquals(listOf("serde serde 1.0", "next next 2"), scan(text))
    }

    @Test
    fun `reads multi-line inline tables with a trailing comma, comments and CRLF`() {
        val text =
            "[dependencies]\r\n" +
                "a = {\r\n  # the version\r\n  version = \"1\", # one\r\n  features = [\"x\"], # more\r\n" +
                "  # end\r\n}\r\n" +
                "b = { version = \"2\",\n  package = \"real\"\n}\n" +
                "c = {\n}\n" +
                "d = {\n  features = [\"x\"],\n  version = \"4\" }\n"
        assertEquals(listOf("a a 1", "b real 2", "d d 4"), scan(text))
    }

    @Test
    fun `an unclosed inline table swallows the rest of the text`() {
        assertEquals(emptyList<String>(), scan("[dependencies]\na = {\n  version = \"1\",\nb = \"2\"\n"))
    }

    @Test
    fun `an unclosed brace or bracket swallows the rest, header lines included`() {
        val table = "[dependencies]\nserde = { version = \"1.0\"\nitoa = \"1\"\n[dev-dependencies]\nrand = \"0.8\"\n"
        assertEquals(emptyList<String>(), scan(table))
        assertEquals(emptyList<String>(), scan("[dependencies]\na = [\n \"x\"\n[dev-dependencies]\nrand = \"0.8\""))
        assertEquals(emptyList<String>(), scan("[dependencies]\na = [\n[\"b\"]\nc = \"3\"\n"))
    }

    @Test
    fun `reads a nested array that ends in a line that looks like a header`() {
        val perDependency = "[dependencies.foo]\nmetadata = [\n  [1]\n]\npath = \"../foo\"\nversion = \"1\"\n"
        assertEquals(emptyList<String>(), scan(perDependency))
        val perDependencyAfter =
            "[dependencies.foo]\nmetadata = [\n  [true]\n]\nversion = \"1\"\n[dependencies.bar]\nversion = \"2\"\n"
        assertEquals(listOf("foo foo 1", "bar bar 2"), scan(perDependencyAfter))
        val inline = "[dependencies]\nfoo = { metadata = [\n  [1]\n], version = \"1\" }\nbar = \"2\"\n"
        assertEquals(listOf("foo foo 1", "bar bar 2"), scan(inline))
        val unclosed = "[dependencies]\nfoo = { metadata = [\n  [1]\n, version = \"1\" }\nbar = \"2\"\n"
        assertEquals(emptyList<String>(), scan(unclosed))
    }

    @Test
    fun `ends at every truncation without failing and with offsets that fit`() {
        val torture =
            """
            [dependencies]
            a = "1" # c
            b = { version = "2", features = ["x", 'y'], package = "bb" }
            c.version = "3"
            "d" = ${Q3}x$Q3
            [dependencies.e]
            version = '5'
            features = [
              "z",
            ]
            [target.'cfg(unix)'.dev-dependencies]
            f = { path = "p", version = "6" }
            [[bin]]
            [
            """.trimIndent() + "\r\n"
        val escapes =
            "[dependencies]\na = { f = [\"x\\\"y\\\\\", 'z\\'], version = \"1\" }\n" +
                "\"b\\\\\" = \"2\"\nc = \"3\\"
        for (text in listOf(torture, ripgrep(), escapes)) {
            for (end in 0..text.length) {
                val prefix = text.substring(0, end)
                CargoManifestScanner.dependencies(prefix).forEach {
                    assertEquals(it.requirement, prefix.substring(it.start, it.end))
                }
            }
        }
    }

    @Test
    fun `reads ripgrep's manifest`() {
        val text = ripgrep()
        assertEquals(
            listOf(
                "anyhow anyhow 1.0.75",
                "bstr bstr 1.7.0",
                "lexopt lexopt 0.3.0",
                "log log 0.4.5",
                "serde_json serde_json 1.0.23",
                "termcolor termcolor 1.4.0",
                "textwrap textwrap 0.16.0",
                "tikv-jemallocator tikv-jemallocator 0.7.0",
                "serde serde 1.0.77",
                "serde_derive serde_derive 1.0.77",
                "walkdir walkdir 2",
            ),
            scan(text),
        )
    }

    @Test
    fun `reads ripgrep's manifest with CRLF line ends`() {
        val text = ripgrep()
        assertEquals(scan(text), scan(text.replace("\n", "\r\n")))
    }

    @Test
    fun `stays fast on hostile input`() {
        val inputs =
            listOf(
                "[".repeat(200_000),
                "[dependencies]\n" + "a = [".repeat(50_000),
                "[dependencies]\n" + "a = {".repeat(50_000),
                "[dependencies]\n" + "a = \"".repeat(50_000),
                "[dependencies]\n" + "a = \"1\"\n".repeat(50_000),
                "[dependencies]\na = \"\"\"" + "x".repeat(200_000),
                "[dependencies]\n" + "a.".repeat(100_000) + " = 1",
                "\u0000￿".repeat(100_000),
            )
        assertTimeoutPreemptively(Duration.ofSeconds(20)) {
            inputs.forEach { CargoManifestScanner.dependencies(it) }
        }
    }

    private companion object {
        const val Q3 = "\"\"\""
    }
}
