package dev.sluide.jsonyaml

/** One reformat case: [input] becomes [expected] with [size] spaces per level. */
internal data class YamlRow(
    val name: String,
    val input: String,
    val expected: String,
    val size: Int = 2,
) {
    override fun toString() = name
}

/**
 * Text of a table row: `¦` marks the start of each line (so indentation survives), `·` is a space, `→` a tab; the
 * text ends with a line break.
 */
internal fun y(raw: String): String = raw.trimMargin("¦").replace('·', ' ').replace('→', '\t') + "\n"

/** The same, without the final line break. */
internal fun yNoEol(raw: String): String = y(raw).removeSuffix("\n")

/** The rows of every reformat table; one test replays all of them through the re-check. */
internal object YamlReformatTables {
    val layout =
        listOf(
            YamlRow(
                "unit 2 for nested mappings",
                y("¦a:\n¦    b: 1\n¦    c:\n¦        d: 2"),
                y("¦a:\n¦  b: 1\n¦  c:\n¦    d: 2"),
            ),
            YamlRow(
                "unit 4",
                y("¦a:\n¦  b: 1\n¦  c:\n¦    d: 2"),
                y("¦a:\n¦    b: 1\n¦    c:\n¦        d: 2"),
                size = 4,
            ),
            YamlRow(
                "one space after the colon and none before it",
                y("¦key :   value\n¦other:   2"),
                y("¦key: value\n¦other: 2"),
            ),
            YamlRow(
                "a document indented by 2 shifts left",
                y("¦  a: 1\n¦  b:\n¦    c: 2"),
                y("¦a: 1\n¦b:\n¦  c: 2"),
            ),
            YamlRow(
                "a mapping under a dash",
                y("¦- name: a\n¦  image: x\n¦-   name: b\n¦    image: y"),
                y("¦- name: a\n¦  image: x\n¦- name: b\n¦  image: y"),
            ),
            YamlRow("dash in dash stays on one line", y("¦- - a\n¦  - b\n¦-   - c"), y("¦- - a\n¦  - b\n¦- - c")),
            YamlRow(
                "a mapping on the line after a lone dash",
                y("¦-\n¦    a: 1\n¦    b: 2"),
                y("¦-\n¦  a: 1\n¦  b: 2"),
            ),
            YamlRow(
                "compact dashes stay compact",
                y("¦spec:\n¦    containers:\n¦    - name: a\n¦      ports:\n¦      - port: 80\n¦      - port: 81"),
                y("¦spec:\n¦  containers:\n¦  - name: a\n¦    ports:\n¦    - port: 80\n¦    - port: 81"),
            ),
            YamlRow(
                "indented dashes stay indented",
                y("¦spec:\n¦    containers:\n¦        - name: a\n¦          ports:\n¦              - port: 80"),
                y("¦spec:\n¦  containers:\n¦    - name: a\n¦      ports:\n¦        - port: 80"),
            ),
            YamlRow(
                "the majority of compact dashes decides",
                y("¦a:\n¦- 1\n¦b:\n¦  - 2\n¦c:\n¦- 3"),
                y("¦a:\n¦- 1\n¦b:\n¦- 2\n¦c:\n¦- 3"),
            ),
            YamlRow(
                "the majority of indented dashes decides",
                y("¦a:\n¦  - 1\n¦b:\n¦- 2\n¦c:\n¦  - 3"),
                y("¦a:\n¦  - 1\n¦b:\n¦  - 2\n¦c:\n¦  - 3"),
            ),
            YamlRow("a tie indents the dashes", y("¦a:\n¦- 1\n¦b:\n¦  - 2"), y("¦a:\n¦  - 1\n¦b:\n¦  - 2")),
            YamlRow("a root sequence has one space after the dash", y("¦-   a\n¦-   b"), y("¦- a\n¦- b")),
            YamlRow(
                "anchor and tag after the key stay on its line with single spaces",
                y("¦key:   &a    !t\n¦    x: 1"),
                y("¦key: &a !t\n¦  x: 1"),
            ),
            YamlRow(
                "anchor before a scalar and an alias",
                y("¦key: &a   value\n¦ref:   *a"),
                y("¦key: &a value\n¦ref: *a"),
            ),
            YamlRow("a scalar on the line after the key stays there", y("¦key:\n¦        value"), y("¦key:\n¦  value")),
            YamlRow(
                "a nested sequence on the line after a dash",
                y("¦-\n¦      - a\n¦      - b"),
                y("¦-\n¦  - a\n¦  - b"),
            ),
            YamlRow("a lone dash then a mapping takes a full unit", y("¦-\n¦  a: 1"), y("¦-\n¦    a: 1"), size = 4),
            YamlRow(
                "a mapping on the dash's line sits two columns right of the dash",
                y("¦-   a: 1\n¦    b: 2"),
                y("¦- a: 1\n¦  b: 2"),
                size = 4,
            ),
            YamlRow("an empty value at the end of the text", yNoEol("¦a:   "), yNoEol("¦a:")),
            YamlRow("an anchor alone at the end of the text", yNoEol("¦a:     &x"), yNoEol("¦a: &x")),
            YamlRow("a lone dash at the end of the text", yNoEol("¦a:\n¦-"), yNoEol("¦a:\n¦-")),
            YamlRow(
                "an anchor alone on a line before a mapping",
                y("¦a:\n¦      &anchor\n¦      b: 1"),
                y("¦a:\n¦  &anchor\n¦  b: 1"),
            ),
            YamlRow("a scalar on the line after its tag", y("¦a: !!str\n¦      value"), y("¦a: !!str\n¦  value")),
            YamlRow(
                "trailing spaces after a colon with CRLF",
                y("¦a:   \n¦    b: 1").replace("\n", "\r\n"),
                y("¦a:\n¦  b: 1").replace("\n", "\r\n"),
            ),
            YamlRow("trailing spaces after a colon before a nested line", y("¦a:   \n¦    b: 1"), y("¦a:\n¦  b: 1")),
            YamlRow(
                "an alias value does not disturb the count of dash styles",
                y("¦a: &x 1\n¦b: *x\n¦c:\n¦    - 1\n¦d:\n¦- 2\n¦e:\n¦- 3"),
                y("¦a: &x 1\n¦b: *x\n¦c:\n¦- 1\n¦d:\n¦- 2\n¦e:\n¦- 3"),
            ),
            YamlRow(
                "an indented multi-line plain scalar and flow collection at the root level",
                y("¦  a: one\n¦      two\n¦  b: [\n¦      1,\n¦      2]"),
                y("¦a: one\n¦    two\n¦b: [\n¦    1,\n¦    2]"),
            ),
            YamlRow("a root multi-line plain scalar", y("¦  one\n¦  two"), y("¦one\n¦two")),
            YamlRow(
                "root block scalars stay",
                y("¦--- |\n¦  text\n¦---\n¦>\n¦  folded"),
                y("¦--- |\n¦  text\n¦---\n¦>\n¦  folded"),
            ),
            YamlRow("a tag then a scalar has one space", y("¦a: !t    x"), y("¦a: !t x")),
            YamlRow("an anchor and a tag then a scalar", y("¦a: &x    !t    v"), y("¦a: &x !t v")),
            YamlRow(
                "an inline mapping after an indented dash with unit 4",
                y("¦a:\n¦    -   b: 1\n¦        c: 2"),
                y("¦a:\n¦    - b: 1\n¦      c: 2"),
                size = 4,
            ),
            YamlRow(
                "an alias key keeps the space before its colon",
                y("¦a: &x    1\n¦*x : 2"),
                y("¦a: &x 1\n¦*x : 2"),
            ),
            YamlRow("compact dashes stay with a flow after them", y("¦a:\n¦- 1\n¦b: [2]"), y("¦a:\n¦- 1\n¦b: [2]")),
            YamlRow(
                "a compact sequence after an indented mapping",
                y("¦a:\n¦  b: 1\n¦c:\n¦- 1"),
                y("¦a:\n¦  b: 1\n¦c:\n¦- 1"),
            ),
            YamlRow("a sequence in a compact sequence", y("¦a:\n¦- - x"), y("¦a:\n¦- - x")),
            YamlRow(
                "trailing spaces on the first line before a flow with a quoted scalar",
                y("¦a: 1··\n¦b: [\n¦  \"x··\n¦\n¦  y\"]"),
                y("¦a: 1\n¦b: [\n¦  \"x··\n¦\n¦  y\"]"),
            ),
            YamlRow(
                "a sequence as an explicit key does not count as a sequence under a key",
                y("¦a:\n¦- 1\n¦? - x\n¦: y"),
                y("¦a:\n¦- 1\n¦? - x\n¦: y"),
            ),
            YamlRow(
                "a mapping on the line after a dash that is not at column 0",
                y("¦k:\n¦  -\n¦      a: 1"),
                y("¦k:\n¦  -\n¦    a: 1"),
            ),
            YamlRow("a sequence in a sequence under a compact key", y("¦a:\n¦- x\n¦- - 1"), y("¦a:\n¦- x\n¦- - 1")),
        )

