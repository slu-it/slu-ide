package dev.sluide.jsonyaml

import java.math.BigDecimal
import java.math.BigInteger

/** A plain value that YAML 1.1 and 1.2 read differently: the finding [code] and its [message]. */
internal class YamlTrap(
    val code: String,
    val message: String,
)

/** Recognises the values of [YamlTraps.of] by whole-value rules. */
internal object YamlTraps {
    /** Longer values are no trap: the patterns need no more, and it keeps the number arithmetic small. */
    private const val MAX_LENGTH = 100

    private val booleans =
        mapOf(
            "yes" to true,
            "Yes" to true,
            "YES" to true,
            "on" to true,
            "On" to true,
            "ON" to true,
            "no" to false,
            "No" to false,
            "NO" to false,
            "off" to false,
            "Off" to false,
            "OFF" to false,
        )
    private val octal11 = Regex("([-+]?)0([0-7]+)")
    private val octal12 = Regex("0o[0-7]+")
    private val base60 = Regex("([-+]?)([0-9][0-9_]*)((?::[0-5]?[0-9])+)(?:\\.([0-9_]*))?")
    private val version = Regex("([-+]?)([0-9]+)\\.([0-9]{2,})")

    /** The trap [value] (a plain scalar's text) is, or null. */
    fun of(value: String): YamlTrap? {
        if (value.length > MAX_LENGTH) return null
        val written = cut(value)
        booleans[value]?.let {
            return YamlTrap(
                "yaml11-boolean",
                "$written is the boolean $it in YAML 1.1 (PyYAML, SnakeYAML, Spring Boot) but the string " +
                    "\"$written\" in YAML 1.2.",
            )
        }
        octal11.matchEntire(value)?.let { return octal(value, it) }
        if (octal12.matches(value)) {
            val number = BigInteger(value.substring(2), 8)
            return YamlTrap(
                "yaml11-octal",
                "$written is $number in YAML 1.2 but the string \"$written\" in YAML 1.1.",
            )
        }
        base60.matchEntire(value)?.let { return base60(value, it) }
        return version.matchEntire(value)?.let { version(value, it) }
    }

    private fun octal(
        value: String,
        match: MatchResult,
    ): YamlTrap? {
        val (sign, digits) = match.destructured
        val minus = if (sign == "-") "-" else ""
        val old = BigInteger(digits, 8)
        val new = BigInteger(digits)
        if (old == new) return null
        return YamlTrap(
            "yaml11-octal",
            "${cut(value)} is the octal number $minus$old in YAML 1.1 but $minus$new in YAML 1.2.",
        )
    }

    private fun base60(
        value: String,
        match: MatchResult,
    ): YamlTrap? {
        val (sign, first, rest) = match.destructured
        val fraction = match.groups[4]?.value
        // 1.1 integers start with 1-9; only the float form (with the ".") may start with 0
        if (fraction == null && first.startsWith('0')) return null
        var total = BigInteger(first.replace("_", ""))
        for (part in rest.substring(1).split(':')) total = total.multiply(BigInteger.valueOf(60)).add(BigInteger(part))
        val number =
            if (fraction == null) {
                total.toString()
            } else {
                // "0." is a valid BigDecimal: a missing fraction adds zero
                val exact = BigDecimal(total).add(BigDecimal("0.${fraction.replace("_", "")}"))
                exact.stripTrailingZeros().toPlainString().let { if ('.' in it) it else "$it.0" }
            }
        val minus = if (sign == "-") "-" else ""
        val written = cut(value)
        return YamlTrap(
            "yaml11-base60",
            "$written is the number $minus$number in YAML 1.1 (base 60) but the string \"$written\" in YAML 1.2.",
        )
    }

    private fun version(
        value: String,
        match: MatchResult,
    ): YamlTrap? {
        val (sign, whole, fraction) = match.destructured
        if (!fraction.endsWith('0')) return null
        val minus = if (sign == "-") "-" else ""
        val number = "$minus${whole.trimStart('0').ifEmpty { "0" }}.${fraction.trimEnd('0').ifEmpty { "0" }}"
        return YamlTrap("version-float", "${cut(value)} is the number $number. Quote it if it is a version.")
    }
}
