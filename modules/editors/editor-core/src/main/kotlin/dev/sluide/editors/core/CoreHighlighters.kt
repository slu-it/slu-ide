package dev.sluide.editors.core

import dev.sluide.editors.core.highlight.CompiledLanguages
import dev.sluide.editors.core.highlight.ConfigLanguages
import dev.sluide.editors.core.highlight.CoreMarkupLanguages
import dev.sluide.editors.core.highlight.DynamicLanguages
import dev.sluide.editors.core.highlight.ScriptLanguages
import dev.sluide.editors.core.highlight.TomlHighlighter
import dev.sluide.editors.core.highlight.WebLanguages

/**
 * The shared highlighters of the languages that take one line to set up on RSyntaxTextArea's lexers, for code that
 * always highlights the same language. Code that knows a language only by its name (a Markdown code fence) looks it
 * up in [SyntaxHighlighters], which also has the languages of other modules (Markdown, Mermaid, Bicep, …).
 */
object CoreHighlighters {
    /** Java. */
    val java: SyntaxHighlighter = ScriptLanguages.java

    /** C. */
    val c: SyntaxHighlighter = CompiledLanguages.c

    /** C++, also C and C++ headers. */
    val cpp: SyntaxHighlighter = CompiledLanguages.cpp

    /** C#. */
    val csharp: SyntaxHighlighter = CompiledLanguages.csharp

    /** Go. */
    val go: SyntaxHighlighter = CompiledLanguages.go

    /** Go's `go.mod` and `go.work` files. */
    val goMod: SyntaxHighlighter = CompiledLanguages.goMod

    /** Rust. */
    val rust: SyntaxHighlighter = CompiledLanguages.rust

    /** D. */
    val d: SyntaxHighlighter = CompiledLanguages.d

    /** Scala. */
    val scala: SyntaxHighlighter = CompiledLanguages.scala

    /** Dart. */
    val dart: SyntaxHighlighter = CompiledLanguages.dart

    /** Visual Basic, also VB.NET and VBScript. */
    val visualBasic: SyntaxHighlighter = CompiledLanguages.visualBasic

    /** Pascal and Delphi. */
    val pascal: SyntaxHighlighter = CompiledLanguages.pascal

    /** Fortran. */
    val fortran: SyntaxHighlighter = CompiledLanguages.fortran

    /** x86 assembler. */
    val assembler: SyntaxHighlighter = CompiledLanguages.assembler

    /** VHDL. */
    val vhdl: SyntaxHighlighter = CompiledLanguages.vhdl

    /** Kotlin, also Gradle's Kotlin DSL. */
    val kotlin: SyntaxHighlighter = ScriptLanguages.kotlin

    /** Groovy, also Gradle's Groovy DSL. */
    val groovy: SyntaxHighlighter = ScriptLanguages.groovy

    /** Python. */
    val python: SyntaxHighlighter = ScriptLanguages.python

    /** Ruby. */
    val ruby: SyntaxHighlighter = DynamicLanguages.ruby

    /** PHP. */
    val php: SyntaxHighlighter = DynamicLanguages.php

    /** Perl. */
    val perl: SyntaxHighlighter = DynamicLanguages.perl

    /** Lua. */
    val lua: SyntaxHighlighter = DynamicLanguages.lua

    /** Clojure, also EDN. */
    val clojure: SyntaxHighlighter = DynamicLanguages.clojure

    /** Lisp, also Emacs Lisp, Scheme and Racket. */
    val lisp: SyntaxHighlighter = DynamicLanguages.lisp

    /** Tcl. */
    val tcl: SyntaxHighlighter = DynamicLanguages.tcl

    /** Windows batch files (`.bat`, `.cmd`). */
    val batch: SyntaxHighlighter = DynamicLanguages.batch

    /** SQL. */
    val sql: SyntaxHighlighter = ScriptLanguages.sql

    /** Shell scripts (`sh`, `bash`, `zsh`, …). */
    val shell: SyntaxHighlighter = ScriptLanguages.shell

    /** PowerShell. */
    val powerShell: SyntaxHighlighter = ScriptLanguages.powerShell

    /** JavaScript. */
    val javaScript: SyntaxHighlighter = WebLanguages.javaScript

