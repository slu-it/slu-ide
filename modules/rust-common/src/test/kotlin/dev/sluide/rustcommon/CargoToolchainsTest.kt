package dev.sluide.rustcommon

import dev.sluide.settings.SettingsStore
import dev.sluide.testsupport.LogCapture
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Level
import kotlin.io.path.createDirectories
import kotlin.io.path.setPosixFilePermissions
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// The fake executables are POSIX files with the executable bit, as on Linux and macOS (CI runs both).
class CargoToolchainsTest {
    @TempDir
    lateinit var dir: Path

    private val settings by lazy { CargoSettings(SettingsStore(dir.resolve("settings.properties"))) }
    private val shellCalls = AtomicInteger()
    private var shellAnswer: String? = null
    private var env: Map<String, String> = mapOf("PATH" to "/thoreau/bin:/usr/bin")
    private var homeFolder: Path? = null
    private val home get() = homeFolder ?: dir.resolve("no-home")
    private var homebrew: List<Path> = emptyList()

    private fun toolchains() =
        CargoToolchains(
            settings,
            {
                shellCalls.incrementAndGet()
                shellAnswer
            },
            env,
            home,
            homebrew,
        )

    private fun executable(relative: String): Path {
        val file = dir.resolve(relative)
        file.parent.createDirectories()
        file.writeText("#!/bin/sh\n")
        file.setPosixFilePermissions(PosixFilePermissions.fromString("rwxr-xr-x"))
        return file
    }

    private fun plain(relative: String): Path {
        val file = dir.resolve(relative)
        file.parent.createDirectories()
        file.writeText("#!/bin/sh\n")
        file.setPosixFilePermissions(PosixFilePermissions.fromString("rw-r--r--"))
        return file
    }

    /** What the login-shell script prints: the lookup's `command -v cargo`, `PATH`, `CARGO_HOME` and `RUSTUP_HOME`. */
    private fun printed(
        cargo: Path? = null,
        path: String = "",
        cargoHome: String = "",
        rustupHome: String = "",
    ) = "cargo=${cargo ?: ""}\npath=$path\ncargo_home=$cargoHome\nrustup_home=$rustupHome\n"

    @Test
    fun `nothing found gives null`() {
        assertNull(toolchains().find())
    }

    @Test
    fun `the setting wins over every other source, also over the login shell's cargo`() {
        val chosen = executable("chosen/cargo")
        val inShell = executable("shell/cargo")
        shellAnswer = printed(cargo = inShell)
        settings.apply(chosen.toString())
        val cargoHome = executable("ch/bin/cargo")
        env = env + ("CARGO_HOME" to cargoHome.parent.parent.toString())

        assertEquals(chosen, toolchains().find()?.cargo)
    }

    @Test
    fun `a setting that is missing, not executable or a directory is skipped for the login shell`() {
        val inShell = executable("shell/cargo")
        shellAnswer = printed(cargo = inShell)

        for (bad in listOf(dir.resolve("nowhere/cargo"), plain("plain/cargo"), dir.resolve("plain"))) {
            settings.apply(bad.toString())
            assertEquals(inShell, toolchains().find()?.cargo, bad.toString())
        }
        // Kept as typed.
        assertEquals(dir.resolve("plain").toString(), settings.path)
    }

    @Test
    fun `the login shell's cargo wins over the environment, the home folder and Homebrew`() {
        val inShell = executable("shell/cargo")
        shellAnswer = printed(cargo = inShell)
        val cargoHome = executable("ch/bin/cargo")
        env = env + ("CARGO_HOME" to cargoHome.parent.parent.toString())
        homeFolder = dir.resolve("home")
        executable("home/.cargo/bin/cargo")
        homebrew = listOf(executable("brew/cargo"))

        assertEquals(inShell, toolchains().find()?.cargo)
        assertEquals(1, shellCalls.get())
    }

    @Test
    fun `a login shell cargo that is not an absolute executable file is skipped`() {
        val brew = executable("brew/cargo")
        homebrew = listOf(brew)
        val notExecutable = plain("shell/cargo")

        for (
        answer in
        listOf(
            "cargo=alias cargo='x'\npath=\ncargo_home=\nrustup_home=\n",
            "cargo=cargo\npath=\ncargo_home=\nrustup_home=\n",
            printed(cargo = notExecutable),
            printed(cargo = dir.resolve("shell")),
            printed(),
            "garbage",
        )
        ) {
            shellAnswer = answer
            assertEquals(brew, toolchains().find()?.cargo, answer)
        }
    }

