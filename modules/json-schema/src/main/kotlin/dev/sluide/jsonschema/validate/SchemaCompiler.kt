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
    private val cache =
        object : LinkedHashMap<String, Schema>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Schema>) = size > CAPACITY
        }

    /** The compiled schema of [ref], or null when its text is not available or the library refuses it. */
    fun schema(
        store: SchemaStore,
        ref: SchemaRef,
    ): Schema? {
        synchronized(cache) { cache[ref.id] }?.let { return it }
        val text = store.text(ref) ?: return null
        val schema = compile(store, ref, text) ?: return null
        synchronized(cache) { cache[ref.id] = schema }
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
                    .schemaLoader { loader -> loader.fetchRemoteResources(false) }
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
