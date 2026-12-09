package dev.sluide.editors.asciidoc.engine

// The gem inside the asciidoctorj jar; its folder names Asciidoctor's version, so a bump of asciidoctorj moves it.
private const val STYLESHEET = "gems/asciidoctor-2.0.26/data/stylesheets/asciidoctor-default.css"

private val stylesheet: String by lazy {
    val stream =
        checkNotNull(AsciidocEngine::class.java.classLoader.getResourceAsStream(STYLESHEET)) {
            "$STYLESHEET is not on the class path"
        }
    stream.use { String(it.readAllBytes(), Charsets.UTF_8) }
}

/** Asciidoctor's default stylesheet (MIT), as the gem bundles it, for the preview and the export (ADR 0210). */
internal fun asciidoctorStylesheet(): String = stylesheet