    @Test
    fun `without a login shell answer CARGO_HOME comes next, then HOME's cargo folder, then Homebrew`() {
        shellAnswer = null
        val brew1 = executable("brew1/cargo")
        val brew2 = executable("brew2/cargo")
        homebrew = listOf(dir.resolve("brew0/cargo"), brew1, brew2)
        assertEquals(brew1, toolchains().find()?.cargo)

        homeFolder = dir.resolve("home")
        val inHome = executable("home/.cargo/bin/cargo")
        assertEquals(inHome, toolchains().find()?.cargo)

        val inCargoHome = executable("ch/bin/cargo")
        env = env + ("CARGO_HOME" to dir.resolve("ch").toString())
        assertEquals(inCargoHome, toolchains().find()?.cargo)
    }

    @Test
    fun `an empty CARGO_HOME and a missing home find nothing`() {
        env = env + ("CARGO_HOME" to "")
        homeFolder = null

        assertNull(toolchains().find())
    }

    @Test
    fun `the environment puts cargo's folder first, then the login shell's PATH, and keeps what it sets`() {
        val inShell = executable("shell/bin/cargo")
        executable("shell/bin/rustc")
        shellAnswer = printed(cargo = inShell, path = "/shell/a:/shell/b", cargoHome = "/ch", rustupHome = "/rh")

        val environment = toolchains().find()!!.environment

        assertEquals(
            mapOf<String, String?>(
                "PATH" to "${inShell.parent}${File.pathSeparator}/shell/a:/shell/b",
                "CARGO_HOME" to "/ch",
                "RUSTUP_HOME" to "/rh",
                "RUSTUP_AUTO_INSTALL" to "0",
            ),
            environment,
        )
    }

    @Test
    fun `without the login shell's PATH, CARGO_HOME or RUSTUP_HOME, Thoreau's PATH is used and they are left out`() {
        val inShell = executable("shell/bin/cargo")
        shellAnswer = printed(cargo = inShell)

        assertEquals(
            mapOf<String, String?>(
                "PATH" to "${inShell.parent}${File.pathSeparator}/thoreau/bin:/usr/bin",
                "RUSTUP_AUTO_INSTALL" to "0",
            ),
            toolchains().find()!!.environment,
        )
    }

    @Test
    fun `a chosen cargo gets the login shell's PATH, CARGO_HOME and RUSTUP_HOME too`() {
        val chosen = executable("chosen/cargo")
        settings.apply(chosen.toString())
        shellAnswer =
            printed(cargo = executable("shell/cargo"), path = "/shell/a", cargoHome = "/ch", rustupHome = "/rh")

        val found = toolchains().find()!!

        assertEquals(chosen, found.cargo)
        assertEquals(
            mapOf<String, String?>(
                "PATH" to "${chosen.parent}${File.pathSeparator}/shell/a",
                "CARGO_HOME" to "/ch",
                "RUSTUP_HOME" to "/rh",
                "RUSTUP_AUTO_INSTALL" to "0",
            ),
            found.environment,
        )
        assertEquals(1, shellCalls.get())
    }

    @Test
    fun `a chosen cargo gets Thoreau's PATH when the login shell says nothing`() {
        val chosen = executable("chosen/cargo")
        settings.apply(chosen.toString())
        shellAnswer = null

        assertEquals(
            mapOf<String, String?>(
                "PATH" to "${chosen.parent}${File.pathSeparator}/thoreau/bin:/usr/bin",
                "RUSTUP_AUTO_INSTALL" to "0",
            ),
            toolchains().find()!!.environment,
        )
    }

    @Test
    fun `without any PATH only cargo's folder is on it`() {
        val chosen = executable("chosen/cargo")
        settings.apply(chosen.toString())
        env = emptyMap()

        assertEquals(chosen.parent.toString(), toolchains().find()!!.environment["PATH"])
    }

