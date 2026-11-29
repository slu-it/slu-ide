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
import dev.sluide.jsonschema.SchemaRef
import dev.sluide.jsonschema.SchemaStore
import java.util.Collections
import java.util.WeakHashMap

/**
 * The compiled schemas of one [SchemaStore], at most [CAPACITY] of them, least recently used out first. Thread-safe:
 * two threads that miss at the same time both compile and the later one's result stays, which costs time, not
 * correctness. A schema is cached under its [SchemaRef.id]: a download or update shows after the app restarts.
 */
internal class SchemaCompiler {
    // Oldest use first: a hit moves its entry to the end, a miss that overflows drops the first.
    private val cache = LinkedHashMap<String, Schema>()

    /** The compiled schema of [ref], or null when its text is not available or the library refuses it. */
    fun schema(
        store: SchemaStore,
        ref: SchemaRef,
    ): Schema? {
        synchronized(cache) { cache.remove(ref.id)?.also { cache[ref.id] = it } }?.let { return it }
        val text = store.text(ref) ?: return null
        val schema = compile(store, ref, text) ?: return null
        synchronized(cache) {
            cache.remove(ref.id)
            cache[ref.id] = schema
            if (cache.size > CAPACITY) cache.remove(cache.keys.first())
        }
        return schema
    }

    private fun compile(
        store: SchemaStore,
        ref: SchemaRef,
        text: String,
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
                    .schemas { uri -> store.texts.read(uri) }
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

        private val compilers = Collections.synchronizedMap(WeakHashMap<SchemaStore, SchemaCompiler>())

        /** The compiler that belongs to [store]. */
        fun of(store: SchemaStore): SchemaCompiler =
            synchronized(compilers) { compilers.getOrPut(store) { SchemaCompiler() } }
    }
}
