package dev.sluide.editors.python

import dev.sluide.localmodels.ArchiveFormat
import dev.sluide.localmodels.Checksum
import dev.sluide.servertools.HttpAnswer
import dev.sluide.servertools.ServerToolFakes
import dev.sluide.servertools.UpdateCheck
import org.junit.jupiter.api.io.TempDir
import java.net.URI
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * The update check against GitHub answers recorded on 2026-11-07 (trimmed to the fields read and three assets); the
 * comparison with the installed version and the pin is tested in server-tools (`ToolUpdatesTest`), and so is the reading
 * of GitHub's answers (`GitHubReleasesTest`); this class pins what is ty's: its repository, name, asset and format.
 */
class TyUpdatesTest {
    @TempDir
    lateinit var dir: Path

    private val latest = resource("releases-latest.json")
    private val ok = HttpAnswer(200, emptyMap(), latest)

    private fun resource(name: String) = checkNotNull(ServerToolFakes::class.java.getResource(name)) { name }.readText()

    private fun updates(fetch: () -> HttpAnswer = { ok }) =
        TyUpdates(TyFakes(dir).tool, fetch, Runnable::run, { it.run() })

    /** The check's answer for [answer], compared with [compared]. */
    private fun interpret(
        answer: HttpAnswer,
        compared: String = "0.0.98",
    ): UpdateCheck {
        var result: UpdateCheck? = null
        updates { answer }.check(compared) { result = it }
        return checkNotNull(result)
    }

    @Test
    fun `a newer release comes with this platform's asset, its size and GitHub's digest`() {
        val available = assertIs<UpdateCheck.Available>(interpret(ok))

        assertEquals("0.0.99", available.version)
        assertEquals(URI("https://github.com/astral-sh/ty/releases/tag/0.0.99"), available.releaseNotes)
        val release = available.release
        assertEquals("0.0.99", release.version)
        assertEquals(
            URI("https://github.com/astral-sh/ty/releases/download/0.0.99/ty-aarch64-unknown-linux-musl.tar.gz"),
            release.url,
        )
        assertEquals(13_659_057, release.bytes)
        assertEquals(
            Checksum.Sha256("1aeb90425e934914f437f30ec7de6f5a55352aa858628903adb08a24a852191e"),
            release.checksum,
        )
        assertEquals(ArchiveFormat.TAR_GZ, release.format)
        assertEquals("ty-aarch64-unknown-linux-musl/ty", release.executable)
    }

    @Test
    fun `an asset of another repository is refused, naming ty`() {
        val answer =
            ok.copy(
                body =
                    latest.replace(
                        "https://github.com/astral-sh/ty/releases/download/0.0.99/ty-aarch64-unknown-linux-musl.tar.gz",
                        "https://github.com/other/ty/releases/download/0.0.99/ty-aarch64-unknown-linux-musl.tar.gz",
                    ),
            )

        assertEquals(
            UpdateCheck.Failed("GitHub lists $FAKE_ASSET of ty 0.0.99 without its size or checksum"),
            interpret(answer),
        )
    }

    @Test
    fun `a missing release names ty`() {
        assertEquals(UpdateCheck.Failed("GitHub has no ty release"), interpret(HttpAnswer(404, emptyMap(), "")))
    }

    @Test
    fun `a tag with a v is the version without it, also as the folder of the install`() {
        val answer = ok.copy(body = latest.replace("\"tag_name\": \"0.0.99\"", "\"tag_name\": \"v0.1.0\""))

        val available = assertIs<UpdateCheck.Available>(interpret(answer, "0.0.99"))
        assertEquals("0.1.0", available.version)
        assertEquals("0.1.0", available.release.version)

        val fakes = TyFakes(dir)
        val installer = fakes.installer()
        installer.update(available.release, null)
        fakes.runQueued()
        assertEquals(
            fakes.root.resolve("0.1.0/ty-aarch64-unknown-linux-musl/ty").toAbsolutePath(),
            installer.installed.get()?.executable,
        )
    }

    @Test
    fun `a release without a usable version is refused, naming ty`() {
        assertEquals(
            UpdateCheck.Failed("GitHub's latest ty release has no usable version"),
            interpret(ok.copy(body = """{"tag_name": "../x"}""")),
        )
        assertEquals(
            UpdateCheck.Failed("GitHub's latest ty release has no usable version"),
            interpret(ok.copy(body = "[]")),
        )
    }
}