    @Test
    fun `a link's folder is used when rustc is beside it, else the folder of its target`() {
        val real = executable("real/bin/cargo")
        executable("real/bin/rustc")
        val bare = dir.resolve("bare").createDirectories().resolve("cargo")
        Files.createSymbolicLink(bare, real)
        val withRustc = dir.resolve("withrustc").createDirectories().resolve("cargo")
        Files.createSymbolicLink(withRustc, real)
        executable("withrustc/rustc")

        settings.apply(bare.toString())
        assertEquals(
            bare.parent
                .toRealPath()
                .resolveSibling("real/bin")
                .toString(),
            toolchains().find()!!.environment["PATH"]!!.substringBefore(File.pathSeparator),
        )
        assertEquals(bare, toolchains().find()!!.cargo)

        settings.apply(withRustc.toString())
        assertEquals(
            withRustc.parent.toString(),
            toolchains().find()!!.environment["PATH"]!!.substringBefore(File.pathSeparator),
        )
    }

    @Test
    fun `the lookup is cached, also a null answer, until forget`() {
        val inShell = executable("shell/cargo")
        val found = toolchains()
        assertNull(found.find())
        shellAnswer = printed(cargo = inShell)
        assertNull(found.find())
        assertEquals(1, shellCalls.get())

        found.forget()

        assertEquals(inShell, found.find()?.cargo)
        assertEquals(inShell, found.find()?.cargo)
        assertEquals(2, shellCalls.get())
    }

    @Test
    fun `a change of the cargo path setting forgets the lookup, and a closed bean no longer hears it`() {
        val first = executable("first/cargo")
        val second = executable("second/cargo")
        settings.apply(first.toString())
        val found = toolchains()
        assertEquals(first, found.find()?.cargo)

        settings.apply(second.toString())
        assertEquals(second, found.find()?.cargo)

        found.destroy()
        settings.apply(first.toString())
        assertEquals(second, found.find()?.cargo)
    }

    @Test
    fun `listeners hear a forget and a change of the cargo path, and a closed handle hears nothing`() {
        val found = toolchains()
        val heard = AtomicInteger()
        val handle = found.onForget { heard.incrementAndGet() }

        found.forget()
        assertEquals(1, heard.get())
        settings.apply(executable("chosen/cargo").toString())
        assertEquals(2, heard.get())

        handle.close()
        found.forget()
        assertEquals(2, heard.get())
    }

    @Test
    fun `a listener hears a forget after the lookup is dropped`() {
        val inShell = executable("shell/cargo")
        val found = toolchains()
        assertNull(found.find())
        shellAnswer = printed(cargo = inShell)
        var seen: Path? = null
        found.onForget { seen = found.find()?.cargo }

        found.forget()

        assertEquals(inShell, seen)
    }

    @Test
    fun `two callers at once do one lookup and both get its result`() {
        val inShell = executable("shell/cargo")
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val found =
            CargoToolchains(
                settings,
                {
                    shellCalls.incrementAndGet()
                    started.countDown()
                    check(release.await(30, TimeUnit.SECONDS))
                    printed(cargo = inShell)
                },
                env,
                home,
                homebrew,
            )
        val results = arrayOfNulls<CargoToolchain>(2)
        val callers = (0..1).map { i -> Thread { results[i] = found.find() } }
        try {
            callers[0].start()
            assertTrue(started.await(30, TimeUnit.SECONDS))
            callers[1].start()
            // The second caller waits for the lock the first holds during its lookup.
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
            while (callers[1].state != Thread.State.BLOCKED && System.nanoTime() < deadline) Thread.onSpinWait()
            assertEquals(Thread.State.BLOCKED, callers[1].state)
            release.countDown()
            callers.forEach { it.join(30_000) }

            assertEquals(listOf(inShell, inShell), results.map { it?.cargo })
            assertEquals(1, shellCalls.get())
        } finally {
            release.countDown()
        }
    }

