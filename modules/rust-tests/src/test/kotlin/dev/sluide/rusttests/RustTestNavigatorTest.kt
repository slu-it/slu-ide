package dev.sluide.rusttests

import dev.sluide.cargo.model.CargoPackage
import dev.sluide.cargo.model.CargoWorkspace
import dev.sluide.testruns.TestId
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class RustTestNavigatorTest {
    @TempDir
    lateinit var tmp: Path

    private val root: Path get() = tmp.toRealPath()

    private fun write(
        relative: String,
        vararg lines: String,
    ): Path {
        val file = root.resolve(relative)
        Files.createDirectories(file.parent)
        Files.writeString(file, lines.joinToString("\n"))
        return file
    }

    private fun navigator(vararg packages: String) =
        RustTestNavigator(
            CargoWorkspace(
                root,
                packages.map { CargoPackage(it, "0.1.0", root.resolve("$it/Cargo.toml"), emptyList()) },
            ),
        )

    private fun lib(
        pkg: String = "demo",
        name: String,
    ) = TestId("$pkg/unittests src/lib.rs", name)

    @Test
    fun `a test in an inline module of the crate root opens at its function`() {
        val file =
            write(
                "demo/src/lib.rs",
                "pub fn top() {}",
                "",
                "#[cfg(test)]",
                "mod tests {",
                "    #[test]",
                "    fn it_works() {}",
                "}",
            )

        assertEquals(SourceLocation(file, 6), navigator("demo").locate(lib(name = "tests::it_works")))
    }

    @Test
    fun `a function of the crate root itself is found without any module`() {
        val file = write("demo/src/lib.rs", "mod tests {", "    fn top() {}", "}", "pub fn top() {}")

        assertEquals(SourceLocation(file, 2), navigator("demo").locate(lib(name = "top")))
    }

    @Test
    fun `a module file below the target's folder is the file, then its inline modules are scanned`() {
        write("demo/src/lib.rs", "mod a;")
        val file =
            write(
                "demo/src/a/b.rs",
                "fn it_works() {}",
                "mod tests {",
                "    fn other() {}",
                "    fn it_works() {}",
                "}",
            )

        assertEquals(SourceLocation(file, 4), navigator("demo").locate(lib(name = "a::b::tests::it_works")))
    }

    @Test
    fun `a module in a mod rs file is found as well`() {
        val file = write("demo/src/a/b/mod.rs", "fn first() {}", "fn it_works() {}")

        assertEquals(SourceLocation(file, 2), navigator("demo").locate(lib(name = "a::b::it_works")))
    }

    @Test
    fun `the longest module path that has a file wins`() {
        write("demo/src/a.rs", "fn it_works() {}")
        val deeper = write("demo/src/a/b.rs", "fn it_works() {}")

        assertEquals(SourceLocation(deeper, 1), navigator("demo").locate(lib(name = "a::b::it_works")))
    }

    @Test
    fun `an inline module inside a module file is found from the file that holds it`() {
        val file =
            write(
                "other/src/x/a.rs",
                "pub fn a() {}",
                "mod b {",
                "    mod tests {",
                "        #[test]",
                "        fn it_works() {}",
                "    }",
                "}",
            )

        val location = navigator("other").locate(lib("other", "x::a::b::tests::it_works"))

        assertEquals(SourceLocation(file, 5), location)
    }

    @Test
    fun `a function name is searched after the module that holds it, whole words only`() {
        val file =
            write(
                "demo/src/lib.rs",
                "mod early {",
                "    fn it_works() {}",
                "}",
                "mod tests_extra {",
                "    fn it_works() {}",
                "}",
                "mod tests {",
                "    fn it_works_too() {}",
                "    pub async fn it_works() {}",
                "}",
            )

        assertEquals(SourceLocation(file, 9), navigator("demo").locate(lib(name = "tests::it_works")))
    }

    @Test
    fun `a module declaration and a commented module are no module block`() {
        val file =
            write(
                "demo/src/lib.rs",
                "mod tests;",
                "// mod tests {",
                "mod tests {",
                "    // fn t() {}",
                "    fn t() {}",
                "}",
            )

        assertEquals(SourceLocation(file, 5), navigator("demo").locate(lib(name = "tests::t")))
    }

    @Test
    fun `the mod rs of the target's own folder is no module of the crate root`() {
        val file = write("demo/src/lib.rs", "pub fn top() {}")
        write("demo/src/mod.rs", "pub fn top() {}", "pub fn other() {}")

        assertEquals(SourceLocation(file, 1), navigator("demo").locate(lib(name = "top")))
    }

    @Test
    fun `an inline module may open its brace on its own line`() {
        val file = write("demo/src/lib.rs", "mod tests", "{", "    fn t() {}", "}")

        assertEquals(SourceLocation(file, 3), navigator("demo").locate(lib(name = "tests::t")))
    }

    @Test
    fun `a binary and an integration test have their own target files`() {
        val main = write("demo/src/main.rs", "fn main() {}", "#[test]", "fn main_test() {}")
        val tool = write("demo/src/bin/tool.rs", "fn tool_test() {}")
        val api = write("demo/tests/api.rs", "mod nested {", "    fn api_nested() {}", "}", "fn api_works() {}")
        val bench = write("demo/benches/bb.rs", "fn first() {}", "fn bench_add() {}")
        val navigator = navigator("demo")

        assertEquals(SourceLocation(main, 3), navigator.locate(TestId("demo/unittests src/main.rs", "main_test")))
        assertEquals(SourceLocation(tool, 1), navigator.locate(TestId("demo/unittests src/bin/tool.rs", "tool_test")))
        assertEquals(SourceLocation(api, 2), navigator.locate(TestId("demo/tests/api.rs", "nested::api_nested")))
        assertEquals(SourceLocation(api, 4), navigator.locate(TestId("demo/tests/api.rs", "api_works")))
        assertEquals(SourceLocation(bench, 2), navigator.locate(TestId("demo/benches/bb.rs", "bench_add")))
    }

    @Test
    fun `a test of a multi file integration test is found in its module file`() {
        write("demo/tests/sub/main.rs", "mod helper;")
        val helper = write("demo/tests/sub/helper.rs", "fn first() {}", "fn helper_test() {}")

        val location = navigator("demo").locate(TestId("demo/tests/sub/main.rs", "helper::helper_test"))

        assertEquals(SourceLocation(helper, 2), location)
    }

    @Test
    fun `a function that is not in its module opens its file at the first line`() {
        val file = write("demo/src/lib.rs", "mod tests {", "    fn other() {}", "}")

        assertEquals(SourceLocation(file, 1), navigator("demo").locate(lib(name = "tests::gone")))
    }

    @Test
    fun `an inline module that is not there opens its file at the first line`() {
        val file = write("demo/src/a.rs", "fn it_works() {}")

        assertEquals(SourceLocation(file, 1), navigator("demo").locate(lib(name = "a::missing::it_works")))
    }

    @Test
    fun `a suite alone opens its target file`() {
        val file = write("demo/src/lib.rs", "// header", "", "fn x() {}")

        assertEquals(SourceLocation(file, 1), navigator("demo").locate(lib(name = "")))
    }

    @Test
    fun `a doc test opens its file at the line of its fence, from the workspace root or the package`() {
        val demo = write("demo/src/lib.rs", "")
        val navigator = navigator("demo")

        assertEquals(
            SourceLocation(demo, 6),
            navigator.locate(TestId("demo/Doc-tests demo", "demo/src/lib.rs - add_one (line 6)")),
        )
        assertEquals(
            SourceLocation(demo, 18),
            navigator.locate(TestId("demo/Doc-tests demo", "demo/src/lib.rs - Thing::double (line 18)")),
        )
        assertEquals(
            SourceLocation(demo, 3),
            navigator.locate(TestId("demo/Doc-tests demo", "src/lib.rs - one (line 3)")),
        )
    }

    @Test
    fun `a doc test of a package that is its own root opens its file`() {
        val file = write("src/lib.rs", "")
        val single =
            RustTestNavigator(
                CargoWorkspace(root, listOf(CargoPackage("single", "0.1.0", root.resolve("Cargo.toml"), emptyList()))),
            )

        val location = single.locate(TestId("single/Doc-tests single", "src/lib.rs - one (line 3)"))

        assertEquals(SourceLocation(file, 3), location)
    }

    @Test
    fun `a doc test file outside the workspace is not opened`() {
        write("demo/src/lib.rs", "")
        val inner =
            RustTestNavigator(
                CargoWorkspace(
                    root.resolve("ws"),
                    listOf(CargoPackage("demo", "0.1.0", root.resolve("demo/Cargo.toml"), emptyList())),
                ),
            )

        assertNull(inner.locate(TestId("demo/Doc-tests demo", "../demo/src/lib.rs - f (line 1)")))
    }

    @Test
    fun `a test without its file opens nothing`() {
        write("demo/src/lib.rs", "")
        val navigator = navigator("demo")

        assertNull(navigator.locate(TestId("demo/tests/gone.rs", "t")))
        assertNull(navigator.locate(TestId("unknown/unittests src/lib.rs", "t")))
        assertNull(navigator.locate(TestId("no-slash", "t")))
        assertNull(navigator.locate(TestId("demo/Doc-tests demo", "demo/src/gone.rs - x (line 1)")))
        assertNull(navigator.locate(TestId("demo/Doc-tests demo", "no line here")))
    }
}
