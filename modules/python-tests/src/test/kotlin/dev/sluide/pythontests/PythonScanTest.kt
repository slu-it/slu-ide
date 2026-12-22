package dev.sluide.pythontests

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.Test
import kotlin.test.assertEquals

internal fun scanned(
    text: String,
    names: PytestNames = PytestNames.DEFAULTS,
) = scanPython(text.trimIndent(), names)

/** Each runnable as `TEST TestA.test_m`. */
internal fun found(
    text: String,
    names: PytestNames = PytestNames.DEFAULTS,
) = scanned(text, names).map(::label)

internal fun label(runnable: PythonRunnable) = "${runnable.kind} ${runnable.names.joinToString(".")}".trimEnd()

class PythonScanTest {
    @Test
    fun `a base is looked for around the class too`() {
        val runnables =
            found(
                """
                class Base:
                    __test__ = False
                class TestA:
                    class TestB(Base):
                        def test_b(self): pass
                """,
            )

        assertEquals(listOf("CLASS TestA"), runnables)
    }

    @Test
    fun `functions and methods of collected classes are tests, classes by their names`() {
        val runnables =
            found(
                """
                def test_a():
                    pass

                async def test_b():
                    pass

                def helper():
                    pass

                class TestC:
                    def test_d(self):
                        pass

                    async def test_e(self):
                        pass

                    def helper(self):
                        pass

                class Helper:
                    def test_f(self):
                        pass
                """,
            )

        assertEquals(
            listOf("TEST test_a", "TEST test_b", "CLASS TestC", "TEST TestC.test_d", "TEST TestC.test_e"),
            runnables,
        )
    }

    @Test
    fun `the config's names decide`() {
        val names = PytestNames(emptyList(), listOf("Check"), listOf("it_", "*_spec"))

        val runnables =
            found(
                """
                def it_works(): pass
                def a_spec(): pass
                def test_a(): pass
                class CheckA:
                    def it_b(self): pass
                class TestB:
                    def it_c(self): pass
                """,
                names,
            )

        assertEquals(listOf("TEST it_works", "TEST a_spec", "CLASS CheckA", "TEST CheckA.it_b"), runnables)
    }

    @Test
    fun `the lines go from the first decorator to the last line of the body`() {
        val runnables =
            scanned(
                """
                import x
                @pytest.mark.parametrize(
                    "a",
                    [1, 2],
                )
                @other
                def test_a(a):
                    x = ${'"'}${'"'}${'"'}
                text
                ${'"'}${'"'}${'"'}

                    # trailing comment

                class TestB:
                    async \
                        def test_c(self):
                        foo(
                        )
                    # comment

                def test_d(): pass
                def test_e(
                ): pass
                """,
            )

        assertEquals(
            listOf(
                PythonRunnable(PythonRunKind.TEST, listOf("test_a"), 6, 1..9),
                PythonRunnable(PythonRunKind.CLASS, listOf("TestB"), 13, 13..17),
                PythonRunnable(PythonRunKind.TEST, listOf("TestB", "test_c"), 15, 14..17),
                PythonRunnable(PythonRunKind.TEST, listOf("test_d"), 20, 20..20),
                PythonRunnable(PythonRunKind.TEST, listOf("test_e"), 21, 21..22),
            ),
            runnables,
        )
    }

    @Test
    fun `if, else, try, with and loops do not hide what they define`() {
        val runnables =
            found(
                """
                if X:
                    def test_a(): pass
                else:
                    def test_b(): pass
                try:
                    class TestC:
                        with x:
                            def test_d(self): pass
                except E:
                    pass
                for i in y:
                    def test_e(): pass
                """,
            )

        assertEquals(listOf("TEST test_a", "TEST test_b", "CLASS TestC", "TEST TestC.test_d", "TEST test_e"), runnables)
    }

    @Test
    fun `nothing inside a function counts`() {
        val runnables =
            found(
                """
                def test_a():
                    def test_b(): pass
                    class TestC:
                        def test_d(self): pass

                async def helper():
                    if x:
                        def test_e(): pass

                class TestF:
                    def helper(self):
                        def test_g(): pass
                """,
            )

        assertEquals(listOf("TEST test_a", "CLASS TestF"), runnables)
    }