    @Test
    fun `a forget during a lookup is not undone by its result`() {
        val old = executable("old/cargo")
        val fresh = executable("fresh/cargo")
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        shellAnswer = printed(cargo = old)
        val found =
            CargoToolchains(
                settings,
                {
                    started.countDown()
                    check(release.await(30, TimeUnit.SECONDS))
                    shellAnswer
                },
                env,
                home,
                homebrew,
            )
        val pool = Executors.newSingleThreadExecutor()
        try {
            val first = pool.submit<CargoToolchain?> { found.find() }
            assertTrue(started.await(30, TimeUnit.SECONDS))
            found.forget()
            release.countDown()
            assertEquals(old, first.get(30, TimeUnit.SECONDS)?.cargo)

            shellAnswer = printed(cargo = fresh)
            assertEquals(fresh, found.find()?.cargo)
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
    }

    @Test
    fun `a lookup on the FX thread logs a warning, one on another thread does not`() {
        executable("chosen/cargo").also { settings.apply(it.toString()) }
        LogCapture("dev.sluide.rustcommon.CargoToolchains").use { log ->
            toolchains().find()
            assertEquals(emptyList(), log.lines.toList())

            val fx = Thread({ toolchains().find() }, "JavaFX Application Thread")
            fx.start()
            fx.join()

            assertEquals(1, log.lines.size)
            assertEquals(Level.WARNING, log.lines.single().first)
            assertTrue(log.messages().single().contains("FX thread"), log.messages().single())
        }
    }

    @Test
    fun `the login shell script's output parses into what the lookup reads`() {
        val bin = executable("shellbin/cargo").parent
        val output =
            ProcessBuilder("/bin/sh", "-c", LOGIN_SHELL_SCRIPT)
                .also {
                    it.environment().clear()
                    it.environment()["PATH"] = "$bin:/usr/bin:/bin"
                    it.environment()["CARGO_HOME"] = "/some/cargo home"
                    it.environment()["RUSTUP_HOME"] = "/some/rustup"
                }.redirectErrorStream(true)
                .start()
                .let { process ->
                    process.inputStream
                        .readBytes()
                        .toString(Charsets.UTF_8)
                        .also { process.waitFor() }
                }
        // The same markers as loginShellPrints wraps around it, which are not part of this test.
        shellAnswer = output
        env = env + ("PATH" to "/unused")

        val found = toolchains().find()!!

        assertEquals(bin.resolve("cargo"), found.cargo)
        assertEquals("/some/cargo home", found.environment["CARGO_HOME"])
        assertEquals("/some/rustup", found.environment["RUSTUP_HOME"])
        assertEquals("$bin:/usr/bin:/bin", found.environment["PATH"]!!.substringAfter(File.pathSeparator))
    }

    @Test
    fun `relative paths are never taken, as they would be looked up in the working directory`() {
        val working = Path.of("").toAbsolutePath()
        val relativeCargo = working.relativize(executable("rel/bin/cargo"))
        settings.apply(relativeCargo.toString())
        env = env + ("CARGO_HOME" to working.relativize(dir.resolve("rel")).toString())

        assertNull(toolchains().find())

        env = env + ("CARGO_HOME" to "")
        assertNull(toolchains().find())
    }

    @Test
    fun `a cargo reached through a linked folder keeps that folder on the PATH`() {
        val real = dir.resolve("realdir").createDirectories()
        executable("realdir/cargo")
        val linked = Files.createSymbolicLink(dir.resolve("linkdir"), real)
        settings.apply(linked.resolve("cargo").toString())

        assertEquals(linked.toString(), toolchains().find()!!.environment["PATH"]!!.substringBefore(File.pathSeparator))
    }

    @Test
    fun `a lookup of an interrupted thread is not cached`() {
        val inShell = executable("shell/cargo")
        val calls = AtomicInteger()
        val found =
            CargoToolchains(
                settings,
                {
                    if (calls.incrementAndGet() == 1) {
                        // A cancelled shell answers null on an interrupted thread, as loginShellPrints does.
                        Thread.currentThread().interrupt()
                        null
                    } else {
                        printed(cargo = inShell)
                    }
                },
                env,
                home,
                homebrew,
            )
        try {
            assertNull(found.find())
        } finally {
            assertTrue(Thread.interrupted())
        }

        assertEquals(inShell, found.find()?.cargo)
        assertEquals(2, calls.get())
    }

    @Test
    fun `a forget between the end of a lookup and the write of its result is not lost`() {
        val old = executable("old/cargo")
        val fresh = executable("fresh/cargo")
        shellAnswer = printed(cargo = old)
        var hook: () -> Unit = {}
        val found = CargoToolchains(settings, { shellAnswer }, env, home, homebrew, beforeCaching = { hook() })
        hook = { found.forget() }

        assertEquals(old, found.find()?.cargo)
        hook = {}
        shellAnswer = printed(cargo = fresh)

        assertEquals(fresh, found.find()?.cargo)
    }

    @Test
    fun `the login shell script uses plain commands and printf, no command substitution`() {
        // fish before 3.4 rejects $( ), and loginShellPrints asks for syntax every shell understands.
        assertFalse(LOGIN_SHELL_SCRIPT.contains("$("), LOGIN_SHELL_SCRIPT)
        assertFalse(LOGIN_SHELL_SCRIPT.contains("`"), LOGIN_SHELL_SCRIPT)
    }

    @ParameterizedTest
    @ValueSource(strings = ["bash", "zsh"])
    fun `the real login shell prints what the lookup reads`(shell: String) {
        val path =
            listOf("/bin", "/usr/bin", "/opt/homebrew/bin", "/usr/local/bin")
                .map { Path.of(it, shell) }
                .firstOrNull { Files.isExecutable(it) }
        assumeTrue(path != null, "no $shell")
        val bin = executable("shellbin/cargo").parent
        val userHome = dir.resolve("userhome").createDirectories()
        val profile = "export PATH=\"$bin:/usr/bin:/bin\"\nexport CARGO_HOME=\"/ch dir\"\nexport RUSTUP_HOME=/rh\n"
        // bash reads .bash_profile, zsh .zprofile; the empty .zshrc keeps zsh from asking to create one.
        userHome.resolve(".bash_profile").writeText(profile)
        userHome.resolve(".zprofile").writeText(profile)
        userHome.resolve(".zshrc").writeText("")
        val shellEnvironment =
            System.getenv() +
                mapOf("HOME" to userHome.toString(), "ZDOTDIR" to userHome.toString(), "SHELL" to path.toString())
        val found =
            CargoToolchains(settings, CargoToolchains.loginShell(shellEnvironment), env, home, homebrew).find()

        assertEquals(bin.resolve("cargo"), found?.cargo)
        assertEquals(
            mapOf<String, String?>(
                "PATH" to "$bin${File.pathSeparator}$bin:/usr/bin:/bin",
                "CARGO_HOME" to "/ch dir",
                "RUSTUP_HOME" to "/rh",
                "RUSTUP_AUTO_INSTALL" to "0",
            ),
            found?.environment,
        )
    }

    @Test
    fun `the constructor that takes the environment asks the login shell of that environment`() {
        val chosen = executable("chosen/cargo")
        settings.apply(chosen.toString())
        val userHome = dir.resolve("userhome").createDirectories()
        // As LoginShellFindsTest: a sh whose profile in a test home sets what the lookup reads.
        userHome.resolve(".profile").writeText("export PATH=/profile/bin\nexport RUSTUP_HOME=/profile/rustup\n")
        val shellEnvironment = System.getenv() + mapOf("HOME" to userHome.toString(), "SHELL" to "/bin/sh")
        assumeTrue(Files.isExecutable(Path.of("/bin/sh")), "no /bin/sh")

        val found = CargoToolchains(settings, shellEnvironment).find()!!

        assertEquals(chosen, found.cargo)
        assertEquals("${chosen.parent}${File.pathSeparator}/profile/bin", found.environment["PATH"])
        assertEquals("/profile/rustup", found.environment["RUSTUP_HOME"])
        assertEquals("0", found.environment["RUSTUP_AUTO_INSTALL"])
    }

    @Test
    fun `without a login shell the constructor that takes the environment falls back to that environment's PATH`() {
        val chosen = executable("chosen/cargo")
        settings.apply(chosen.toString())

        val found =
            CargoToolchains(
                settings,
                mapOf("SHELL" to dir.resolve("no-shell").toString(), "PATH" to "/env/bin"),
            ).find()!!

        assertEquals("${chosen.parent}${File.pathSeparator}/env/bin", found.environment["PATH"])
    }

    @Test
    fun `the real home and the Homebrew places are those of the machine`() {
        assertEquals(Path.of(System.getProperty("user.home")), CargoToolchains.realHome())
        assertEquals(
            listOf(
                "/opt/homebrew/opt/rustup/bin/cargo",
                "/opt/homebrew/bin/cargo",
                "/usr/local/opt/rustup/bin/cargo",
                "/usr/local/bin/cargo",
            ).map { Path.of(it) },
            CargoToolchains.HOMEBREW_CANDIDATES,
        )
    }
}