    val kubernetes =
        listOf(
            YamlRow(
                "a Kubernetes-like multi-document file with compact dashes and comments",
                y(
                    "¦---\n¦apiVersion: apps/v1\n¦kind: Deployment\n¦metadata:\n¦    name: web\n" +
                        "¦spec:\n¦    template:\n" +
                        "¦        spec:\n¦            containers:\n¦            - name: web   # main\n" +
                        "¦              image: \"nginx:1\"\n¦              args: [ \"-g\",   \"daemon off;\" ]\n" +
                        "¦              env:\n¦              -   name: A\n¦                  value: \"1\"\n¦\n" +
                        "¦            # sidecar\n¦            - name: side\n¦---\n¦kind: Service",
                ),
                y(
                    "¦---\n¦apiVersion: apps/v1\n¦kind: Deployment\n¦metadata:\n¦  name: web\n¦spec:\n¦  template:\n" +
                        "¦    spec:\n¦      containers:\n¦      - name: web   # main\n" +
                        "¦        image: \"nginx:1\"\n¦        args: [\"-g\", \"daemon off;\"]\n" +
                        "¦        env:\n¦        - name: A\n¦          value: \"1\"\n¦\n" +
                        "¦      # sidecar\n¦      - name: side\n¦---\n¦kind: Service",
                ),
            ),
            YamlRow(
                "anchors and merge keys",
                y("¦base: &b\n¦    x: 1\n¦use:\n¦    <<: *b\n¦    y:    2"),
                y("¦base: &b\n¦  x: 1\n¦use:\n¦  <<: *b\n¦  y: 2"),
            ),
            YamlRow(
                "empty values and empty items",
                y("¦a:\n¦b:···\n¦c:\n¦    -·\n¦    -   x"),
                y("¦a:\n¦b:\n¦c:\n¦  -\n¦  - x"),
            ),
            YamlRow(
                "non-BMP characters in scalars",
                y("¦a: \"😀\"\n¦b:\n¦    c:    😀"),
                y("¦a: \"😀\"\n¦b:\n¦  c: 😀"),
            ),
        )

