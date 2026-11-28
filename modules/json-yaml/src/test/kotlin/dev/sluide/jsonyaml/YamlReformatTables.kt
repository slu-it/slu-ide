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
                y("¦x:\n¦    ? a\n¦    : - p\n¦        - q\n¦    y: 1"),
                y("¦x:\n¦  ? a\n¦  : - p\n¦      - q\n¦  y: 1"),
            ),
            YamlRow(
                "a multi-line flow value ends the explicit entry",
                y("¦x:\n¦    ? a\n¦    : [1,\n¦        2]\n¦    y: 1"),
                y("¦x:\n¦  ? a\n¦  : [1,\n¦      2]\n¦  y: 1"),
            ),
            YamlRow(
                "the last line of a block scalar in an explicit entry and its blank lines",
                y("¦x:\n¦    ? a\n¦    : |\n¦        t··\n¦·····\n¦\n¦        u··\n¦    y: 1"),
                y("¦x:\n¦  ? a\n¦  : |\n¦      t··\n¦···\n¦\n¦      u··\n¦  y: 1"),
            ),
        )
}
