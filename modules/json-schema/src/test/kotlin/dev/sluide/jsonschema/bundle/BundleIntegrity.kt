package dev.sluide.jsonschema.bundle

import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.security.MessageDigest

/** Checks a [Bundle] against its own manifest. */
internal object BundleIntegrity {
    /** Everything wrong with [bundle], one sentence each; empty when every file matches and the refs are closed. */
    fun problems(bundle: Bundle): List<String> {
        val problems = mutableListOf<String>()
        for (schema in bundle.schemas) {
            val bytes = checked(bundle, schema.file, schema.sha256, schema.bytes, problems) ?: continue
            val root = parse(bytes)
            if (root == null) {
                problems += "${schema.file} is not JSON"
                continue
            }
            val scan = SchemaRefs.scan(root, schema.uris.first())
            for (ref in scan.refs.filter { bundle.schemaFor(it) == null }) {
                problems += "${schema.file} has a ref to $ref, which is not in the bundle"
            }
        }
        for (kind in bundle.kubernetes) {
            checked(bundle, kind.file, kind.sha256, kind.bytes, problems)
        }
        return problems
    }

    private fun parse(bytes: ByteArray): JsonNode? =
        try {
            JsonMapper().readTree(bytes)
        } catch (_: JacksonException) {
            null
        }

    private fun checked(
        bundle: Bundle,
        file: String,
        sha256: String,
        size: Long,
        problems: MutableList<String>,
    ): ByteArray? {
        val bytes = bundle.read(file)
        when {
            bytes == null -> problems += "$file is missing"
            bytes.size.toLong() != size -> problems += "$file has size ${bytes.size}, the manifest says $size"
            hash(bytes) != sha256 -> problems += "$file has another sha256 than the manifest"
            else -> return bytes
        }
        return null
    }

    private fun hash(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
            "%02x".format(it)
        }
}