    val whitespace =
        listOf(
            YamlRow("trailing whitespace is removed", y("¦a: 1··\n¦b:·\n¦  c: 2···"), y("¦a: 1\n¦b:\n¦  c: 2")),
            YamlRow("a run of blank lines becomes one", y("¦a: 1\n¦\n¦\n¦\n¦b: 2"), y("¦a: 1\n¦\n¦b: 2")),
            YamlRow("lines of spaces count as blank", y("¦a: 1\n¦···\n¦···\n¦b: 2"), y("¦a: 1\n¦\n¦b: 2")),
            YamlRow("no blank line at the start", y("¦\n¦  \n¦a: 1"), y("¦a: 1")),
            YamlRow("blank lines at the end go, the final line break stays", y("¦a: 1\n¦\n¦\n"), y("¦a: 1")),
            YamlRow("no final line break stays without one", yNoEol("¦a:    1··"), yNoEol("¦a: 1")),
            YamlRow(
                "CRLF line breaks stay",
                y("¦a:\n¦    b: 1\n¦\n¦\n¦c: 2").replace("\n", "\r\n"),
                y("¦a:\n¦  b: 1\n¦\n¦c: 2").replace("\n", "\r\n"),
            ),
            YamlRow("a byte order mark stays in front", "\uFEFF" + y("¦a:\n¦    b: 1"), "\uFEFF" + y("¦a:\n¦  b: 1")),
            YamlRow("the byte order mark stays before dropped blank lines", "\uFEFF\n\na: 1\n", "\uFEFFa: 1\n"),
            YamlRow(
                "documents keep their markers at column 0",
                y("¦---\n¦a:\n¦    b: 1\n¦---\n¦c:   2\n¦..."),
                y("¦---\n¦a:\n¦  b: 1\n¦---\n¦c: 2\n¦..."),
            ),
            YamlRow(
                "a directive and a tag after the marker",
                y("¦%YAML 1.2\n¦--- !t\n¦x:  1"),
                y("¦%YAML 1.2\n¦--- !t\n¦x: 1"),
            ),
            YamlRow("content after the marker has one space", y("¦---     value"), y("¦--- value")),
            YamlRow("lone carriage returns end lines", "a:\r    b: 1\r", "a:\r  b: 1\r"),
            YamlRow("mixed line breaks keep their own", "a:   1\r\nb:   2\n", "a: 1\r\nb: 2\n"),
            YamlRow("blank lines at the end of a CRLF text go", "a: 1\r\n\r\n\r\n", "a: 1\r\n"),
            YamlRow("trailing tabs go", y("¦a: 1→→\n¦b: 2"), y("¦a: 1\n¦b: 2")),
            YamlRow(
                "a quoted continuation line that starts with a tab",
                y("¦a:\n¦    b: \"x\n¦→  y\""),
                y("¦a:\n¦  b: \"x\n¦···→  y\""),
            ),
            YamlRow("a last line of spaces without a break", yNoEol("¦a:    1\n¦   "), y("¦a: 1")),
            YamlRow("a comment ends at a lone carriage return", "a:  # c\r    b: 1\r", "a:  # c\r  b: 1\r"),
        )

