package dev.sluide.pythoncommon

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.nio.file.Path
import kotlin.test.assertEquals

class PythonFilesTest {
    @ParameterizedTest
    @CsvSource(
        "a.py, true, true",
        "A.PY, true, true",
        "a.pyw, true, true",
        "A.Pyw, true, true",
        "a.pyi, true, false",
        "A.PYI, true, false",
        "a.pyc, false, false",
        "a.py.txt, false, false",
        "py, false, false",
        "src/.py, true, true",
        "a, false, false",
        "/, false, false",
    )
    fun `python files go by their extension`(
        name: String,
        source: Boolean,
        runnable: Boolean,
    ) {
        assertEquals(source, isPythonSource(Path.of(name)), "source")
        assertEquals(runnable, isRunnablePython(Path.of(name)), "runnable")
    }
}
