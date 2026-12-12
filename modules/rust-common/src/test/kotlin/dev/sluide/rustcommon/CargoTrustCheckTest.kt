package dev.sluide.rustcommon

import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import kotlin.io.path.createDirectories
import kotlin.io.path.setPosixFilePermissions
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CargoTrustCheckTest {
    @TempDir
    lateinit var folder: Path

    private val check = CargoTrustCheck()

    private fun write(
        relative: String,
        text: String = "",
    ): Path {
        val file = folder.resolve(relative)
        file.parent.createDirectories()
        file.writeText(text)
        return file
    }

    private fun pkg(at: String) =
        write(if (at.isEmpty()) "Cargo.toml" else "$at/Cargo.toml", "[package]\nname = \"x\"\n")

    private fun texts(from: Path = folder) = check.check(from)!!.map { it.text }

    @Test
    fun `an id and a name for the trust dialog`() {
        assertEquals("cargo", check.id)
        assertEquals(CARGO_TRUST_CHECK_ID, check.id)
        assertEquals("Cargo", check.name)
    }

    @Test
    fun `a folder without a Cargo toml has no findings`() {
        write("src/main.rs")

        assertEquals(emptyList(), check.check(folder))
    }

    @Test
    fun `one finding per workspace root, saying what runs`() {
        write("ws/Cargo.toml", "[workspace]\nmembers = [\"lib\", \"app\"]\n")
        pkg("ws/lib")
        pkg("ws/app")
        pkg("single")

        val findings = check.check(folder)!!

        assertEquals(listOf("Cargo builds in single", "Cargo builds in ws"), findings.map { it.text })
        assertEquals(
            setOf("rust-analyzer runs its build scripts and proc macros; cargo follows its config"),
            findings
                .map {
                    it.note
                }.toSet(),
        )
    }

    @Test
    fun `the project folder itself is a dot`() {
        pkg("")

        assertEquals(listOf("Cargo builds in ."), texts())
    }

    @Test
    fun `packages that are no workspace members each have a root, also in a folder without a Cargo toml`() {
        pkg("mono/a")
        pkg("mono/services/b")

        assertEquals(listOf("Cargo builds in mono/a", "Cargo builds in mono/services/b"), texts())
    }

    @Test
    fun `a package excluded from its workspace is a root of its own`() {
        write("ws/Cargo.toml", "[workspace]\nexclude = [\"gen\"]\n")
        pkg("ws/gen")

        assertEquals(listOf("Cargo builds in ws", "Cargo builds in ws/gen"), texts())
    }

    @Test
    fun `a workspace above the checked folder is not looked at`() {
        write("ws/Cargo.toml", "[workspace]\n")
        pkg("ws/app")

        assertEquals(listOf("Cargo builds in ."), texts(folder.resolve("ws/app")))
    }

    @Test
    fun `hidden folders, target, node_modules, build and out are not walked`() {
        for (skipped in listOf(".hidden", "target", "node_modules", "build", "out")) pkg("$skipped/pkg")
        pkg("kept")

        assertEquals(listOf("Cargo builds in kept"), texts())
    }

    @Test
    fun `a symlinked folder is not walked`() {
        val real = Files.createTempDirectory("rust-common-real")
        try {
            real.resolve("Cargo.toml").writeText("[package]\n")
            Files.createSymbolicLink(folder.resolve("linked"), real)

            assertEquals(emptyList(), check.check(folder))
        } finally {
            real.toFile().deleteRecursively()
        }
    }

    @Test
    fun `folders are walked eight levels down and no deeper`() {
        pkg("a/b/c/d/e/f/g/h")
        pkg("a/b/c/d/e/f/g/h/i")

        assertEquals(listOf("Cargo builds in a/b/c/d/e/f/g/h"), texts())
    }

    @Test
    fun `more folders than the limit cannot be checked, as many can`() {
        for (i in 1..5) pkg("p$i")

        assertNull(CargoTrustCheck(5, CargoRoots::readManifest, ::readConfigFile).check(folder))
        assertEquals(5, CargoTrustCheck(6, CargoRoots::readManifest, ::readConfigFile).check(folder)!!.size)
    }

    @Test
    fun `a folder that is not a directory cannot be checked`() {
        assertNull(check.check(folder.resolve("missing")))
    }

    @Test
    fun `an interrupted check cannot be checked`() {
        pkg("a")
        Thread.currentThread().interrupt()
        try {
            assertNull(check.check(folder))
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun `the fingerprint names the root and changes with a cargo config in the root or above it`() {
        pkg("ws/app")
        val plain = check.check(folder)!!.single().fingerprint
        assertTrue(plain.contains("ws/app"), plain)
        assertEquals(plain, check.check(folder)!!.single().fingerprint)

        val inRoot = write("ws/app/.cargo/config.toml", "[build]\nrustc-wrapper = \"x\"\n")
        val withRoot = check.check(folder)!!.single().fingerprint
        assertNotEquals(plain, withRoot)

        inRoot.writeText("[build]\nrustc-wrapper = \"y\"\n")
        val changed = check.check(folder)!!.single().fingerprint
        assertNotEquals(withRoot, changed)

        val above = write("ws/.cargo/config", "[build]\n")
        val withAbove = check.check(folder)!!.single().fingerprint
        assertNotEquals(changed, withAbove)

        write(".cargo/config.toml", "[net]\n")
        assertNotEquals(withAbove, check.check(folder)!!.single().fingerprint)
    }

    @Test
    fun `a cargo config below the root or beside the folder does not change the fingerprint`() {
        pkg("ws/app")
        val before = check.check(folder)!!.single().fingerprint

        write("ws/app/sub/.cargo/config.toml", "[build]\n")
        write("other/.cargo/config.toml", "[build]\n")

        assertEquals(before, check.check(folder)!!.single().fingerprint)
    }

    @Test
    fun `the same config content in another file gives another fingerprint`() {
        pkg("ws/app")
        write("ws/app/.cargo/config.toml", "[build]\n")
        val one = check.check(folder)!!.single().fingerprint
        Files.delete(folder.resolve("ws/app/.cargo/config.toml"))
        write("ws/app/.cargo/config", "[build]\n")

        assertNotEquals(one, check.check(folder)!!.single().fingerprint)
    }

    @Test
    fun `a config that differs per root gives each root its own fingerprint`() {
        pkg("a")
        pkg("b")
        write("a/.cargo/config.toml", "[build]\n")
        write("b/.cargo/config.toml", "[build]\n")

        val prints = check.check(folder)!!.map { it.fingerprint }

        assertEquals(2, prints.toSet().size)
    }

    private fun sha256(vararg parts: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        parts.forEach { digest.update(it) }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun bytes(text: String) = text.toByteArray()

    /** What a config file adds to a fingerprint: the hex SHA-256 of its content. */
    private fun content(text: String) = bytes(sha256(bytes(text)))

    @Test
    fun `the fingerprint is the root and the hash of each config's path and content, nearest folder first`() {
        pkg("ws/app")
        assertEquals("cargo\u0000ws/app\u0000" + sha256(), check.check(folder)!!.single().fingerprint)

        write("ws/app/.cargo/config.toml", "A")
        write("ws/app/.cargo/config", "B")
        write("ws/.cargo/config.toml", "C")
        val expected =
            sha256(
                bytes("ws/app/.cargo/config.toml"),
                byteArrayOf(0),
                content("A"),
                byteArrayOf(0),
                bytes("ws/app/.cargo/config"),
                byteArrayOf(0),
                content("B"),
                byteArrayOf(0),
                bytes("ws/.cargo/config.toml"),
                byteArrayOf(0),
                content("C"),
                byteArrayOf(0),
            )

        assertEquals("cargo\u0000ws/app\u0000$expected", check.check(folder)!!.single().fingerprint)
    }

    @Test
    fun `a config that cannot be read counts as unreadable instead of failing the check`() {
        pkg("app")
        val config = write("app/.cargo/config.toml", "A")
        config.setPosixFilePermissions(PosixFilePermissions.fromString("---------"))
        assumeFalse(Files.isReadable(config), "runs as a user that reads everything")

        val expected = sha256(bytes("app/.cargo/config.toml"), byteArrayOf(0), bytes("unreadable"), byteArrayOf(0))

        assertEquals("cargo\u0000app\u0000$expected", check.check(folder)!!.single().fingerprint)
    }

    @Test
    fun `a folder that cannot be listed is skipped, but the checked folder itself must be listable`() {
        pkg("a")
        val locked = write("locked/Cargo.toml", "[package]\n").parent
        locked.setPosixFilePermissions(PosixFilePermissions.fromString("---------"))
        try {
            assumeFalse(Files.isReadable(locked), "runs as a user that reads everything")

            assertEquals(listOf("Cargo builds in a"), texts())
            assertNull(check.check(locked))
        } finally {
            locked.setPosixFilePermissions(PosixFilePermissions.fromString("rwx------"))
        }
    }

    @Test
    fun `a cargo config above the checked folder is not part of the fingerprint`() {
        pkg("ws/app")
        val inner = folder.resolve("ws")
        val before = check.check(inner)!!.single().fingerprint

        write(".cargo/config.toml", "[build]\n")

        assertEquals(before, check.check(inner)!!.single().fingerprint)
    }

    @Test
    fun `the walk and the coverage agree on which folders count`() {
        val real = Files.createTempDirectory("rust-common-real")
        try {
            real.resolve("Cargo.toml").writeText("[package]\n")
            Files.createSymbolicLink(folder.resolve("linked"), real)
            val folders =
                listOf(
                    "a/b",
                    ".hidden/x",
                    "target/x",
                    "node_modules/x",
                    "build/x",
                    "out/x",
                    "ok/target/x",
                    "a/b/c/d/e/f/g/h",
                    "a/b/c/d/e/f/g/h/i",
                )
            folders.forEach(::pkg)
            val found = check.check(folder)!!.map { it.text.removePrefix("Cargo builds in ") }.toSet()

            val locked = write("locked/pkg/Cargo.toml", "[package]\n").parent.parent
            locked.setPosixFilePermissions(PosixFilePermissions.fromString("-wx------"))
            try {
                assumeFalse(Files.isReadable(locked), "runs as a user that reads everything")
                val found2 = check.check(folder)!!.map { it.text.removePrefix("Cargo builds in ") }.toSet()
                assertFalse("locked/pkg" in found2)
                assertFalse(CargoCoverage.covers(folder.resolve("locked/pkg"), folder))
                assertFalse(CargoCoverage.covers(locked, folder))
            } finally {
                locked.setPosixFilePermissions(PosixFilePermissions.fromString("rwx------"))
            }
            for (relative in folders + "linked") {
                assertEquals(
                    CargoCoverage.covers(folder.resolve(relative), folder) && relative != "linked",
                    relative in found,
                    relative,
                )
            }
            // The link holds a Cargo.toml too and is covered by neither the walk nor the rule.
            assertFalse("linked" in found)
            assertFalse(CargoCoverage.covers(folder.resolve("linked"), folder))
            assertTrue(found.isNotEmpty())
        } finally {
            real.toFile().deleteRecursively()
        }
    }

    @Test
    fun `each Cargo toml is read once per check however many packages there are`() {
        write("ws/Cargo.toml", "[workspace]\n")
        for (name in listOf("a", "b", "c")) pkg("ws/$name")
        pkg("other")
        val reads = mutableListOf<Path>()

        val findings =
            CargoTrustCheck(
                20_000,
                { toml ->
                    reads.add(toml)
                    CargoRoots.readManifest(toml)
                },
                ::readConfigFile,
            ).check(folder)!!

        assertEquals(listOf("Cargo builds in other", "Cargo builds in ws"), findings.map { it.text })
        assertEquals(reads.size, reads.toSet().size, reads.toString())
        assertTrue(folder.resolve("ws/Cargo.toml") in reads)
    }

    @Test
    fun `a rust-toolchain file in the root or above it is part of the fingerprint, as is its name`() {
        pkg("ws/app")
        val plain = check.check(folder)!!.single().fingerprint

        val inRoot = write("ws/app/rust-toolchain.toml", "[toolchain]\npath = \"/x\"\n")
        val withRoot = check.check(folder)!!.single().fingerprint
        assertNotEquals(plain, withRoot)

        inRoot.writeText("[toolchain]\npath = \"/y\"\n")
        val changed = check.check(folder)!!.single().fingerprint
        assertNotEquals(withRoot, changed)

        write("ws/rust-toolchain", "nightly")
        val above = check.check(folder)!!.single().fingerprint
        assertNotEquals(changed, above)

        val expected =
            sha256(
                bytes("ws/app/rust-toolchain.toml"),
                byteArrayOf(0),
                content("[toolchain]\npath = \"/y\"\n"),
                byteArrayOf(0),
                bytes("ws/rust-toolchain"),
                byteArrayOf(0),
                content("nightly"),
                byteArrayOf(0),
            )
        assertEquals("cargo\u0000ws/app\u0000$expected", above)
    }

    @Test
    fun `a rust-analyzer toml in the root or above it is part of the fingerprint`() {
        pkg("ws/app")
        val plain = check.check(folder)!!.single().fingerprint

        val inRoot = write("ws/app/rust-analyzer.toml", "[cargo]\nfeatures = \"all\"\n")
        val withRoot = check.check(folder)!!.single().fingerprint
        assertNotEquals(plain, withRoot)

        inRoot.writeText("[cargo]\nfeatures = []\n")
        assertNotEquals(withRoot, check.check(folder)!!.single().fingerprint)

        write("ws/rust-analyzer.toml", "x")
        val expected =
            sha256(
                bytes("ws/app/rust-analyzer.toml"),
                byteArrayOf(0),
                content("[cargo]\nfeatures = []\n"),
                byteArrayOf(0),
                bytes("ws/rust-analyzer.toml"),
                byteArrayOf(0),
                content("x"),
                byteArrayOf(0),
            )
        assertEquals("cargo\u0000ws/app\u0000$expected", check.check(folder)!!.single().fingerprint)
    }

    @Test
    fun `a config above many roots is read once per check`() {
        write(".cargo/config.toml", "[build]\n")
        write("rust-toolchain", "stable")
        for (name in listOf("a", "b", "c", "d")) pkg(name)
        val reads = mutableListOf<Path>()

        val findings =
            CargoTrustCheck(
                20_000,
                CargoRoots::readManifest,
                { config ->
                    reads.add(config)
                    readConfigFile(config)
                },
            ).check(folder)!!

        assertEquals(4, findings.size)
        assertEquals(listOf(folder.resolve(".cargo/config.toml"), folder.resolve("rust-toolchain")), reads.sorted())
        assertEquals(4, findings.map { it.fingerprint }.toSet().size)
    }

    @Test
    fun `a check interrupted after the walk is not checkable`() {
        write(".cargo/config.toml", "[build]\n")
        pkg("a")
        pkg("b")
        val check =
            CargoTrustCheck(
                20_000,
                CargoRoots::readManifest,
                { config ->
                    Thread.currentThread().interrupt()
                    readConfigFile(config)
                },
            )
        try {
            assertNull(check.check(folder))
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun `an interrupted check of a folder without any Cargo toml is not checkable either`() {
        write("src/main.rs")
        Thread.currentThread().interrupt()
        try {
            assertNull(check.check(folder))
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun `a config the reader cannot read adds the word unreadable instead of its digest`() {
        pkg("app")
        write("app/rust-toolchain", "x")
        val check = CargoTrustCheck(20_000, CargoRoots::readManifest) { null }

        val expected = sha256(bytes("app/rust-toolchain"), byteArrayOf(0), bytes("unreadable"), byteArrayOf(0))

        assertEquals("cargo\u0000app\u0000$expected", check.check(folder)!!.single().fingerprint)
    }
}