    @Test
    fun `a fixture is no test`() {
        val runnables =
            found(
                """
                @pytest.fixture
                def test_a(): pass
                @fixture(scope="module")
                def test_b(): pass
                @pytest_asyncio.fixture
                async def test_c(): pass
                @other
                @pytest.fixture()
                @other
                def test_d(): pass
                @pytest.mark.skip
                def test_e(): pass
                @fixtures.data
                def test_f(): pass
                class TestG:
                    @fixture
                    def test_h(self): pass
                    def test_i(self): pass
                """,
            )

        assertEquals(listOf("TEST test_e", "TEST test_f", "CLASS TestG", "TEST TestG.test_i"), runnables)
    }

    @Test
    fun `a TestCase counts whatever its name, and its test methods whatever the function names`() {
        val names = PytestNames(emptyList(), listOf("Check"), listOf("check"))

        val runnables =
            found(
                """
                class A(unittest.TestCase):
                    def test_a(self): pass
                    def testB(self): pass
                    def check_c(self): pass
                class B(IsolatedAsyncioTestCase):
                    async def test_d(self): pass
                class C(Base, django.test.TransactionTestCase[int], metaclass=M):
                    def test_e(self): pass
                class D(A):
                    def test_f(self): pass
                class E(Base, Imported):
                    def test_g(self): pass
                class F(TestCaseMixin):
                    def test_h(self): pass
                """,
                names,
            )

        assertEquals(
            listOf(
                "CLASS A",
                "TEST A.test_a",
                "TEST A.testB",
                "CLASS B",
                "TEST B.test_d",
                "CLASS C",
                "TEST C.test_e",
                "CLASS D",
                "TEST D.test_f",
            ),
            runnables,
        )
    }

