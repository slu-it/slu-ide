package dev.sluide.ide.editors

import dev.sluide.editors.bicep.BicepParamFileViewer
import dev.sluide.editors.graphql.GraphQlFileViewer
import dev.sluide.editors.hcl.TerraformFileViewer
import dev.sluide.editors.java.JavaFileViewer
import dev.sluide.editors.jsonyaml.json.Json5FileViewer
import dev.sluide.editors.jsonyaml.json.JsonLinesFileViewer
import dev.sluide.editors.kql.KqlFileViewer
import dev.sluide.editors.markdown.MdxFileViewer
import dev.sluide.editors.python.PythonFileViewer
import dev.sluide.editors.simple.languages.AssemblerFileViewer
import dev.sluide.editors.simple.languages.BatchFileViewer
import dev.sluide.editors.simple.languages.CFileViewer
import dev.sluide.editors.simple.languages.CSharpFileViewer
import dev.sluide.editors.simple.languages.CaddyfileFileViewer
import dev.sluide.editors.simple.languages.ClojureFileViewer
import dev.sluide.editors.simple.languages.CodeownersFileViewer
import dev.sluide.editors.simple.languages.ConfigFileViewer
import dev.sluide.editors.simple.languages.CppFileViewer
import dev.sluide.editors.simple.languages.CssFileViewer
import dev.sluide.editors.simple.languages.DFileViewer
import dev.sluide.editors.simple.languages.DartFileViewer
import dev.sluide.editors.simple.languages.DtdFileViewer
import dev.sluide.editors.simple.languages.FortranFileViewer
import dev.sluide.editors.simple.languages.GitBlameIgnoreRevsFileViewer
import dev.sluide.editors.simple.languages.GitattributesFileViewer
import dev.sluide.editors.simple.languages.GoFileViewer
import dev.sluide.editors.simple.languages.GoModFileViewer
import dev.sluide.editors.simple.languages.GroovyFileViewer
import dev.sluide.editors.simple.languages.HandlebarsFileViewer
import dev.sluide.editors.simple.languages.HtaccessFileViewer
import dev.sluide.editors.simple.languages.IgnoreFileViewer
import dev.sluide.editors.simple.languages.IniFileViewer
import dev.sluide.editors.simple.languages.JspFileViewer
import dev.sluide.editors.simple.languages.KotlinFileViewer
import dev.sluide.editors.simple.languages.LatexFileViewer
import dev.sluide.editors.simple.languages.LessFileViewer
import dev.sluide.editors.simple.languages.LispFileViewer
import dev.sluide.editors.simple.languages.LuaFileViewer
import dev.sluide.editors.simple.languages.MailmapFileViewer
import dev.sluide.editors.simple.languages.MakefileFileViewer
import dev.sluide.editors.simple.languages.PascalFileViewer
import dev.sluide.editors.simple.languages.PerlFileViewer
import dev.sluide.editors.simple.languages.PhpFileViewer
import dev.sluide.editors.simple.languages.PowerShellFileViewer
import dev.sluide.editors.simple.languages.PropertiesFileViewer
import dev.sluide.editors.simple.languages.ProtobufFileViewer
import dev.sluide.editors.simple.languages.RubyFileViewer
import dev.sluide.editors.simple.languages.RustFileViewer
import dev.sluide.editors.simple.languages.SassFileViewer
import dev.sluide.editors.simple.languages.ScalaFileViewer
import dev.sluide.editors.simple.languages.ScssFileViewer
import dev.sluide.editors.simple.languages.ShellFileViewer
import dev.sluide.editors.simple.languages.SingleFileComponentFileViewer
import dev.sluide.editors.simple.languages.SqlFileViewer
import dev.sluide.editors.simple.languages.SshConfigFileViewer
import dev.sluide.editors.simple.languages.TclFileViewer
import dev.sluide.editors.simple.languages.VhdlFileViewer
import dev.sluide.editors.simple.languages.VisualBasicFileViewer
import dev.sluide.editors.toml.TomlFileViewer
import dev.sluide.editors.typescript.JavaScriptFileViewer
import dev.sluide.editors.typescript.JsxFileViewer
import dev.sluide.editors.typescript.TsxFileViewer
import dev.sluide.editors.typescript.TypeScriptFileViewer
import dev.sluide.ide.TestHighlighters
import dev.sluide.textediting.CommentSyntax
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * How each code viewer comments out lines (Shortcut+/); the sources of the previews: PreviewCommentSyntaxTest. Add a
 * row per viewer.
 */
