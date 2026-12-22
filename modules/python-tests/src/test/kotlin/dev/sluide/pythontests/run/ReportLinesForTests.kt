package dev.sluide.pythontests.run

/** An event of runner.py, as a line: `"event":"x"` plus [fields] (JSON members). */
internal fun line(
    event: String,
    fields: String = "",
) = """{"event":"$event"${if (fields.isEmpty()) "" else ",$fields"}}"""

internal fun started(
    id: String = "t.py::test_a",
    file: String = "/w/project/t.py",
    names: String = """["test_a"]""",
    more: String = "",
) = line("started", """"id":"$id","file":"$file","names":$names$more""")

internal fun finished(
    id: String = "t.py::test_a",
    outcome: String = "passed",
    more: String = "",
) = line("finished", """"id":"$id","outcome":"$outcome"$more""")