    /** JavaScript with JSX. */
    val javaScriptReact: SyntaxHighlighter = WebLanguages.javaScriptReact

    /** TypeScript. */
    val typeScript: SyntaxHighlighter = WebLanguages.typeScript

    /** TypeScript with JSX. */
    val typeScriptReact: SyntaxHighlighter = WebLanguages.typeScriptReact

    /** JSON, also with `//` comments (`tsconfig.json`) and JSON Lines. */
    val json: SyntaxHighlighter = WebLanguages.json

    /** XML, also SVG. */
    val xml: SyntaxHighlighter = WebLanguages.xml

    /** HTML, with embedded `<script>` and `<style>` content. */
    val html: SyntaxHighlighter = WebLanguages.html

    /** Protocol Buffers. */
    val protobuf: SyntaxHighlighter = CoreMarkupLanguages.protobuf

    /** LaTeX. */
    val latex: SyntaxHighlighter = CoreMarkupLanguages.latex

    /** Handlebars and Mustache templates. */
    val handlebars: SyntaxHighlighter = WebLanguages.handlebars

    /** JavaServer Pages. */
    val jsp: SyntaxHighlighter = WebLanguages.jsp

    /** XML document type definitions. */
    val dtd: SyntaxHighlighter = WebLanguages.dtd

    /** Apache's `.htaccess` and configuration files. */
    val htaccess: SyntaxHighlighter = WebLanguages.htaccess

    /** Vue and Svelte single-file components. */
    val singleFileComponent: SyntaxHighlighter = WebLanguages.singleFileComponent

    /** CSS. */
    val css: SyntaxHighlighter = WebLanguages.css

    /** Less. */
    val less: SyntaxHighlighter = WebLanguages.less

    /** SCSS. */
    val scss: SyntaxHighlighter = WebLanguages.scss

    /** Sass, the indented syntax. */
    val sass: SyntaxHighlighter = WebLanguages.sass

    /** TOML (`Cargo.toml`, `pyproject.toml`, the TOML lock files), with an own tokenizer (ADR 0031). */
    val toml: SyntaxHighlighter = TomlHighlighter

    /** YAML, also GitHub Actions workflows. */
    val yaml: SyntaxHighlighter = ConfigLanguages.yaml

    /** Dockerfiles and Containerfiles. */
    val dockerfile: SyntaxHighlighter = ConfigLanguages.dockerfile

    /** Makefiles. */
    val makefile: SyntaxHighlighter = ConfigLanguages.makefile

    /** INI-style configuration (`.ini`, `.cfg`, `.editorconfig`, `.gitconfig`, …). */
    val ini: SyntaxHighlighter = ConfigLanguages.ini

    /** Java `.properties` files. */
    val properties: SyntaxHighlighter = ConfigLanguages.properties

    /** GitHub's `CODEOWNERS`. */
    val codeowners: SyntaxHighlighter = ConfigLanguages.codeowners

    /** `.gitattributes`. */
    val gitattributes: SyntaxHighlighter = ConfigLanguages.gitattributes

    /** Git's `.mailmap`. */
    val mailmap: SyntaxHighlighter = ConfigLanguages.mailmap

    /** Ignore files (`.gitignore`, `.dockerignore`, …). */
    val ignoreFile: SyntaxHighlighter = ConfigLanguages.ignoreFile

    /** Git's `.git-blame-ignore-revs`. */
    val blameIgnoreRevs: SyntaxHighlighter = ConfigLanguages.blameIgnoreRevs

    /** OpenSSH's `ssh_config` and `sshd_config`. */
    val sshConfig: SyntaxHighlighter = ConfigLanguages.sshConfig

    /** Caddyfiles. */
    val caddyfile: SyntaxHighlighter = ConfigLanguages.caddyfile

    /** IntelliJ's cookie jar (`http-client.cookies`): its header line as a comment. */
    val cookies: SyntaxHighlighter = ConfigLanguages.cookies

    /** `.env` files. */
    val env: SyntaxHighlighter = ConfigLanguages.env

    /** PEM files (certificates, keys): their `BEGIN`/`END` lines and headers. */
    val pem: SyntaxHighlighter = ConfigLanguages.pem
}