    @Test
    fun `a base of the same file is looked up in the classes around it`() {
        val runnables =
            found(
                """
                class Base(TestCase):
                    pass
                class TestOuter:
                    class Base:
                        pass
                    class Inner(Base):
                        def test_a(self): pass
                class Sub(Base):
                    def test_b(self): pass
                """,
            )

        assertEquals(
            listOf("CLASS Base", "CLASS TestOuter", "CLASS Sub", "TEST Sub.test_b"),
            runnables,
        )
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "class TestX:\n    def __init__(self): pass",
            "class TestX:\n    def __new__(cls): pass",
            "class TestX:\n    if a:\n        def __init__(self): pass",
            "class TestX:\n    __test__ = False",
            "class TestX:\n    __test__: bool = False",
            "class TestX: __test__ = False",
            "@dataclass\nclass TestX:\n    pass",
            "@dataclass(frozen=True)\nclass TestX:\n    pass",
            "@dataclasses.dataclass\nclass TestX:\n    pass",
            "@dataclasses.dataclass()\n@other\nclass TestX:\n    pass",
            "class TestX(Enum):\n    pass",
            "class TestX(enum.IntFlag):\n    pass",
            "class TestX(str, enum.StrEnum):\n    pass",
            "class TestX(Protocol[T]):\n    pass",
            "class TestX(typing.NamedTuple):\n    pass",
            "class TestX(unittest.TestCase):\n    __test__ = False",
            "class TestX(Base): __test__ = False",
            "class TestX:\n    __test__,= False,",
            "class TestX:\n    a = 1; __test__ = False",
            "class TestX:\n    __test__ = False; a = 1",
            "class TestX: x = 1; __test__ = False",
            "class Base:\n    def __init__(self): pass\nclass TestX(Base):\n    pass",
            "class Base:\n    def __new__(cls): pass\nclass Mid(Base):\n    pass\nclass TestX(Mid):\n    pass",
            "class Base:\n    __test__ = False\nclass TestX(object, Base):\n    pass",
            "class Base:\n    __test__ = False\nclass On:\n    __test__ = True\nclass TestX(Base, On):\n    pass",
            "class Base(TestCase):\n    __test__ = False\nclass TestX(Base):\n    pass",
            "@dataclass\nclass Base:\n    pass\nclass TestX(Base):\n    pass",
            "class Base(NamedTuple):\n    pass\nclass TestX(Base):\n    pass",
            "class Base(Protocol):\n    pass\nclass TestX(Base):\n    pass",
            "class TestX(Exception):\n    pass",
            "class TestX(ValueError):\n    pass",
            "class TestX(PythonFinalizationError):\n    pass",
            "class Base(BaseException):\n    pass\nclass TestX(Base):\n    pass",
            "class TestX[T](Enum):\n    pass",
            "@dataclass\nclass TestX(TestCase):\n    pass",
            "class TestX(TestCase, Protocol):\n    pass",
        ],
    )
    fun `a class that pytest refuses has no runnable, nor has anything in it`(header: String) {
        val text = "$header\n    def test_a(self): pass\n    class TestInner:\n        def test_b(self): pass\n"
        val after = "def test_after(): pass"

        assertEquals(listOf("TEST test_after"), found(text + after))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "class TestX(TestCase):\n    def __init__(self): pass",
            "class TestX(TestCase):\n    def __new__(cls): pass",
            "class TestX:\n    __test__ = True",
            "class Base:\n    __test__ = False\nclass TestX(Base):\n    __test__ = True",
            "class Base:\n    __test__ = False\nclass On:\n    __test__ = True\nclass TestX(On, Base):\n    pass",
            "class Base:\n    def __init__(self): pass\nclass Base:\n    pass\nclass TestX(Base):\n    pass",
            "class TestX(TestX):\n    pass",
            "class Base(TestX):\n    pass\nclass TestX(Base):\n    pass",
            "class Base:\n    def __init__(self): pass\nclass TestX(Base, TestCase):\n    pass",
            "class ValueError:\n    pass\nclass TestX(ValueError):\n    pass",
            "class TestX(errors.ValueError):\n    pass",
            "class TestX(CustomError):\n    pass",
            "class TestX:\n    __test__ = False\n    __test__ = True",
            "class TestX:\n    x.__test__ = False",
            "class TestX:\n    __test__ == False",
            "class TestX(Base, metaclass=EnumMeta):\n    pass",
            "class TestX(Base[Enum]):\n    pass",
            "class TestX(Base[a, Enum]):\n    pass",
            "class TestX(Base[a, Enum[b]]):\n    pass",
            "class TestX(Base, isFlag=True):\n    pass",
            "class TestX:\n    __test__ = flag",
            "class TestX(Base, '.Enum'):\n    pass",
            "class TestX(*Protocol):\n    pass",
            "class TestX(namedtuple('a', 'b')):\n    pass",
            "@other.dataclass\nclass TestX:\n    pass",
            "class TestX(Base):\n    def init(self):\n        def __init__(): pass",
        ],
    )
    fun `what only looks like a refusal keeps the class`(header: String) {
        assertEquals(listOf("CLASS TestX", "TEST TestX.test_a"), found("$header\n    def test_a(self): pass"))
    }

    @Test
    fun `a nested class counts inside a collected class, a TestCase only outside another`() {
        val runnables =
            found(
                """
                class TestA:
                    class TestB:
                        class TestC:
                            def test_a(self): pass
                    class Helper:
                        class TestD:
                            def test_b(self): pass
                    class Case(TestCase):
                        def test_c(self): pass
                class Helper:
                    class TestE:
                        def test_d(self): pass
                    class Case(TestCase):
                        def test_e(self): pass
                class Outer(TestCase):
                    class Inner(TestCase):
                        def test_f(self): pass
                    class TestInner:
                        def test_g(self): pass
                    def test_h(self): pass
                """,
            )

        assertEquals(
            listOf(
                "CLASS TestA",
                "CLASS TestA.TestB",
                "CLASS TestA.TestB.TestC",
                "TEST TestA.TestB.TestC.test_a",
                "CLASS TestA.Case",
                "TEST TestA.Case.test_c",
                "CLASS Outer",
                "TEST Outer.test_h",
            ),
            runnables,
        )
    }

    @Test
    fun `class headers in all their forms`() {
        val runnables =
            found(
                """
                class TestA[T: int](Base[T], metaclass=M):
                    def test_a[U](self) -> dict[str, int]: pass
                class TestB(
                    Base,  # a comment
                    other.TestCase,
                ):
                    def test_b(self): pass
                class TestC(): pass
                class TestD[T]:
                    pass
                """,
            )

        assertEquals(
            listOf(
                "CLASS TestA",
                "TEST TestA.test_a",
                "CLASS TestB",
                "TEST TestB.test_b",
                "CLASS TestC",
                "CLASS TestD",
            ),
            runnables,
        )
    }

    @Test
    fun `of a name defined twice only the last definition counts`() {
        val runnables =
            scanned(
                """
                def test_a(): pass
                def test_a(): pass
                def test_b(): pass
                @fixture
                def test_b(): pass
                class TestC:
                    def test_d(self): pass
                class TestC:
                    def test_e(self): pass
                    def test_e(self): pass
                class TestF:
                    def test_e(self): pass
                """,
            )

        assertEquals(
            listOf("TEST test_a 1", "CLASS TestC 7", "TEST TestC.test_e 9", "CLASS TestF 10", "TEST TestF.test_e 11"),
            runnables.map { "${label(it)} ${it.nameLine}" },
        )
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "if __name__ == \"__main__\":",
            "if __name__ == '__main__':",
            "if '__main__' == __name__:",
            "if'__main__' == __name__:",
            "if (__name__ == \"__main__\"):",
            "if ((\"__main__\" == __name__)):",
            "if __name__ \\\n        == '__main__':",
        ],
    )
    fun `a module-level main block is runnable`(header: String) {
        val text = "def f(): pass\n$header\n    f()\n\n    def test_in_main(): pass\nelse:\n    def test_else(): pass"
        val line = 1
        val nameLines = header.count { it == '\n' }

        assertEquals(
            listOf(
                PythonRunnable(PythonRunKind.MAIN, emptyList(), line, line..line + nameLines + 3),
                PythonRunnable(
                    PythonRunKind.TEST,
                    listOf("test_else"),
                    line + nameLines + 5,
                    (line + nameLines + 5)..(line + nameLines + 5),
                ),
            ),
            scanned(text),
        )
    }

    @Test
    fun `a one-line main block and several of them`() {
        val runnables = scanned("if __name__ == '__main__': main()\nif __name__ == '__main__': pass")

        assertEquals(listOf(0..0, 1..1), runnables.map { it.lines })
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "if x __name__ == '__main__'): pass",
            "if (__name__ == '__main__' x: pass",
            "if __name__ != '__main__':",
            "if __name__ == '__main__'",
            "if (__name__ == '__main__'}:",
            "elif __name__ == '__main__':",
            "while __name__ == '__main__':",
            "if __name__ == '__main__' and x:",
            "if __name__ == 'main':",
            "if name == '__main__':",
            "if __name__ == __main__:",
            "if x:\n    pass\nif x:\n    if __name__ == '__main__':",
            "def f():\n    if __name__ == '__main__':",
        ],
    )
    fun `what only looks like a main block is none`(header: String) {
        val text = "$header\n        pass\ndef test_a(): pass"

        assertEquals(listOf("TEST test_a"), found(text))
    }

    @Test
    fun `a def or class without a name is none`() {
        val everything = PytestNames(emptyList(), listOf("*"), listOf("*"))

        assertEquals(emptyList(), found("def (x): pass\nclass (y): pass\nclass\ndef", everything))
    }

    @Test
    fun `a class with type parameters has its bases read`() {
        assertEquals(listOf("CLASS A"), found("class A[T](TestCase):\n    pass"))
    }

    @Test
    fun `of a very long header only the first part is read`() {
        // `class A[T](x,...,TestCase):` has TestCase as token 6 + 2n; 10 000 tokens are kept.
        fun header(others: Int) = "class A[T](" + "x,".repeat(others) + "TestCase):\n    pass"

        assertEquals(listOf("CLASS A"), found(header(4_996)))
        assertEquals(emptyList(), found(header(4_997)))
    }
}
