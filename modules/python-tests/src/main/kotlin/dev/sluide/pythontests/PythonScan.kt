package dev.sluide.pythontests

enum class PythonRunKind { TEST, CLASS, MAIN }

/**
 * Something to run in a Python text. [names]: the enclosing classes, then the own name (empty for [PythonRunKind.MAIN]).
 * Lines are 0-based; [lines] goes from the first decorator to the last line of the body.
 */
data class PythonRunnable(
    val kind: PythonRunKind,
    val names: List<String>,
    val nameLine: Int,
    val lines: IntRange,
)

/**
 * The runnables of [text] in document order; MAIN also when the file is no test file (the caller filters TEST and
 * CLASS). Works on the text alone, in one pass; text that is no valid Python gives what could be made of it.
 */
fun scanPython(
    text: String,
    names: PytestNames,
): List<PythonRunnable> = Collector(names).collect(Outline().read(text))

/** What pytest would collect of [outline]'s blocks (`_pytest/python.py`, `_pytest/unittest.py`). */
private class Collector(
    private val names: PytestNames,
) {
    private val runnables = mutableListOf<PythonRunnable>()

    fun collect(outline: Block): List<PythonRunnable> {
        members(outline, emptyList(), testCase = false)
        return runnables
    }

    /** The members of the module or of the collected class [block], whose names are [path]. */
    private fun members(
        block: Block,
        path: List<String>,
        testCase: Boolean,
    ) {
        // Of a name defined twice Python keeps the last.
        val last = block.children.associateBy { it.name }
        for (child in block.children) {
            when {
                child.kind == BlockKind.MAIN -> add(PythonRunKind.MAIN, emptyList(), child)

                last[child.name] !== child -> continue

                child.kind == BlockKind.FUNCTION -> function(child, path, testCase)

                // unittest knows no classes within a TestCase.
                !testCase -> klass(child, path + child.name)
            }
        }
    }

    private fun function(
        function: Block,
        path: List<String>,
        testCase: Boolean,
    ) {
        val named = if (testCase) function.name.startsWith("test") else names.isTestFunction(function.name)
        if (named && !function.isFixture) add(PythonRunKind.TEST, path + function.name, function)
    }

    private fun klass(
        klass: Block,
        path: List<String>,
    ) {
        if (!klass.isTestCase && !names.isTestClass(klass.name)) return
        if (klass.testFlag == false || klass.isDataclass || klass.hasDataBase) return
        // pytest cannot make an instance of a class with its own constructor; unittest makes a TestCase's itself.
        if (!klass.isTestCase && klass.hasConstructor) return
        add(PythonRunKind.CLASS, path, klass)
        members(klass, path, klass.isTestCase)
    }

    private fun add(
        kind: PythonRunKind,
        path: List<String>,
        block: Block,
    ) {
        runnables.add(PythonRunnable(kind, path, block.nameLine, block.firstLine..block.lastLine))
    }
}
