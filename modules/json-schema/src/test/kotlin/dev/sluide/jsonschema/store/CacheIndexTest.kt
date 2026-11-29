package dev.sluide.jsonschema.store

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tools.jackson.databind.json.JsonMapper
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText

/** The cache folder: what the index file holds, how it is read back, replaced and kept consistent. */
class CacheIndexTest {
    @TempDir
    lateinit var dir: Path

    private val cache get() = dir.resolve("cache")

    private var staged = 0

    private fun stage(
        url: String,
        text: String,
        root: Boolean = true,
    ): StagedFile {
        Files.createDirectories(dir.resolve("stage"))
        val path = Files.writeString(dir.resolve("stage/${staged++}.part"), text)
        val sha = CacheIndex.sha256(text.toByteArray())
        val size = text.toByteArray().size.toLong()
        return StagedFile(CacheEntry(url, "$sha.json", "2026-01-01T00:00:00Z", sha, size, root), path)
    }

    private fun sha(text: String) = CacheIndex.sha256(text.toByteArray())

    private fun files() =
        cache
            .resolve("files")
            .listDirectoryEntries()
            .map { it.fileName.toString() }
            .sorted()

    private fun indexOf(index: CacheIndex = CacheIndex(cache)) = index.snapshot()

    @Test
    fun `each successful commit raises the generation, a failed one does not`() {
        val index = CacheIndex(cache)
        assertEquals(0L, index.generation)

        index.commit(listOf(stage("https://x.test/a.json", "{}")))
        assertEquals(1L, index.generation)
        index.commit(listOf(stage("https://x.test/a.json", "{\"a\":1}")))
        assertEquals(2L, index.generation)

        val broken = stage("https://x.test/b.json", "{}")
        Files.delete(broken.path)
        runCatching { index.commit(listOf(broken)) }
        assertEquals(2L, index.generation)
    }

    @Test
    fun `the digest is the lower-case sha256 hex of the bytes`() {
        val abc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        val empty = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        assertEquals(abc, CacheIndex.sha256("abc".toByteArray()))
        assertEquals(empty, CacheIndex.sha256(ByteArray(0)))
    }