class ViewerCommentSyntaxTest {
    @Test
    fun `code viewers comment out lines in their language`() {
        val expected =
            mapOf(
                PythonFileViewer() to CommentSyntax.HASH,
                RubyFileViewer() to CommentSyntax.HASH,
                PhpFileViewer() to CommentSyntax.SLASHES,
                PerlFileViewer() to CommentSyntax.HASH,
                LuaFileViewer() to CommentSyntax.LUA,
                ClojureFileViewer() to CommentSyntax.SEMICOLON,
                LispFileViewer() to CommentSyntax.SEMICOLON,
                TclFileViewer() to CommentSyntax.HASH,
                BatchFileViewer() to CommentSyntax.REM,
                KotlinFileViewer() to CommentSyntax.SLASHES,
                GroovyFileViewer() to CommentSyntax.SLASHES,
                JavaFileViewer() to CommentSyntax.SLASHES,
                CFileViewer() to CommentSyntax.SLASHES,
                CppFileViewer() to CommentSyntax.SLASHES,
                CSharpFileViewer() to CommentSyntax.SLASHES,
                GoFileViewer() to CommentSyntax.SLASHES,
                GoModFileViewer() to CommentSyntax.LINE_SLASHES,
                RustFileViewer() to CommentSyntax.SLASHES,
                DFileViewer() to CommentSyntax.SLASHES,
                ScalaFileViewer() to CommentSyntax.SLASHES,
                DartFileViewer() to CommentSyntax.SLASHES,
                VisualBasicFileViewer() to CommentSyntax.APOSTROPHE,
                PascalFileViewer() to CommentSyntax.PASCAL,
                FortranFileViewer() to CommentSyntax.BANG,
                AssemblerFileViewer() to CommentSyntax.SEMICOLON,
                VhdlFileViewer() to CommentSyntax.DOUBLE_DASH,
                JavaScriptFileViewer() to CommentSyntax.SLASHES,
                TypeScriptFileViewer() to CommentSyntax.SLASHES,
                JsxFileViewer() to CommentSyntax.SLASHES,
                TsxFileViewer() to CommentSyntax.SLASHES,
                ScssFileViewer() to CommentSyntax.SLASHES,
                LessFileViewer() to CommentSyntax.SLASHES,
                SassFileViewer() to CommentSyntax.SLASHES,
                CssFileViewer() to CommentSyntax.CSS,
                MdxFileViewer(TestHighlighters.registry) to CommentSyntax.XML,
                SingleFileComponentFileViewer() to CommentSyntax.XML,
                ProtobufFileViewer() to CommentSyntax.SLASHES,
                LatexFileViewer() to CommentSyntax.PERCENT,
                HandlebarsFileViewer() to CommentSyntax.HANDLEBARS,
                JspFileViewer() to CommentSyntax.JSP,
                DtdFileViewer() to CommentSyntax.XML,
                HtaccessFileViewer() to CommentSyntax.HASH,
                SqlFileViewer() to CommentSyntax.SQL,
                ShellFileViewer() to CommentSyntax.HASH,
                PowerShellFileViewer() to CommentSyntax.POWERSHELL,
                MakefileFileViewer() to CommentSyntax.HASH,
                IniFileViewer() to CommentSyntax.SEMICOLON,
                ConfigFileViewer() to CommentSyntax.HASH,
                CodeownersFileViewer() to CommentSyntax.HASH,
                GitattributesFileViewer() to CommentSyntax.HASH,
                MailmapFileViewer() to CommentSyntax.HASH,
                Json5FileViewer() to CommentSyntax.SLASHES,
                JsonLinesFileViewer() to CommentSyntax.NONE,
                PropertiesFileViewer() to CommentSyntax.HASH,
                IgnoreFileViewer() to CommentSyntax.HASH,
                GitBlameIgnoreRevsFileViewer() to CommentSyntax.HASH,
                SshConfigFileViewer() to CommentSyntax.HASH,
                CaddyfileFileViewer() to CommentSyntax.HASH,
                TomlFileViewer() to CommentSyntax.HASH,
                BicepParamFileViewer() to CommentSyntax.SLASHES,
                TerraformFileViewer() to CommentSyntax.SLASHES,
                KqlFileViewer() to CommentSyntax.LINE_SLASHES,
                GraphQlFileViewer() to CommentSyntax.HASH,
            )
        for ((viewer, comment) in expected) assertEquals(comment, viewer.comment, viewer::class.simpleName)
    }
}
