package dev.sluide.rusttests.editor

import com.google.gson.JsonArray
import com.google.gson.JsonParser
import dev.sluide.rustcommon.SERVER_STATUS
import dev.sluide.rusttests.RustRunnable
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * rust-analyzer's runnables as [RustRunnable]s, over the recorded answers (`runnables-files.jsonl` and
 * `runnables-early.jsonl`, contracts in `contracts.md`).
 */
class RunnablesJsonTest {
    private fun parsed(
        name: String,
        requestLine: Int,
    ) = assertNotNull(runnablesOf(runnablesAnswer(name, requestLine)))

    /** Kind, name, ▶ line, lines and whole file of each, in order. */
    private fun shapes(runnables: List<RustRunnable>) =
        runnables.map { "${it.kind} '${it.name}' ${it.nameLine} ${it.lines} ${it.wholeFile}" }

    /**
     * What a listener made before the statuses of the recording [name] after line [after] counted: per status its line
     * and the transitions so far.
     */
    private fun transitionsHeard(
        name: String,
        after: Int,
    ): List<String> {
        var transitions = 0
        val listener = quiescentTransitions { transitions++ }
        return recording(name).filter { it.dir == "out" && it.method == SERVER_STATUS && it.line > after }.map {
            listener(it.message.get("params"))
            "L${it.line} $transitions"
        }
    }

    @Test
    fun `a quiescent status ends a load after one that was not, and as the first one heard`() {
        // L4 and L15 quiescent, L17 and L34 not, L213 quiescent, L226 not, L387 quiescent.
        assertEquals(
            listOf("L4 1", "L15 1", "L17 1", "L34 1", "L213 2", "L226 2", "L387 3"),
            transitionsHeard("runnables-reload", 0),
        )
    }

    @ParameterizedTest
    @CsvSource(
        // Attached during the start's load (not quiescent since L37): its end is L254.
        "runnables-opened, 37, L254 1",
        // Attached during the reload after the Cargo.toml change (not quiescent since L226): its end is L387.
        "runnables-reload, 226, L387 1",
    )
    fun `a listener made while rust-analyzer loads hears the end of that load`(
        name: String,
        after: Int,
        heard: String,
    ) {
        assertEquals(listOf(heard), transitionsHeard(name, after))
    }

    @Test
    fun `a status without a boolean quiescent changes nothing`() {
        var transitions = 0
        val listener = quiescentTransitions { transitions++ }

        listener(JsonParser.parseString("""{"health":"ok","quiescent":false}"""))
        listOf("""{"health":"ok"}""", """{"quiescent":"true"}""", """{"quiescent":[true]}""", "[]", "null").forEach {
            listener(JsonParser.parseString(it))
        }
        listener(null)
        assertEquals(0, transitions)
        listener(JsonParser.parseString("""{"health":"ok","quiescent":true}"""))

        assertEquals(1, transitions)
    }