    val comments =
        listOf(
            YamlRow(
                "an own-line comment takes the indentation of the next line",
                y("¦a:\n¦    # about b\n¦    b: 1"),
                y("¦a:\n¦  # about b\n¦  b: 1"),
            ),
            YamlRow(
                "a comment at the end of a block stays with the block",
                y("¦a:\n¦    b: 1\n¦    # end of a\n¦c: 2"),
                y("¦a:\n¦  b: 1\n¦  # end of a\n¦c: 2"),
            ),
            YamlRow(
                "a comment at column 0 before a document marker stays there",
                y("¦a:\n¦    b: 1\n¦# next\n¦---\n¦c: 2"),
                y("¦a:\n¦  b: 1\n¦# next\n¦---\n¦c: 2"),
            ),
            YamlRow(
                "a trailing comment keeps its spacing",
                y("¦a: 1   # c\n¦b:   2 #c2\n¦c:     # c3\n¦  d: 3"),
                y("¦a: 1   # c\n¦b: 2 #c2\n¦c:     # c3\n¦  d: 3"),
            ),
            YamlRow(
                "a comment between a key and its value line",
                y("¦key:\n¦      # c\n¦      value"),
                y("¦key:\n¦  # c\n¦  value"),
            ),
            YamlRow("an indented comment at the top goes to column 0", y("¦    # top\n¦a: 1"), y("¦# top\n¦a: 1")),
            YamlRow(
                "a comment at the end of the file stays with the last block",
                y("¦a:\n¦    b: 1\n¦    # the end"),
                y("¦a:\n¦  b: 1\n¦  # the end"),
            ),
            YamlRow(
                "a comment in a mapping under a dash",
                y("¦-   a: 1\n¦    # about b\n¦    b: 2"),
                y("¦- a: 1\n¦  # about b\n¦  b: 2"),
            ),
            YamlRow(
                "a shallower comment at the end of a nested block goes with the next line",
                y("¦a:\n¦    b:\n¦        c: 1\n¦      # between\n¦    d: 2"),
                y("¦a:\n¦  b:\n¦    c: 1\n¦  # between\n¦  d: 2"),
            ),
            YamlRow(
                "a blank line between the end of a block and its comment",
                y("¦a:\n¦    b: 1\n¦\n¦    # end\n¦c: 2"),
                y("¦a:\n¦  b: 1\n¦\n¦  # end\n¦c: 2"),
            ),
            YamlRow(
                "a blank line between a comment and its line",
                y("¦a:\n¦    # c\n¦\n¦    b: 1"),
                y("¦a:\n¦  # c\n¦\n¦  b: 1"),
            ),
            YamlRow("a comment at the very start of the text", y("¦# top\n¦a:    1"), y("¦# top\n¦a: 1")),
            YamlRow("trailing whitespace after a comment goes", y("¦a: 1 # c··\n¦b:   2"), y("¦a: 1 # c\n¦b: 2")),
            YamlRow(
                "a comment before a CRLF line break",
                y("¦a:   1 # c\n¦b: 2").replace("\n", "\r\n"),
                y("¦a: 1 # c\n¦b: 2").replace("\n", "\r\n"),
            ),
            YamlRow(
                "two comments in a row at the same depth",
                y("¦a:\n¦    # one\n¦    # two\n¦    b: 1"),
                y("¦a:\n¦  # one\n¦  # two\n¦  b: 1"),
            ),
            YamlRow(
                "a deep comment before a deeper line goes with that line",
                y("¦a:\n¦        # c\n¦    b: 1"),
                y("¦a:\n¦  # c\n¦  b: 1"),
            ),
            YamlRow(
                "a comment deeper than the next line stays at the child level of its block",
                y("¦z:\n¦  b:\n¦    c: 1\n¦  # end of z\n¦d: 1"),
                y("¦z:\n¦  b:\n¦    c: 1\n¦  # end of z\n¦d: 1"),
            ),
            YamlRow(
                "the same re-indented",
                y("¦z:\n¦    b:\n¦        c: 1\n¦    # end of z\n¦d: 1"),
                y("¦z:\n¦  b:\n¦    c: 1\n¦  # end of z\n¦d: 1"),
            ),
            YamlRow(
                "a commented-out job after the last step stays inside jobs",
                y(
                    "¦name: CI\n¦jobs:\n¦  build:\n¦    steps:\n¦      - run: make\n¦  # deploy:\n" +
                        "¦  #   runs-on: ubuntu-latest\n¦on: push",
                ),
                y(
                    "¦name: CI\n¦jobs:\n¦  build:\n¦    steps:\n¦      - run: make\n¦  # deploy:\n" +
                        "¦  #   runs-on: ubuntu-latest\n¦on: push",
                ),
            ),
            YamlRow(
                "a comment after a blank line at the end of a service stays in it",
                y(
                    "¦services:\n¦  web:\n¦    image: nginx\n¦\n¦    # TODO: add healthcheck\n¦  db:\n¦    image: postgres",
                ),
                y(
                    "¦services:\n¦  web:\n¦    image: nginx\n¦\n¦    # TODO: add healthcheck\n¦  db:\n¦    image: postgres",
                ),
            ),
            YamlRow(
                "a block that closed earlier is no longer a level for the comment",
                y("¦a:\n¦  b:\n¦    c: 1\n¦  d: 2\n¦      # c\n¦e: 1"),
                y("¦a:\n¦  b:\n¦    c: 1\n¦  d: 2\n¦  # c\n¦e: 1"),
            ),
            YamlRow(
                "a block that opens after the comment is not a level for it",
                y("¦a:\n¦    b:\n¦        c: 1\n¦    # end\n¦k1:\n¦- 1\n¦k2:\n¦- 2\n¦k3:\n¦    - 3"),
                y("¦a:\n¦  b:\n¦    c: 1\n¦  # end\n¦k1:\n¦- 1\n¦k2:\n¦- 2\n¦k3:\n¦- 3"),
            ),
            YamlRow("an indented comment after an indented root scalar", y("¦  text\n¦    # c"), y("¦text\n¦# c")),
        )

