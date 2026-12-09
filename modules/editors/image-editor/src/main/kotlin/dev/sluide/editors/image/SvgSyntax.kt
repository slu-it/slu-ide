package dev.sluide.editors.image

import java.io.StringReader
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamException

/**
 * Whether the text of an SVG is well-formed XML, for the live preview: a half-typed SVG is not worth a reload that
 * would show a broken image. The StAX parser is set up as `XmlParser` of xml-editor does (docs/safety.md, "Untrusted
 * input"): the JDK's own factory, DTDs and external entities off, so nothing is resolved or read, and a depth limit.
 * Unlike there it is namespace aware, as WebKit is: an unbound prefix or a repeated attribute is a problem too.
 * Duplicated here because image-editor does not depend on xml-editor (unrelated editor modules, docs/architecture.md).
 */
internal object SvgSyntax {
    /** Deeper nesting is a problem; the parser's recursion stays bounded. */
    private const val MAX_DEPTH = 250

    private fun factory(): XMLInputFactory =
        // Not newFactory(): a StAX implementation on the class path must never replace the hardened JDK one.
        XMLInputFactory.newDefaultFactory().apply {
            // A DOCTYPE is skipped, never loaded; so its entities are undeclared, which is an error.
            setProperty(XMLInputFactory.SUPPORT_DTD, false)
            setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false)
            setProperty("javax.xml.accessExternalDTD", "")
            setProperty("jdk.xml.maxElementDepth", MAX_DEPTH)
            // Since JDK 24 the built-in entities (&amp; &lt; …) count against these limits (100,000 each), so valid
            // files with more references would fail. Safe to lift: with DTDs off only built-in and character
            // references exist.
            setProperty("jdk.xml.maxGeneralEntitySizeLimit", 0)
            setProperty("jdk.xml.totalEntitySizeLimit", 0)
        }

    /** The namespace-aware parser's messages are keys: `http://www.w3.org/TR/...#Key?arg&arg`. */
    private val key = Regex("""^https?://\S*#(\w+)(?:\?(.*))?$""")

    /** [message] as a sentence if it is one of the parser's keys, else the key's name; other messages as they are. */
    fun readable(message: String): String {
        val match = key.matchEntire(message) ?: return message
        val name = match.groupValues[1]
        val args = match.groupValues[2].split('&')
        // A JDK that changes a key's arguments must not stop the preview: its name then stands for the message. The
        // split has a first part; with a third there is a second.
        val first = args[0]
        val second = args.getOrNull(1)
        val third = args.getOrNull(2)
        return when {
            name == "AttributePrefixUnbound" && third != null -> {
                "The prefix \"$third\" of the attribute \"$second\" is not bound to a namespace."
            }

            name == "ElementPrefixUnbound" && second != null -> {
                "The prefix \"$first\" of the element \"$second\" is not bound to a namespace."
            }

            name == "AttributeNotUnique" && second != null -> {
                "The attribute \"$second\" appears twice in the element \"$first\"."
            }

            else -> {
                name
            }
        }
    }

    /** The parser's message of [text] ("Line 3, column 7: …"), or null if it is well-formed XML. */
    fun problem(text: String): String? =
        try {
            val reader = factory().createXMLStreamReader(StringReader(text))
            while (reader.hasNext()) reader.next()
            null
        } catch (e: XMLStreamException) {
            // The JDK's messages start with `ParseError at [row,col]:[3,7]\nMessage: `, whose place the location has.
            val where = e.location?.let { "Line ${it.lineNumber}, column ${it.columnNumber}: " }.orEmpty()
            where +
                readable(
                    e.message
                        .orEmpty()
                        .substringAfter("Message:")
                        .trim(),
                )
        }
}