    @Test
    fun `a committed file is read back, listed in the index and named by its digest`() {
        val index = CacheIndex(cache)
        index.commit(listOf(stage("https://a.test/x.json", """{"a":1}""")))

        assertEquals("""{"a":1}""", index.readText("https://a.test/x.json"))
        assertEquals(listOf("${sha("""{"a":1}""")}.json"), files())
        assertEquals(setOf("https://a.test/x.json"), index.snapshot().keys)
        val entry = index.snapshot().getValue("https://a.test/x.json")
        assertEquals(
            CacheEntry(
                "https://a.test/x.json",
                "${sha("""{"a":1}""")}.json",
                "2026-01-01T00:00:00Z",
                sha("""{"a":1}"""),
                7,
                true,
            ),
            entry,
        )
        assertEquals(emptyList<Path>(), dir.resolve("stage").listDirectoryEntries())
    }

    @Test
    fun `the index file is JSON with a version and its entries sorted by address`() {
        val index = CacheIndex(cache)
        index.commit(
            listOf(stage("https://b.test/2.json", "{}", root = false), stage("https://a.test/1.json", """{"a":1}""")),
        )

        val root = JsonMapper().readTree(cache.resolve("index.json").readText())
        assertEquals(1, root.get("version").asInt())
        val entries = root.get("entries").values().toList()
        assertEquals(
            listOf("https://a.test/1.json", "https://b.test/2.json"),
            entries.map { it.get("url").stringValue() },
        )
        val second = entries[1]
        assertEquals("${sha("{}")}.json", second.get("file").stringValue())
        assertEquals("2026-01-01T00:00:00Z", second.get("fetched").stringValue())
        assertEquals(sha("{}"), second.get("sha256").stringValue())
        assertTrue(second.get("bytes").isNumber)
        assertEquals(2, second.get("bytes").asInt())
        assertTrue(second.get("root").isBoolean)
        assertFalse(second.get("root").booleanValue())
        assertTrue(entries[0].get("root").booleanValue())
        assertEquals(
            listOf("files", "index.json"),
            cache.listDirectoryEntries().map { it.fileName.toString() }.sorted(),
        )
    }

    @Test
    fun `entries are written sorted by address, whatever order they came in`() {
        val index = CacheIndex(cache)
        index.commit(listOf("d", "b", "e", "a", "c").map { stage("https://a.test/$it.json", "{\"n\":\"$it\"}") })

        val urls =
            JsonMapper().readTree(cache.resolve("index.json").readText()).get("entries").values().map {
                it.get("url").stringValue()
            }
        assertEquals(listOf("a", "b", "c", "d", "e").map { "https://a.test/$it.json" }, urls)
    }

    @Test
    fun `a new store on the folder reads what an earlier one wrote`() {
        CacheIndex(cache).commit(listOf(stage("https://a.test/x.json", """{"a":1}""", root = false)))

        val again = CacheIndex(cache)
        assertEquals("""{"a":1}""", again.readText("https://a.test/x.json"))
        assertFalse(again.snapshot().getValue("https://a.test/x.json").root)
    }

    @Test
    fun `a commit adds to the entries that are on disk, also those another store wrote`() {
        val first = CacheIndex(cache)
        val second = CacheIndex(cache)
        first.commit(listOf(stage("https://a.test/1.json", "{}")))
        second.commit(listOf(stage("https://a.test/2.json", """{"a":2}""")))

        assertEquals(setOf("https://a.test/1.json", "https://a.test/2.json"), CacheIndex(cache).snapshot().keys)
        assertEquals(setOf("https://a.test/1.json", "https://a.test/2.json"), second.snapshot().keys)
    }

    @Test
    fun `a url that was a root stays one, a closure file becomes one when asked for`() {
        val index = CacheIndex(cache)
        index.commit(listOf(stage("https://a.test/x.json", "{}", root = true)))
        index.commit(listOf(stage("https://a.test/x.json", "{}", root = false)))
        assertTrue(index.snapshot().getValue("https://a.test/x.json").root)

        index.commit(listOf(stage("https://a.test/y.json", """{"y":1}""", root = false)))
        assertFalse(index.snapshot().getValue("https://a.test/y.json").root)
        index.commit(listOf(stage("https://a.test/y.json", """{"y":1}""", root = true)))
        assertTrue(index.snapshot().getValue("https://a.test/y.json").root)
        assertTrue(CacheIndex(cache).snapshot().getValue("https://a.test/y.json").root)
    }

    @Test
    fun `two addresses with the same content share one file`() {
        val index = CacheIndex(cache)
        index.commit(listOf(stage("https://a.test/1.json", "{}"), stage("https://a.test/2.json", "{}")))

        assertEquals(listOf("${sha("{}")}.json"), files())
        assertEquals("{}", index.readText("https://a.test/1.json"))
        assertEquals("{}", index.readText("https://a.test/2.json"))
    }

    @Test
    fun `a file whose content was replaced is removed unless another address still uses it`() {
        val index = CacheIndex(cache)
        index.commit(
            listOf(
                stage("https://a.test/1.json", """{"v":1}"""),
                stage("https://a.test/2.json", "{}"),
                stage("https://a.test/3.json", "{}"),
            ),
        )
        assertEquals(2, files().size)

        index.commit(
            listOf(stage("https://a.test/1.json", """{"v":2}"""), stage("https://a.test/2.json", """{"w":1}""")),
        )

        assertEquals(listOf(sha("""{"v":2}"""), sha("""{"w":1}"""), sha("{}")).map { "$it.json" }.sorted(), files())
        assertEquals("{}", index.readText("https://a.test/3.json"))
        assertEquals("""{"v":2}""", index.readText("https://a.test/1.json"))
    }

    @Test
    fun `a file that is already in the cache is not moved again`() {
        val index = CacheIndex(cache)
        index.commit(listOf(stage("https://a.test/1.json", "{}")))
        val again = stage("https://a.test/2.json", "{}")
        index.commit(listOf(again))

        // The staged copy stays where it was: the staging folder is the downloader's to remove.
        assertTrue(Files.exists(again.path))
        assertEquals(1, files().size)
    }

    @Test
    fun `a commit that cannot write the index takes back the files it added`() {
        val index = CacheIndex(cache)
        index.commit(listOf(stage("https://a.test/old.json", """{"old":1}""")))
        Files.delete(cache.resolve("index.json"))
        Files.createDirectories(cache.resolve("index.json"))

        val failed = runCatching { index.commit(listOf(stage("https://a.test/new.json", """{"new":1}"""))) }

        assertTrue(failed.exceptionOrNull() is java.io.IOException, failed.toString())
        assertEquals(listOf("${sha("""{"old":1}""")}.json"), files())
        assertEquals(
            listOf("files", "index.json"),
            cache.listDirectoryEntries().map { it.fileName.toString() }.sorted(),
        )
        assertEquals(setOf("https://a.test/old.json"), index.snapshot().keys)
    }

    // Reading back

    @Test
    fun `an address that is not cached has no text and is not there`() {
        val index = CacheIndex(cache)
        assertNull(index.readText("https://a.test/none.json"))
        assertFalse(index.has("https://a.test/none.json"))
        assertEquals(emptyMap<String, CacheEntry>(), index.snapshot())
    }

    @Test
    fun `a file changed on disk or deleted is not read and a deleted one is not there`() {
        val index = CacheIndex(cache)
        index.commit(listOf(stage("https://a.test/x.json", """{"a":1}""")))
        assertTrue(index.has("https://a.test/x.json"))
        val file = cache.resolve("files/${sha("""{"a":1}""")}.json")

        Files.writeString(file, """{"a":2}""")
        assertNull(index.readText("https://a.test/x.json"))
        assertTrue(index.has("https://a.test/x.json"))
        Files.delete(file)
        assertNull(index.readText("https://a.test/x.json"))
        assertFalse(index.has("https://a.test/x.json"))
    }

    @Test
    fun `a good read does not look at the index on disk`() {
        val index = CacheIndex(cache)
        index.commit(listOf(stage("https://a.test/x.json", """{"v":1}""")))
        Files.writeString(cache.resolve("index.json"), """{"version":1,"entries":[]}""")

        assertEquals("""{"v":1}""", index.readText("https://a.test/x.json"))
        assertEquals(setOf("https://a.test/x.json"), index.snapshot().keys)
    }

    @Test
    fun `an entry that another store dropped from the index has no text any more`() {
        val reader = CacheIndex(cache)
        reader.commit(listOf(stage("https://a.test/x.json", """{"v":1}""")))
        Files.writeString(cache.resolve("index.json"), """{"version":1,"entries":[]}""")
        Files.delete(cache.resolve("files/${sha("""{"v":1}""")}.json"))

        assertNull(reader.readText("https://a.test/x.json"))
        assertEquals(emptyMap<String, CacheEntry>(), reader.snapshot())
    }

    @Test
    fun `a cache file that cannot be read as a file gives no text`() {
        val index = CacheIndex(cache)
        index.commit(listOf(stage("https://a.test/x.json", """{"v":1}""")))
        val file = cache.resolve("files/${sha("""{"v":1}""")}.json")
        Files.delete(file)
        Files.createDirectory(file)

        assertNull(index.readText("https://a.test/x.json"))
    }

    @Test
    fun `a store that holds an old index finds a file another store replaced`() {
        val reader = CacheIndex(cache)
        val writer = CacheIndex(cache)
        writer.commit(listOf(stage("https://a.test/x.json", """{"v":1}""")))
        assertEquals("""{"v":1}""", reader.readText("https://a.test/x.json"))

        writer.commit(listOf(stage("https://a.test/x.json", """{"v":2}""")))

        assertEquals("""{"v":2}""", reader.readText("https://a.test/x.json"))
        assertEquals(sha("""{"v":2}"""), reader.snapshot().getValue("https://a.test/x.json").sha256)
    }

    // A damaged index

    private fun valid(url: String = "https://a.test/ok.json"): String {
        val sha = sha("{}")
        return """{"url":"$url","file":"$sha.json","fetched":"2026-01-01T00:00:00Z",""" +
            """"sha256":"$sha","bytes":2,"root":true}"""
    }

    private fun withIndex(text: String): CacheIndex {
        Files.createDirectories(cache.resolve("files"))
        Files.writeString(cache.resolve("files/${sha("{}")}.json"), "{}")
        Files.writeString(cache.resolve("index.json"), text)
        return CacheIndex(cache)
    }

    @Test
    fun `an index that is no JSON, no object or has no entries list is an empty cache`() {
        val texts = listOf("", "{not json", "[]", "\"x\"", "null", "{}")
        (texts + listOf("""{"entries":{}}""", """{"entries":"x"}""", """{"entries":null}""")).forEach {
            assertEquals(emptyMap<String, CacheEntry>(), withIndex(it).snapshot(), it)
        }
    }

    @Test
    fun `entries held in an object instead of a list are no entries`() {
        assertEquals(emptyMap<String, CacheEntry>(), withIndex("""{"entries":{"k":${valid()}}}""").snapshot())
    }

    @Test
    fun `an entry that is incomplete or of the wrong kind is skipped and the others are kept`() {
        val sha = sha("{}")
        val bad =
            listOf(
                """{"file":"$sha.json","fetched":"f","sha256":"$sha","bytes":2,"root":true}""",
                """{"url":"u","fetched":"f","sha256":"$sha","bytes":2,"root":true}""",
                """{"url":"u","file":"$sha.json","sha256":"$sha","bytes":2,"root":true}""",
                """{"url":"u","file":"$sha.json","fetched":"f","bytes":2,"root":true}""",
                """{"url":"u","file":"$sha.json","fetched":"f","sha256":"$sha","root":true}""",
                """{"url":"u","file":"$sha.json","fetched":"f","sha256":"$sha","bytes":2}""",
                """{"url":5,"file":"$sha.json","fetched":"f","sha256":"$sha","bytes":2,"root":true}""",
                """{"url":"u","file":"$sha.json","fetched":"f","sha256":"$sha","bytes":"2","root":true}""",
                """{"url":"u","file":"$sha.json","fetched":"f","sha256":"$sha","bytes":2,"root":"true"}""",
                "5",
                "null",
                "[]",
            )
        val snapshot = withIndex("""{"version":1,"entries":[${(bad + valid()).joinToString(",")}]}""").snapshot()

        assertEquals(setOf("https://a.test/ok.json"), snapshot.keys)
    }

    @Test
    fun `an entry that names a file by anything but a digest name is skipped`() {
        val sha = sha("{}")
        val names =
            listOf(
                "../$sha.json",
                "$sha.json/../x",
                "abc.json",
                "${sha.uppercase()}.json",
                "$sha.txt",
                sha,
                "${sha}0.json",
                "sub/$sha.json",
                "",
            )
        names.forEach { name ->
            val entry = """{"url":"u","file":"$name","fetched":"f","sha256":"$sha","bytes":2,"root":true}"""
            assertEquals(emptyMap<String, CacheEntry>(), withIndex("""{"entries":[$entry]}""").snapshot(), name)
        }
    }

    @Test
    fun `entries are read with all their fields`() {
        val entry = withIndex("""{"entries":[${valid()}]}""").snapshot().getValue("https://a.test/ok.json")

        assertEquals(
            CacheEntry("https://a.test/ok.json", "${sha("{}")}.json", "2026-01-01T00:00:00Z", sha("{}"), 2, true),
            entry,
        )
    }

    @Test
    fun `a root flag that is false is read as false`() {
        val sha = sha("{}")
        val text =
            """{"entries":[{"url":"u","file":"$sha.json","fetched":"f","sha256":"$sha",""" +
                """"bytes":2,"root":false}]}"""
        assertFalse(withIndex(text).snapshot().getValue("u").root)
    }
}
