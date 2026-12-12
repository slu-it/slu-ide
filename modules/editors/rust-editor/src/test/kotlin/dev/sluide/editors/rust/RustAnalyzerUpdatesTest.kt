package dev.sluide.editors.rust

import dev.sluide.localmodels.ArchiveFormat
import dev.sluide.localmodels.Checksum
import dev.sluide.servertools.HttpAnswer
import dev.sluide.servertools.UpdateCheck
import org.junit.jupiter.api.io.TempDir
import java.net.URI
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * The update check against rust-analyzer's GitHub answer recorded on 2026-12-12 (`README.md` next to it); the
 * comparison with the installed version and the pin is tested in server-tools (`ToolUpdatesTest`), and so is the
 * reading of GitHub's answers (`GitHubReleasesTest`); this class pins what is rust-analyzer's: its repository, name,
 * asset and format.
 */
class RustAnalyzerUpdatesTest {
    @TempDir
    lateinit var dir: Path

    private val latest =
        checkNotNull(RustAnalyzerUpdatesTest::class.java.getResource("rust-analyzer-releases-latest.json")).readText()
    private val ok = HttpAnswer(200, emptyMap(), latest)

    private fun interpret(
        answer: HttpAnswer,
        compared: String = "2026-11-30",
    ): UpdateCheck {
        var result: UpdateCheck? = null
        RustAnalyzerUpdates(RustFakes(dir).tool, { answer }, Runnable::run, { it.run() }).check(compared) {
            result = it
        }
        return checkNotNull(result)
    }

    @Test
    fun `a newer date tag comes with this platform's gzip, its size and GitHub's digest`() {
        val available = assertIs<UpdateCheck.Available>(interpret(ok))

        assertEquals("2026-12-07", available.version)
        assertEquals(
            URI("https://github.com/rust-lang/rust-analyzer/releases/tag/2026-12-07"),
            available.releaseNotes,
        )
        val release = available.release
        assertEquals("2026-12-07", release.version)
        assertEquals(
            URI(
                "https://github.com/rust-lang/rust-analyzer/releases/download/2026-12-07/" +
                    "rust-analyzer-aarch64-unknown-linux-gnu.gz",
            ),
            release.url,
        )
        assertEquals(15_209_513, release.bytes)
        assertEquals(
            Checksum.Sha256("11f90183ce911c8f9485dd9edfefe56e8cba51fd5e92fef58b06f7c0ddaac174"),
            release.checksum,
        )
        assertEquals(ArchiveFormat.GZIP, release.format)
        assertEquals("rust-analyzer", release.executable)
    }

    @Test
    fun `the installed tag of the release is up to date`() {
        assertEquals(UpdateCheck.UpToDate("2026-12-07"), interpret(ok, "2026-12-07"))
    }

    @Test
    fun `an asset of another repository is refused, naming rust-analyzer`() {
        val answer =
            ok.copy(
                body = latest.replace("/rust-lang/rust-analyzer/releases/download", "/other/ra/releases/download"),
            )

        assertEquals(
            UpdateCheck.Failed("GitHub lists $FAKE_ASSET of rust-analyzer 2026-12-07 without its size or checksum"),
            interpret(answer),
        )
    }

    @Test
    fun `a missing release names rust-analyzer`() {
        assertEquals(
            UpdateCheck.Failed("GitHub has no rust-analyzer release"),
            interpret(HttpAnswer(404, emptyMap(), "")),
        )
    }
}