    val blockScalars =
        listOf(
            YamlRow(
                "a literal block scalar shifts with its key",
                y("¦a:\n¦    b: |\n¦        line 1\n¦          line 2\n¦    c: 1"),
                y("¦a:\n¦  b: |\n¦      line 1\n¦        line 2\n¦  c: 1"),
            ),
            YamlRow(
                "a folded scalar with a strip indicator and a header comment",
                y("¦a:\n¦    b: >-  # why\n¦        text\n¦        more"),
                y("¦a:\n¦  b: >-  # why\n¦      text\n¦      more"),
            ),
            YamlRow(
                "an explicit indentation indicator stays valid",
                y("¦a:\n¦    b: |2\n¦          two extra\n¦        base"),
                y("¦a:\n¦  b: |2\n¦        two extra\n¦      base"),
            ),
            YamlRow(
                "trailing spaces and blank lines in a block scalar are content",
                y("¦a:\n¦    b: |+\n¦        x··\n¦\n¦\n¦        y\n¦\n¦\n¦    c: 1"),
                y("¦a:\n¦  b: |+\n¦      x··\n¦\n¦\n¦      y\n¦\n¦\n¦  c: 1"),
            ),
            YamlRow(
                "a negative shift takes only the spaces a blank line has",
                y("¦a:\n¦          b: |\n¦                  x\n¦·····\n¦·\n¦                  y"),
                y("¦a:\n¦  b: |\n¦          x\n¦\n¦\n¦          y"),
            ),
            YamlRow(
                "a block scalar in a sequence item",
                y("¦-     |\n¦        text\n¦-     a: >\n¦          folded"),
                y("¦- |\n¦        text\n¦- a: >\n¦      folded"),
            ),
            YamlRow(
                "a tab inside a whitespace-only line of a block scalar is content",
                y("¦a:\n¦    b: |\n¦        x\n¦        →\n¦        y"),
                y("¦a:\n¦  b: |\n¦      x\n¦      →\n¦      y"),
            ),
            YamlRow("a tab line at the root level", y("¦a: |\n¦  x\n¦  →·\n¦  y"), y("¦a: |\n¦  x\n¦  →·\n¦  y")),
            YamlRow(
                "an empty line inside a block scalar stays empty",
                y("¦a:\n¦ b: |\n¦   x\n¦\n¦   y"),
                y("¦a:\n¦  b: |\n¦    x\n¦\n¦    y"),
            ),
        )

