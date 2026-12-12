package dev.sluide.cargo.model

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CargoMetadataTest {
    private val work = Path.of("/work")

    private fun recorded(name: String): String =
        CargoMetadataTest::class.java
            .getResourceAsStream("/dev/sluide/cargo/model/$name")!!
            .use { it.readBytes().toString(Charsets.UTF_8) }

    /** `cargo metadata` output for one package [name] with [targets] (each `kind|name|path`), in a workspace of it alone. */
    private fun metadata(
        targets: String,
        members: String = """["path+file:///work#a@1.0.0"]""",
        extra: String = "",
        version: String = "1",
    ) =
        """{"packages":[{"name":"a","version":"1.0.0","id":"path+file:///work#a@1.0.0","manifest_path":"/work/Cargo.toml",
        "targets":[$targets]$extra}],"workspace_members":$members,"workspace_root":"/work","version":$version}"""

    private fun target(
        kinds: String,
        name: String = "a",
        src: String = "/work/src/lib.rs",
    ) = """{"kind":$kinds,"name":"$name","src_path":"$src"}"""

    private fun refused(json: String): CargoMetadataException = assertFailsWith { CargoMetadata.parse(json) }

    @Test
    fun `a workspace lists its members sorted by name`() {
        val workspace = CargoMetadata.parse(recorded("ws.json"))

        assertEquals(work, workspace.root)
        assertEquals(
            listOf(
                CargoPackage(
                    "wsapp",
                    "0.1.0",
                    work.resolve("app/Cargo.toml"),
                    listOf(CargoTarget("wsapp", TargetKind.BIN, work.resolve("app/src/main.rs"), emptyList())),
                ),
                CargoPackage(
                    "wslib",
                    "0.1.0",
                    work.resolve("lib/Cargo.toml"),
                    listOf(CargoTarget("wslib", TargetKind.LIB, work.resolve("lib/src/lib.rs"), emptyList())),
                ),
            ),
            workspace.packages,
        )
    }

    @Test
    fun `a package lists its targets by kind then name and drops the build script`() {
        val workspace = CargoMetadata.parse(recorded("single.json"))

        val pkg = workspace.packages.single()
        assertEquals("single", pkg.name)
        assertEquals("0.3.1", pkg.version)
        assertEquals(work.resolve("Cargo.toml"), pkg.manifest)
        assertEquals(
            listOf(
                Triple("single", TargetKind.LIB, listOf<String>()),
                Triple("single", TargetKind.BIN, listOf()),
                Triple("tool", TargetKind.BIN, listOf()),
                Triple("demo", TargetKind.EXAMPLE, listOf("extra")),
                Triple("integration", TargetKind.TEST, listOf()),
                Triple("speed", TargetKind.BENCH, listOf()),
            ),
            pkg.targets.map { Triple(it.name, it.kind, it.requiredFeatures) },
        )
        assertEquals(work.resolve("src/bin/tool.rs"), pkg.targets[2].source)
    }

    @Test
    fun `ripgrep's workspace is sorted by name and keeps its members' targets in order`() {
        val workspace = CargoMetadata.parse(recorded("rg.json"))

        assertEquals(
            listOf(
                "globset",
                "grep",
                "grep-cli",
                "grep-matcher",
                "grep-pcre2",
                "grep-printer",
                "grep-regex",
                "grep-searcher",
                "ignore",
                "ripgrep",
            ),
            workspace.packages.map { it.name },
        )
        val ignore = workspace.packages.single { it.name == "ignore" }
        assertEquals(
            listOf(
                "ignore" to TargetKind.LIB,
                "walk" to TargetKind.EXAMPLE,
                "gitignore_matched_path_or_any_parents_tests" to TargetKind.TEST,
                "gitignore_skip_bom" to TargetKind.TEST,
                "workloads" to TargetKind.BENCH,
            ),
            ignore.targets.map { it.name to it.kind },
        )
        val ripgrep = workspace.packages.single { it.name == "ripgrep" }
        assertEquals(
            listOf("rg" to TargetKind.BIN, "integration" to TargetKind.TEST),
            ripgrep.targets.map {
                it.name to
                    it.kind
            },
        )
        assertEquals(work.resolve("Cargo.toml"), ripgrep.manifest)
    }

    @ParameterizedTest
    @ValueSource(strings = ["lib", "rlib", "dylib", "cdylib", "staticlib", "proc-macro"])
    fun `every library kind is a lib`(kind: String) {
        val pkg = CargoMetadata.parse(metadata(target("""["$kind"]"""))).packages.single()

        assertEquals(listOf(TargetKind.LIB), pkg.targets.map { it.kind })
    }

    @Test
    fun `a target of several kinds is one lib, and a custom-build or unknown kind is dropped`() {
        val targets =
            target("""["lib","cdylib"]""", "a") + "," +
                target("""["custom-build"]""", "build-script-build", "/work/build.rs") + "," +
                target("""["something-new"]""", "other")

        val pkg = CargoMetadata.parse(metadata(targets)).packages.single()

        assertEquals(listOf("a" to TargetKind.LIB), pkg.targets.map { it.name to it.kind })
    }

    @Test
    fun `a package that is no member is left out`() {
        val json =
            """{"packages":[
            {"name":"m","version":"1.0.0","id":"m1","manifest_path":"/work/Cargo.toml","targets":[]},
            {"name":"dep","version":"2.0.0","id":"dep1","manifest_path":"/x/dep/Cargo.toml","targets":[]}],
            "workspace_members":["m1"],"workspace_root":"/work","version":1}"""

        assertEquals(listOf("m"), CargoMetadata.parse(json).packages.map { it.name })
    }

    @Test
    fun `members are sorted by name`() {
        val json =
            """{"packages":[
            {"name":"b","version":"1.0.0","id":"b","manifest_path":"/work/b/Cargo.toml","targets":[]},
            {"name":"a","version":"2.0.0","id":"a","manifest_path":"/work/a/Cargo.toml","targets":[]}],
            "workspace_members":["b","a"],"workspace_root":"/work","version":1}"""

        assertEquals(listOf("a", "b"), CargoMetadata.parse(json).packages.map { it.name })
    }

    @Test
    fun `paths are normalized`() {
        val json =
            metadata(
                target("""["lib"]""", src = "/work/src/../src/./lib.rs"),
            ).replace("/work/Cargo.toml", "/work/x/../Cargo.toml")

        val pkg = CargoMetadata.parse(json).packages.single()

        assertEquals(work.resolve("src/lib.rs"), pkg.targets.single().source)
        assertEquals(work.resolve("Cargo.toml"), pkg.manifest)
    }

    @Test
    fun `targets of one kind are sorted by name`() {
        val targets =
            target("""["bin"]""", "zeta") + "," + target("""["bin"]""", "alpha") + "," + target("""["lib"]""", "mid")

        val pkg = CargoMetadata.parse(metadata(targets)).packages.single()

        assertEquals(listOf("mid", "alpha", "zeta"), pkg.targets.map { it.name })
    }

    @Test
    fun `output of exactly 16 MiB is parsed`() {
        val base = metadata(target("""["lib"]""")).dropLast(1) + ""","pad":""" + "\"\"}"
        val pad = "x".repeat(CargoMetadata.MAX_BYTES - base.length)
        val json = base.dropLast(2) + pad + "\"}"

        assertEquals(CargoMetadata.MAX_BYTES, json.length)
        assertEquals(1, CargoMetadata.parse(json).packages.size)
    }

    @Test
    fun `an unreadable output says what is wrong with it`() {
        val message = refused("{").message!!

        assertTrue(message.startsWith("The output of cargo metadata is not JSON: "), message)
        assertTrue(message.contains("Unexpected"), message)
    }

    @Test
    fun `unknown fields are fine`() {
        val json = metadata(target("""["lib"]""").replace("}", ""","new":{"x":[1]}}"""), extra = ""","future":true""")

        assertEquals(1, CargoMetadata.parse(json).packages.size)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "[]", "null", "42", "\"text\"", "true"])
    fun `output that is JSON but no object is refused`(json: String) {
        assertTrue(refused(json).message!!.contains("not a JSON object"), json)
    }

    @ParameterizedTest
    @ValueSource(strings = ["not json", "{", """{"packages":[]}{"x":1}"""])
    fun `output that is no JSON is refused`(json: String) {
        assertTrue(refused(json).message!!.startsWith("The output of cargo metadata is not JSON: "), json)
    }

    @ParameterizedTest
    @ValueSource(strings = ["2", "0", "\"1\"", "null", "1.5"])
    fun `another format version is refused`(version: String) {
        assertTrue(refused(metadata(target("""["lib"]"""), version = version)).message!!.contains("version"))
    }

    @Test
    fun `a missing format version is refused`() {
        val json = """{"packages":[],"workspace_members":[],"workspace_root":"/work"}"""

        assertTrue(refused(json).message!!.contains("version"))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            """{"workspace_members":[],"workspace_root":"/work","version":1}""",
            """{"packages":[],"workspace_root":"/work","version":1}""",
            """{"packages":[],"workspace_members":[],"version":1}""",
            """{"packages":{},"workspace_members":[],"workspace_root":"/work","version":1}""",
            """{"packages":[],"workspace_members":"x","workspace_root":"/work","version":1}""",
            """{"packages":[],"workspace_members":[1],"workspace_root":"/work","version":1}""",
            """{"packages":[],"workspace_members":[],"workspace_root":7,"version":1}""",
            """{"packages":[1],"workspace_members":[],"workspace_root":"/work","version":1}""",
            """{"packages":[],"workspace_members":[],"workspace_root":"relative/dir","version":1}""",
            """{"packages":[],"workspace_members":[],"workspace_root":"","version":1}""",
        ],
    )
    fun `a top level with missing fields or wrong types is refused`(json: String) {
        refused(json)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            """{"version":"1.0.0","id":"i","manifest_path":"/work/Cargo.toml","targets":[]}""",
            """{"name":"a","id":"i","manifest_path":"/work/Cargo.toml","targets":[]}""",
            """{"name":"a","version":"1.0.0","manifest_path":"/work/Cargo.toml","targets":[]}""",
            """{"name":"a","version":"1.0.0","id":"i","targets":[]}""",
            """{"name":"a","version":"1.0.0","id":"i","manifest_path":"/work/Cargo.toml"}""",
            """{"name":"a","version":"1.0.0","id":"i","manifest_path":"/work/Cargo.toml","targets":{}}""",
            """{"name":"","version":"1.0.0","id":"i","manifest_path":"/work/Cargo.toml","targets":[]}""",
            """{"name":5,"version":"1.0.0","id":"i","manifest_path":"/work/Cargo.toml","targets":[]}""",
            """{"name":"a","version":[],"id":"i","manifest_path":"/work/Cargo.toml","targets":[]}""",
            """{"name":"a","version":"1.0.0","id":"i","manifest_path":"Cargo.toml","targets":[]}""",
            """{"name":"a","version":"1.0.0","id":"i","manifest_path":"/work/\u0000/Cargo.toml","targets":[]}""",
            """{"name":"a","version":"1.0.0","id":"i","manifest_path":"/work/Cargo.toml","targets":[3]}""",
        ],
    )
    fun `a package with missing fields or wrong types is refused`(pkg: String) {
        refused("""{"packages":[$pkg],"workspace_members":["i"],"workspace_root":"/work","version":1}""")
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            """{"name":"a","src_path":"/work/src/lib.rs"}""",
            """{"kind":["lib"],"src_path":"/work/src/lib.rs"}""",
            """{"kind":["lib"],"name":"a"}""",
            """{"kind":"lib","name":"a","src_path":"/work/src/lib.rs"}""",
            """{"kind":[1],"name":"a","src_path":"/work/src/lib.rs"}""",
            """{"kind":["lib"],"name":"","src_path":"/work/src/lib.rs"}""",
            """{"kind":["lib"],"name":"a","src_path":"src/lib.rs"}""",
            """{"kind":["lib"],"name":"a","src_path":"/work/\u0000.rs"}""",
            """{"kind":["lib"],"name":"a","src_path":"/work/src/lib.rs","required-features":"x"}""",
            """{"kind":["lib"],"name":"a","src_path":"/work/src/lib.rs","required-features":[1]}""",
        ],
    )
    fun `a target with missing fields or wrong types is refused`(target: String) {
        refused(metadata(target))
    }

    @Test
    fun `a member id that is not among the packages is refused`() {
        val json = metadata(target("""["lib"]"""), members = """["path+file:///work#a@1.0.0","ghost"]""")

        assertTrue(refused(json).message!!.contains("ghost"))
    }

    @Test
    fun `output over the size cap is refused without parsing it`() {
        val big = metadata(target("""["lib"]""")).dropLast(1) + ""","pad":"${"x".repeat(CargoMetadata.MAX_BYTES)}"}"""

        assertTrue(refused(big).message!!.contains("16 MiB"))
    }

    @Test
    fun `deeply nested output is refused`() {
        refused("[".repeat(100_000))
        refused("""{"packages":""" + "[".repeat(100_000))
    }
}
