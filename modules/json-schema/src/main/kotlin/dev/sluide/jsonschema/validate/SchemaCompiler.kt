package dev.sluide.jsonschema.validate

import com.networknt.schema.InputFormat
import com.networknt.schema.Schema
import com.networknt.schema.SchemaLocation
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SchemaRegistryConfig
import com.networknt.schema.dialect.DefaultDialectRegistry
import com.networknt.schema.dialect.Dialect
import com.networknt.schema.dialect.DialectRegistry
import com.networknt.schema.dialect.Draft7
import dev.sluide.jsonschema.SchemaOrigin
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import dev.sluide.jsonschema.match.LocalSchemas
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicLong

/**
 * The compiled schemas of one [SchemaStore] (it holds its compiler): at most [capacity] of them and [maxChars]
 * characters of schema text (the root and every part it loaded), least recently used out first. Thread-safe: two
 * threads that miss at the same time both compile and the later one's result stays, which costs time, not
 * correctness.
 *
 * An entry is keyed by the schema's id and the store's generation, so a download or an update (which raise it) makes
 * the next validation compile the new text; the parts a compiled schema loads lazily sit inside the entry, so the
 * same key covers them. A local file adds its modification time and size. A schema the library refuses is kept as
 * refused under the same key and not parsed again until that changes.
 */
internal class SchemaCompiler(
    capacity: Int = CAPACITY,
    maxChars: Long = MAX_CHARS,
) {
    // The compiled schema (null: the library refused its text), the characters of text it was built from and
    // whether the library refused a part of it when it first ran.
    internal class Compiled(
        private val schema: Schema?,
        val chars: AtomicLong,
    ) {
        @Volatile
        private var broken = false

        /** The compiled schema, null when the library refused its text or one of its parts. */
        val usable: Schema? get() = schema.takeUnless { broken }

        /** The library refused a part of this very entry when it first ran; a newer entry is not touched. */
        fun markBroken() {
            broken = true
        }
    }

    private val cache = Lru<Compiled>(capacity, maxChars) { it.chars.get() }

    /** The entry of [ref]: its compiled schema and what became of it, null when its text is not available. */
    fun compiled(
        store: SchemaStore,
        ref: SchemaRef,
    ): Compiled? {
        val key = keyOf(store, ref)
        return cache[key] ?: build(store, ref, key)
    }

    /** The compiled schema of [ref], or null when its text is not available or the library refuses it. */
    fun schema(
        store: SchemaStore,
        ref: SchemaRef,
    ): Schema? = compiled(store, ref)?.usable

    private fun keyOf(
        store: SchemaStore,
        ref: SchemaRef,
    ): String {
        val stamp = if (ref.source == SchemaOrigin.LOCAL_FILE) localStamp(ref) else ""
        return "${ref.id}\u0000${store.generation}\u0000$stamp"
    }

    private fun localStamp(ref: SchemaRef): String {
        val path = LocalSchemas.pathOf(ref) ?: return "none"
        return try {
            "${Files.getLastModifiedTime(path).toMillis()}/${Files.size(path)}"
        } catch (_: IOException) {
            "gone"
        }
    }

    private fun build(
        store: SchemaStore,
        ref: SchemaRef,
        key: String,
    ): Compiled? {
        val text = store.text(ref) ?: return null
        val chars = AtomicLong(text.length.toLong())
        val compiled = Compiled(compile(store, ref, text, chars), chars)
        cache[key] = compiled
        return compiled
    }

    private fun compile(
        store: SchemaStore,
        ref: SchemaRef,
        text: String,
        chars: AtomicLong,
    ): Schema? =
        try {
            val config =
                SchemaRegistryConfig
                    .builder()
                    .formatAssertionsEnabled(false)
                    .regularExpressionFactory(BoundedRegex.standard)
                    .build()
            val registry =
                SchemaRegistry
                    .builder()
                    .dialectRegistry(DraftSevenFallback)
                    .defaultDialectId(Draft7.getInstance().id)
                    .schemaRegistryConfig(config)
                    // Remote loading stays at the library's default, off: SchemaCompilerTest reads a file and a web
                    // address through a `$ref` and fails if either is fetched.
                    .schemas { uri -> store.texts.read(uri)?.also { chars.addAndGet(it.length.toLong()) } }
                    .build()
            registry.getSchema(SchemaLocation.of(ref.url ?: ref.id), text, InputFormat.JSON)
        } catch (_: Exception) {
            null
        } catch (_: StackOverflowError) {
            null
        }

    /** Dialects as the library knows them, draft-07 for any other `$schema` (the Kubernetes files name a bare one). */
    private object DraftSevenFallback : DialectRegistry {
        private val known = DefaultDialectRegistry()

        override fun getDialect(
            dialectId: String,
            schemaRegistry: SchemaRegistry,
        ): Dialect =
            try {
                known.getDialect(dialectId, schemaRegistry)
            } catch (_: RuntimeException) {
                null
            } ?: Draft7.getInstance()
    }

    companion object {
        const val CAPACITY = 32
        const val MAX_CHARS = 64L * 1024 * 1024
    }
}
