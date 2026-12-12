package dev.sluide.cargo.model

import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.nio.file.InvalidPathException
import java.nio.file.Path

private val mapper = JsonMapper.builder().build()

private val LIBRARY_KINDS = setOf("lib", "rlib", "dylib", "cdylib", "staticlib", "proc-macro")

/**
 * Reads the output of `cargo metadata --no-deps --format-version 1`. The output is untrusted (it comes from a tool that
 * runs build scripts of the project's own manifests): its size is capped, and every shape the code relies on is checked,
 * so that nothing else than a [CargoMetadataException] comes out.
 */
object CargoMetadata {
    /** The most output of `cargo metadata` that is read: 16 MiB. */
    const val MAX_BYTES = 16 shl 20

    /** Parses `cargo metadata --no-deps --format-version 1` output; throws [CargoMetadataException] on anything else. */
    fun parse(json: String): CargoWorkspace {
        if (json.length > MAX_BYTES) refuse("The output of cargo metadata is over 16 MiB")
        val root =
            try {
                mapper.readTree(json)
            } catch (e: JacksonException) {
                throw CargoMetadataException("The output of cargo metadata is not JSON: ${e.originalMessage}")
            }
        if (!root.isObject) refuse("The output of cargo metadata is not a JSON object")
        if (!root.path("version").let { it.isInt && it.intValue() == 1 }) {
            refuse("cargo metadata's format version is not 1")
        }
        val workspaceRoot = path(root, "workspace_root")
        val members = array(root, "workspace_members").map { entry(it, "workspace_members") }.toSet()
        val packages = array(root, "packages").map { pkg(it) }
        val byId = packages.associateBy { it.first }
        members.firstOrNull { it !in byId }?.let {
            refuse(
                "The workspace member $it is not among cargo metadata's packages",
            )
        }
        val chosen = members.map { byId.getValue(it).second }.sortedBy { it.name }
        return CargoWorkspace(workspaceRoot, chosen)
    }

    private fun refuse(message: String): Nothing = throw CargoMetadataException(message)

    private fun pkg(node: JsonNode): Pair<String, CargoPackage> {
        val name = text(node, "name").also { if (it.isEmpty()) refuse("A package of cargo metadata has no name") }
        val id = text(node, "id")
        val targets =
            array(node, "targets")
                .flatMap { target(it) }
                .sortedWith(compareBy({ it.kind }, { it.name }))
        return id to CargoPackage(name, text(node, "version"), path(node, "manifest_path"), targets)
    }

    /** One target per kind of the target that the view shows: a `lib` and `cdylib` target is one [TargetKind.LIB]. */
    private fun target(node: JsonNode): List<CargoTarget> {
        val name = text(node, "name").also { if (it.isEmpty()) refuse("A target of cargo metadata has no name") }
        val kinds = array(node, "kind").map { entry(it, "kind") }.mapNotNull(::kindOf).distinct()
        val source = path(node, "src_path")
        val features =
            if (node.has("required-features")) {
                array(node, "required-features").map { entry(it, "required-features") }
            } else {
                emptyList()
            }
        return kinds.map { CargoTarget(name, it, source, features) }
    }

    private fun kindOf(kind: String): TargetKind? =
        when (kind) {
            in LIBRARY_KINDS -> TargetKind.LIB
            "bin" -> TargetKind.BIN
            "example" -> TargetKind.EXAMPLE
            "test" -> TargetKind.TEST
            "bench" -> TargetKind.BENCH
            else -> null
        }

    private fun text(
        node: JsonNode,
        field: String,
    ): String {
        val value = node.path(field)
        return if (value.isString) value.stringValue() else refuse("cargo metadata has no text \"$field\"")
    }

    private fun entry(
        value: JsonNode,
        list: String,
    ): String =
        if (value.isString) value.stringValue() else refuse("An entry of \"$list\" in cargo metadata is not text")

    private fun array(
        node: JsonNode,
        field: String,
    ): List<JsonNode> {
        val value = node.path(field)
        return if (value.isArray) value.toList() else refuse("cargo metadata has no list \"$field\"")
    }

    private fun path(
        node: JsonNode,
        field: String,
    ): Path {
        val text = text(node, field)
        val path =
            try {
                Path.of(text)
            } catch (_: InvalidPathException) {
                refuse("The \"$field\" of cargo metadata is not a path")
            }
        if (!path.isAbsolute) refuse("The \"$field\" of cargo metadata is not an absolute path: $text")
        return path.normalize()
    }
}