    val multiLine =
        listOf(
            YamlRow(
                "a multi-line plain scalar shifts with its start line",
                y("¦a:\n¦    b: one\n¦        two\n¦        three\n¦    c: 1"),
                y("¦a:\n¦  b: one\n¦      two\n¦      three\n¦  c: 1"),
            ),
            YamlRow(
                "a multi-line double-quoted scalar keeps its trailing spaces and blank lines",
                y("¦a:\n¦    b: \"one··\n¦\n¦\n¦        two\\ \n¦        three\"··\n¦    c: 1"),
                y("¦a:\n¦  b: \"one··\n¦\n¦\n¦      two\\ \n¦      three\"\n¦  c: 1"),
            ),
            YamlRow(
                "continuation lines stay deeper than the parent",
                y("¦a:\n¦      b:\n¦          first\n¦        second"),
                y("¦a:\n¦  b:\n¦    first\n¦   second"),
            ),
            YamlRow(
                "a whitespace-only line in a quoted scalar is kept as written",
                y("¦a:\n¦    b: \"one\n¦·····\n¦        two\""),
                y("¦a:\n¦  b: \"one\n¦·····\n¦      two\""),
            ),
            YamlRow(
                "a whitespace-only line with a tab in a quoted scalar is kept",
                y("¦a:\n¦    b: \"x\n¦    →\n¦    y\""),
                y("¦a:\n¦  b: \"x\n¦    →\n¦   y\""),
            ),
        )

    val flow =
        listOf(
            YamlRow(
                "one-line flow collections get normalized spacing",
                y("¦a: [ x,y ,  z ]\n¦b: { x: 1,y:  2 }\n¦c: [ ]\n¦d: {   }"),
                y("¦a: [x, y, z]\n¦b: {x: 1, y: 2}\n¦c: []\n¦d: {}"),
            ),
            YamlRow(
                "nested and JSON-style flow collections",
                y("¦a: [[1,2],{b: c}]\n¦b: {\"k\":1,\"l\":[1,2]}"),
                y("¦a: [[1, 2], {b: c}]\n¦b: {\"k\": 1, \"l\": [1, 2]}"),
            ),
            YamlRow(
                "anchors, tags and aliases inside a flow collection",
                y("¦a: [ &x one ,!t  two, *x ,&y [ 3 ] ]"),
                y("¦a: [&x one, !t two, *x, &y [3]]"),
            ),
            YamlRow("a trailing comma stays", y("¦a: [ 1,2,  ]"), y("¦a: [1, 2,]")),
            YamlRow(
                "a flow collection as a root and as an item",
                y("¦- [ a,b ]\n¦-   { c: d }"),
                y("¦- [a, b]\n¦- {c: d}"),
            ),
            YamlRow(
                "a multi-line flow collection shifts with its line",
                y("¦a:\n¦    b: [\n¦        1,\n¦        2\n¦    ]"),
                y("¦a:\n¦  b: [\n¦      1,\n¦      2\n¦  ]"),
            ),
            YamlRow(
                "a flow collection with a comment inside is kept as written",
                y("¦a:\n¦    b: [ 1,  # one\n¦        2 ,3 ]"),
                y("¦a:\n¦  b: [ 1,  # one\n¦      2 ,3 ]"),
            ),
            YamlRow(
                "blank lines and trailing spaces inside a multi-line flow collection",
                y("¦a: [\n¦  \"x··\n¦\n¦  y\",\n¦  z\n¦]"),
                y("¦a: [\n¦  \"x··\n¦\n¦  y\",\n¦  z\n¦]"),
            ),
            YamlRow("an explicit key in a flow mapping", y("¦a: {  ?  x  :  y  }"), y("¦a: {? x: y}")),
            YamlRow("empty and nested flow collections", y("¦a: [ [ ] , {  } ]"), y("¦a: [[], {}]")),
            YamlRow("an anchor without a node", y("¦a: {k: &x , l: 1}"), y("¦a: {k: &x, l: 1}")),
            YamlRow(
                "a single pair and spaced colons",
                y("¦a: [k: 1, l : 2, \"m\" : 3]"),
                y("¦a: [k: 1, l: 2, \"m\": 3]"),
            ),
            YamlRow("closing brackets in a row", y("¦a: {b: {c: 1} }\n¦d: [ [1] ]"), y("¦a: {b: {c: 1}}\n¦d: [[1]]")),
            YamlRow("a plain scalar with inner spaces in a flow", y("¦a: [x   y,  z]"), y("¦a: [x   y, z]")),
            YamlRow("an empty value in a flow mapping", y("¦a: {k: ,  l: 1}"), y("¦a: {k:, l: 1}")),
            YamlRow(
                "trailing spaces after a quoted scalar that ends a line in a flow",
                y("¦a: [\n¦  \"x\n¦  y\"··\n¦]"),
                y("¦a: [\n¦  \"x\n¦  y\"\n¦]"),
            ),
            YamlRow(
                "spaces after an anchor and a tag in a flow",
                y("¦a: [&x   one,  !t   two]"),
                y("¦a: [&x one, !t two]"),
            ),
            YamlRow("an alias before a comma in a flow", y("¦z: &x 1\n¦a: [*x,  b]"), y("¦z: &x 1\n¦a: [*x, b]")),
            YamlRow("an alias directly before a comma", y("¦z: &x 1\n¦a: [*x,b]"), y("¦z: &x 1\n¦a: [*x, b]")),
        )

