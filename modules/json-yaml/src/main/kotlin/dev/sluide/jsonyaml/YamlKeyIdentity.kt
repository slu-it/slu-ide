package dev.sluide.jsonyaml

import org.yaml.snakeyaml.DumperOptions.ScalarStyle
import org.yaml.snakeyaml.events.ScalarEvent

/** What identifies a scalar mapping key; see [identity]. */
internal object YamlKeyIdentity {
    private const val STRING_TAG = "tag:yaml.org,2002:str"

    private val nulls = setOf("", "~", "null", "Null", "NULL")
    private val bools = setOf("true", "True", "TRUE", "false", "False", "FALSE")
    private val int = Regex("[-+]?[0-9]+|0o[0-7]+|0x[0-9a-fA-F]+")
    private val float =
        Regex("[-+]?(?:\\.[0-9]+|[0-9]+(?:\\.[0-9]*)?)(?:[eE][-+]?[0-9]+)?|[-+]?\\.(?:inf|Inf|INF)|\\.(?:nan|NaN|NAN)")

    /**
     * The identity of key [key]: a quoted or tagged scalar, or a plain scalar that is a string under the YAML 1.2
     * core schema, by its value; a plain null, bool, int or float by its kind and text as written. So `1` and `"1"`
     * differ, `a` and `"a"` are the same. Null for the merge key `<<`, which is not a key.
     */
    fun identity(key: ScalarEvent): String? {
        val value = key.value
        val tag = key.tag
        if (key.scalarStyle != ScalarStyle.PLAIN) return "s:$value"
        if (tag != null) return if (tag == STRING_TAG || tag == "!") "s:$value" else "$tag:$value"
        if (value == "<<") return null
        val kind =
            when {
                value in nulls -> "null"
                value in bools -> "bool"
                int.matches(value) -> "int"
                float.matches(value) -> "float"
                else -> null
            }
        return if (kind == null) "s:$value" else "$kind:$value"
    }
}
