package dev.sluide.jsonyaml

import org.yaml.snakeyaml.DumperOptions.ScalarStyle
import org.yaml.snakeyaml.events.ScalarEvent

/** The kind of a YAML scalar by the 1.2 core schema; `yes`, `no`, `on` and `off` are plain strings. */
internal object YamlScalarKinds {
    private val nulls = setOf("null", "Null", "NULL", "~", "")
    private val booleans = setOf("true", "True", "TRUE", "false", "False", "FALSE")
    private val integer = Regex("[-+]?[0-9]+|0o[0-7]+|0x[0-9a-fA-F]+")
    private val number =
        Regex("[-+]?(\\.[0-9]+|[0-9]+(\\.[0-9]*)?)([eE][-+]?[0-9]+)?|[-+]?\\.(inf|Inf|INF)|\\.(nan|NaN|NAN)")

    private val tagged =
        mapOf(
            "!" to ScalarKind.STRING,
            "tag:yaml.org,2002:str" to ScalarKind.STRING,
            "tag:yaml.org,2002:int" to ScalarKind.INTEGER,
            "tag:yaml.org,2002:float" to ScalarKind.NUMBER,
            "tag:yaml.org,2002:bool" to ScalarKind.BOOLEAN,
            "tag:yaml.org,2002:null" to ScalarKind.NULL,
        )

    /** An explicit core tag decides; any other tag, and no tag, leave the plain text to decide, quoted text is a string. */
    fun of(event: ScalarEvent): ScalarKind =
        tagged[event.tag] ?: if (event.scalarStyle == ScalarStyle.PLAIN) plain(event.value) else ScalarKind.STRING

    fun plain(value: String): ScalarKind =
        when {
            value in nulls -> ScalarKind.NULL
            value in booleans -> ScalarKind.BOOLEAN
            integer.matches(value) -> ScalarKind.INTEGER
            number.matches(value) -> ScalarKind.NUMBER
            else -> ScalarKind.STRING
        }
}
