package dev.sluide.editors.hcl

import dev.sluide.editors.core.highlight.assertFast
import dev.sluide.editors.core.highlight.lines
import kotlin.test.Test

/**
 * HCL highlights large files and long lines in time linear in their size: no regex that backtracks over a long
 * line or recurses per character. The bounds are generous, so that a slow machine does not fail them; a quadratic
 * version takes from 5 to over 30 seconds. The fastest of up to three runs counts (a busy CI runner once took 3.1 s
 * for a highlighter that takes 0.6 s alone).
 */
class HclPerformanceTest {
    @Test
    fun `HCL tokenizer`() {
        val hcl = HclHighlighter
        val block =
            "resource \"aws_s3_bucket\" \"b\" {\n  bucket = \"\${var.prefix}-\${each.key}\" # c\n" +
                "  tags = { for k, v in local.t : k => upper(v) if v != null }\n  lifecycle { ignore_changes = [a, b] }\n}"
        assertFast("HCL lines", hcl, lines(block, count = 10_000))
        assertFast("HCL attributes", hcl, lines("  name = \"x\${a}\" // c", count = 50_000))
        assertFast("HCL interpolations", hcl, "a = \"" + "\${".repeat(80_000) + "\n" + "}\"".repeat(40_000))
        assertFast("HCL unterminated interpolation", hcl, "a = \"\${f(" + lines("  b = 1", count = 20_000))
        assertFast("HCL quotes", hcl, "a = " + "\"".repeat(80_000) + "\n")
        assertFast("HCL brackets", hcl, "a = " + "[".repeat(80_000) + "\n" + "]{".repeat(40_000) + "\n")
        assertFast("HCL header labels", hcl, "a" + " \"b\"".repeat(40_000) + " {\n")
        assertFast("HCL unclosed heredoc", hcl, "a = <<EOF\n" + lines("  b \${c} %{if d}e%{endif}", count = 20_000))
        assertFast("HCL heredoc lines", hcl, "a = <<EOF\n" + "x\n".repeat(80_000))
        assertFast("HCL escapes", hcl, "a = \"" + "\\\"".repeat(80_000) + "\nb = \"" + "\$\${".repeat(40_000) + "\n")
        assertFast("HCL block comments", hcl, "/**/".repeat(100_000) + "\n" + "/*".repeat(50_000))
        assertFast("HCL members", hcl, "x" + ".a.0".repeat(50_000) + "\n")
    }
}