    @Test
    fun `lib rs gives every located runnable with its kind, name, lines and arguments, and skips the package ones`() {
        // runnables-files L255: 17 runnables, the last two without a location.
        val runnables = parsed("runnables-files", 254)

        assertEquals(
            listOf(
                "MODULE '' 0 0..84 true",
                "MODULE 'a' 1 1..1 false",
                "DOC_TEST 'add_one' 3 3..10 false",
                "DOC_TEST 'Thing::double' 15 15..22 false",
                "MODULE 'tests' 26 25..83 false",
                "TEST 'tests::it_works' 31 29..33 false",
                "TEST 'tests::fails' 36 35..38 false",
                "TEST 'tests::ignored_slow' 42 40..42 false",
                "TEST 'tests::ignored_plain' 46 44..46 false",
                "TEST 'tests::panics' 50 48..52 false",
                "TEST 'tests::panics_wrong' 56 54..58 false",
                "TEST 'tests::prints' 61 60..64 false",
                "TEST 'tests::prints_and_fails' 67 66..71 false",
                "TEST 'tests::thread_panics' 74 73..77 false",
                "TEST 'tests::async_works' 80 79..82 false",
            ),
            shapes(runnables),
        )
        val itWorks = runnables.first { it.name == "tests::it_works" }
        assertEquals(listOf("test", "--package", "demo", "--lib"), itWorks.cargoArgs)
        assertEquals(listOf("tests::it_works", "--exact", "--nocapture", "--include-ignored"), itWorks.executableArgs)
        assertEquals(PROJECT, itWorks.workspaceRoot)
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        value = [
            // A file module covers its file from 0:0: whole file; its inline module is a normal one.
            "src/a.rs | 256 | MODULE 'a' 0 0..16 true; TEST 'a::a_direct' 7 6..9 false; " +
                "MODULE 'a::tests' 12 11..15 false; TEST 'a::tests::a_inner' 14 13..14 false",
            "src/main.rs | 260 | MODULE '' 0 0..8 true; BINARY 'demo' 0 0..2 false; TEST 'main_test' 5 4..7 false",
            // `mod helper;` on line 0 starts at 0:0 too, but its name does not: no whole file.
            "tests/sub/main.rs | 266 | MODULE '' 0 0..6 true; MODULE 'helper' 0 0..0 false; " +
                "TEST 'sub_works' 3 2..5 false",
            "examples/ex.rs | 270 | BINARY 'ex' 0 0..2 false",
            "benches/bb.rs | 272 | BENCH 'bench_add' 4 3..6 false",
        ],
    )
    fun `each file's runnables`(
        file: String,
        requestLine: Int,
        expected: String,
    ) {
        assertEquals(expected.split("; "), shapes(parsed("runnables-files", requestLine)))
    }

    @Test
    fun `the answer before the workspace loaded is no answer, one with only package runnables is an empty one`() {
        // runnables-early L24: one location-less `cargo check --workspace` without a workspace root.
        assertNull(runnablesOf(runnablesAnswer("runnables-early", 18)))

        // The package runnables of examples/ex.rs (runnables-files L271), without its `run ex`.
        val packageOnly =
            JsonArray().apply {
                runnablesAnswer("runnables-files", 270)
                    .asJsonArray
                    .filter { !it.asJsonObject.has("location") }
                    .forEach(::add)
            }
        assertEquals(2, packageOnly.size())
        assertEquals(emptyList(), runnablesOf(packageOnly))
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
        delimiter = '|',
        value = [
            "null result | null",
            "an object | {\"label\": \"test a\"}",
            "an empty list | []",
            "entries of every wrong shape | [1, \"x\", null, [], {}, {\"label\": 3}, {\"label\": \"test a\"}, " +
                "{\"label\": \"test a\", \"location\": 1, \"args\": {}}, " +
                "{\"label\": \"test a\", \"location\": {\"targetRange\": {\"start\": {\"line\": \"x\"}}}, " +
                "\"args\": {\"workspaceRoot\": \"/w\"}}]",
            "an unknown label | [ENTRY]",
            "a root that is no path | [ROOTLESS]",
            "arguments that are no strings | [NUMBERS]",
            "negative lines | [NEGATIVE]",
        ],
    )
    fun `answers of any other shape give no runnable`(
        case: String,
        answer: String,
    ) {
        val json =
            answer
                .replace("ENTRY", entry(label = "cargo check -p demo"))
                .replace("ROOTLESS", entry(root = "\"a\\u0000b\""))
                .replace("NUMBERS", entry(cargoArgs = "[1, 2]"))
                .replace("NEGATIVE", entry(line = -3))
        assertEquals(emptyList(), runnablesOf(JsonParser.parseString(json)), case)
    }