    val explicitKeys =
        listOf(
            YamlRow(
                "an explicit key entry shifts rigidly with its mapping",
                y("¦x:\n¦    ? complex\n¦        key\n¦    :   value\n¦    other:   1"),
                y("¦x:\n¦  ? complex\n¦      key\n¦  :   value\n¦  other: 1"),
            ),
            YamlRow(
                "a sequence as an explicit key",
                y("¦  ? - a\n¦    - b\n¦  : c"),
                y("¦? - a\n¦  - b\n¦: c"),
            ),
            YamlRow(
                "an explicit key in a mapping under a dash",
                y("¦-     ? a\n¦      : b\n¦      c:  d"),
                y("¦- ? a\n¦  : b\n¦  c: d"),
            ),
            YamlRow(
                "a block scalar and a comment inside an explicit entry",
                y("¦x:\n¦    ? a\n¦    # inside\n¦    : |\n¦        text\n¦    y: 1"),
                y("¦x:\n¦  ? a\n¦  # inside\n¦  : |\n¦      text\n¦  y: 1"),
            ),
            YamlRow(
                "a comment after the question mark",
                y("¦x:\n¦    ? # why\n¦      a\n¦    : b"),
                y("¦x:\n¦  ? # why\n¦    a\n¦  : b"),
            ),
            YamlRow(
                "a comment before an explicit entry follows the comment rule",
                y("¦x:\n¦# c\n¦    ? a\n¦    : b"),
                y("¦x:\n¦  # c\n¦  ? a\n¦  : b"),
            ),
            YamlRow(
                "a block scalar in an explicit entry keeps its blank lines and trailing spaces",
                y("¦x:\n¦    ? a\n¦    : |\n¦        t··\n¦\n¦\n¦        u\n¦    y: 1"),
                y("¦x:\n¦  ? a\n¦  : |\n¦      t··\n¦\n¦\n¦      u\n¦  y: 1"),
            ),
            YamlRow(
                "a multi-line plain key keeps its blank lines and trailing spaces",
                y("¦? one··\n¦\n¦\n¦  two\n¦: v"),
                y("¦? one··\n¦\n¦\n¦  two\n¦: v"),
            ),
            YamlRow(
                "a block sequence as the value of an explicit key",
                y("¦x:\n¦    ? a\n¦    : - p\n¦        - q\n¦    y:    1"),
                y("¦x:\n¦  ? a\n¦  : - p\n¦      - q\n¦  y: 1"),
            ),
            YamlRow(
                "a multi-line flow value ends the explicit entry",
                y("¦x:\n¦    ? a\n¦    : [1,\n¦        2]\n¦    y:    1"),
                y("¦x:\n¦  ? a\n¦  : [1,\n¦      2]\n¦  y: 1"),
            ),
            YamlRow(
                "the last line of a block scalar in an explicit entry and its blank lines",
                y("¦x:\n¦    ? a\n¦    : |\n¦        t··\n¦·····\n¦\n¦        u··\n¦    y: 1"),
                y("¦x:\n¦  ? a\n¦  : |\n¦      t··\n¦···\n¦\n¦      u··\n¦  y: 1"),
            ),
            YamlRow(
                "a multi-line flow value closed on its own line",
                y("¦x:\n¦    ? a\n¦    : [1,\n¦        2\n¦    ]\n¦    y:    1"),
                y("¦x:\n¦  ? a\n¦  : [1,\n¦      2\n¦  ]\n¦  y: 1"),
            ),
            YamlRow(
                "an entry after a block scalar in an explicit entry",
                y("¦x:\n¦    ? a\n¦    : |··\n¦        t\n¦    y:    1"),
                y("¦x:\n¦  ? a\n¦  : |\n¦      t\n¦  y: 1"),
            ),
            YamlRow(
                "an explicit key without a value in a nested mapping",
                y("¦a:\n¦    b:\n¦        ? x\n¦    c:    1"),
                y("¦a:\n¦  b:\n¦    ? x\n¦  c: 1"),
            ),
            YamlRow(
                "an explicit key without a value after a dash",
                y("¦k:\n¦    -   ? x\n¦    -   y"),
                y("¦k:\n¦  - ? x\n¦  - y"),
            ),
            YamlRow(
                "an explicit key without a value before a comment line",
                y("¦k:\n¦    -   ? x\n¦    # c\n¦    -   y"),
                y("¦k:\n¦  - ? x\n¦  # c\n¦  - y"),
            ),
            YamlRow(
                "an explicit key without a value before an entry",
                y("¦x:\n¦    ? a\n¦    b:    1"),
                y("¦x:\n¦  ? a\n¦  b: 1"),
            ),
            YamlRow(
                "a set of explicit keys",
                y("¦s: !!set\n¦    ? a\n¦    ? b\n¦t:   1"),
                y("¦s: !!set\n¦  ? a\n¦  ? b\n¦t: 1"),
            ),
            YamlRow(
                "a multi-line plain value ends the explicit entry",
                y("¦x:\n¦    ? a\n¦    : one\n¦        two\n¦    y:    1"),
                y("¦x:\n¦  ? a\n¦  : one\n¦      two\n¦  y: 1"),
            ),
            YamlRow(
                "an alias on its own line ends the explicit entry",
                y("¦z: &p 1\n¦x:\n¦    ? a\n¦    :\n¦        *p\n¦    y:    1"),
                y("¦z: &p 1\n¦x:\n¦  ? a\n¦  :\n¦      *p\n¦  y: 1"),
            ),
            YamlRow(
                "trailing spaces after a multi-line plain key go",
                y("¦x:\n¦    ? one\n¦      two··\n¦    : v"),
                y("¦x:\n¦  ? one\n¦    two\n¦  : v"),
            ),
            YamlRow(
                "a colon with an empty value ends the explicit entry",
                y("¦x:\n¦    ? a\n¦    :\n¦    y:    1"),
                y("¦x:\n¦  ? a\n¦  :\n¦  y: 1"),
            ),
            YamlRow("an empty explicit key without a value", y("¦x:\n¦    ?\n¦    y:    1"), y("¦x:\n¦  ?\n¦  y: 1")),
            YamlRow("an empty explicit key with a value", y("¦x:\n¦    ?\n¦    : v"), y("¦x:\n¦  ?\n¦  : v")),
            YamlRow("a lone question mark at the end of the text", yNoEol("¦?"), yNoEol("¦?")),
            YamlRow("a comment after the question mark at the end", yNoEol("¦? # c"), yNoEol("¦? # c")),
            YamlRow(
                "a comment right after the question mark without a space",
                y("¦x:\n¦    ? #why\n¦      a\n¦    : b"),
                y("¦x:\n¦  ? #why\n¦    a\n¦  : b"),
            ),
            YamlRow(
                "an explicit key inside the value of an explicit entry",
                y("¦x:\n¦    ? a\n¦    : - ? b\n¦        : c\n¦    y:    1"),
                y("¦x:\n¦  ? a\n¦  : - ? b\n¦      : c\n¦  y: 1"),
            ),
            YamlRow(
                "an empty explicit key after a complete entry",
                y("¦x:\n¦    a: 1\n¦    ?\n¦    y:    1"),
                y("¦x:\n¦  a: 1\n¦  ?\n¦  y: 1"),
            ),
            YamlRow(
                "an empty item at the end of an explicit value",
                y("¦x:\n¦    ? a\n¦    : - b\n¦      -\n¦y: 1"),
                y("¦x:\n¦  ? a\n¦  : - b\n¦    -\n¦y: 1"),
            ),
            YamlRow(
                "an empty explicit key as the value of an explicit entry",
                y("¦x:\n¦    ? a\n¦    : ?\n¦y: 1"),
                y("¦x:\n¦  ? a\n¦  : ?\n¦y: 1"),
            ),
            YamlRow(
                "an entry after a nested explicit key",
                y("¦x:\n¦    ? a\n¦    : ?\n¦    d:    1"),
                y("¦x:\n¦  ? a\n¦  : ?\n¦  d: 1"),
            ),
            YamlRow(
                "a block scalar of one line with trailing spaces in an explicit entry",
                y("¦x:\n¦    ? a\n¦    : |\n¦        t··\n¦    y: 1"),
                y("¦x:\n¦  ? a\n¦  : |\n¦      t··\n¦  y: 1"),
            ),
            YamlRow(
                "an implicit key after a flow mapping with a question mark",
                y("¦a: {?  x : y}\n¦b:    2"),
                y("¦a: {? x: y}\n¦b: 2"),
            ),
        )
}