    @Test
    fun `a well-formed entry of the same shape as the hostile ones is read`() {
        val runnables = runnablesOf(JsonParser.parseString("[${entry()}]"))
        assertEquals(listOf("TEST 'a' 2 1..3 false"), shapes(assertNotNull(runnables)))
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(
        delimiter = '|',
        value = [
            "label | REMOVE", "label | 3", "label | null", "label | {}",
            "location | REMOVE", "location | 1", "location | null", "location | []",
            "location.targetRange | REMOVE", "location.targetRange | 1",
            "location.targetRange.start | REMOVE", "location.targetRange.start | 1",
            "location.targetRange.start.line | REMOVE", "location.targetRange.start.line | \"1\"",
            "location.targetRange.start.line | -1", "location.targetRange.start.line | null",
            "location.targetRange.end | REMOVE", "location.targetRange.end | 1",
            "location.targetRange.end.line | REMOVE", "location.targetRange.end.line | \"3\"",
            "location.targetRange.end.line | -1",
            "location.targetSelectionRange | REMOVE", "location.targetSelectionRange | 1",
            "location.targetSelectionRange.start | REMOVE", "location.targetSelectionRange.start | 1",
            "location.targetSelectionRange.start.line | REMOVE", "location.targetSelectionRange.start.line | \"2\"",
            "location.targetSelectionRange.start.line | -1",
            "args | REMOVE", "args | 1", "args | null",
            "args.workspaceRoot | REMOVE", "args.workspaceRoot | 1", "args.workspaceRoot | null",
            "args.workspaceRoot | {}",
            "args.cargoArgs | REMOVE", "args.cargoArgs | 1", "args.cargoArgs | \"test\"", "args.cargoArgs | [1]",
            "args.cargoArgs | [\"test\", null]", "args.cargoArgs | [[]]",
            "args.executableArgs | REMOVE", "args.executableArgs | {}", "args.executableArgs | [true]",
        ],
    )
    fun `an entry with one part missing or of another type is skipped, the well-formed one beside it is read`(
        path: String,
        value: String,
    ) {
        val broken = JsonParser.parseString(entry(label = "test broken")).asJsonObject
        val keys = path.split(".")
        val parent = keys.dropLast(1).fold(broken) { json, key -> json.getAsJsonObject(key) }
        if (value == "REMOVE") parent.remove(keys.last()) else parent.add(keys.last(), JsonParser.parseString(value))

        val runnables = runnablesOf(JsonParser.parseString("[$broken, ${entry()}]"))

        assertEquals(listOf("TEST 'a' 2 1..3 false"), shapes(assertNotNull(runnables)))
    }

    @ParameterizedTest(name = "{0} named at {1}:{2}: {3}")
    @CsvSource(
        delimiter = '|',
        value = [
            "test-mod     | 0 | 0     | true",
            "test-mod a   | 0 | 4     | false",
            "test-mod a   | 1 | 0     | false",
            "test a       | 0 | 0     | false",
            "test-mod     | 0 | \"0\" | false",
            "test-mod     | 0 | null  | false",
        ],
    )
    fun `only a module named at the file's very start covers the whole file`(
        label: String,
        nameLine: Int,
        nameCharacter: String,
        wholeFile: Boolean,
    ) {
        val runnable =
            runnablesOf(
                JsonParser.parseString(
                    "[${entry(label = "$label ", nameLine = nameLine, nameCharacter = nameCharacter)}]",
                ),
            )

        assertEquals(wholeFile, assertNotNull(runnable).single().wholeFile)
    }

    /** One runnable as rust-analyzer writes it, with the given parts. */
    private fun entry(
        label: String = "test a",
        root: String = "\"/w\"",
        cargoArgs: String = "[\"test\"]",
        line: Int = 1,
        nameLine: Int = 2,
        nameCharacter: String = "3",
    ) = """
        {"label": "$label", "kind": "cargo",
         "location": {"targetUri": "file:///w/a.rs",
           "targetRange": {"start": {"line": $line, "character": 0}, "end": {"line": 3, "character": 1}},
           "targetSelectionRange": {"start": {"line": $nameLine, "character": $nameCharacter},
             "end": {"line": $nameLine, "character": 4}}},
         "args": {"workspaceRoot": $root, "cargoArgs": $cargoArgs, "executableArgs": ["a", "--exact"]}}
        """.trimIndent()
}
