package dev.sluide.editors.intelligence.binding

private val log = System.getLogger(AddedFeatures::class.java.name)

/**
 * The binding features other modules added for one server's bindings (`CodeIntelligence.addBindingFeature`, ADR 0145
 * amendment): one feature of every binding, after the built-in ones, that attaches each added feature to the bindings
 * of its spec id, those bound when it is added and those bound later, until its handle closes. FX thread.
 */
internal class AddedFeatures : BindingFeature {
    /** An added feature; told apart by identity, so one feature may be added twice. */
    private class Entry(
        val specId: String,
        val feature: BindingFeature,
    )

    private val entries = mutableListOf<Entry>()

    /** The bindings attached to and the handles of the added features on each, in the order attached. */
    private val bindings = LinkedHashMap<DocumentBinding, LinkedHashMap<Entry, AutoCloseable>>()

    override fun attach(binding: DocumentBinding): AutoCloseable {
        val handles = LinkedHashMap<Entry, AutoCloseable>()
        bindings[binding] = handles
        entries.toList().forEach { attach(binding, it, handles) }
        return AutoCloseable {
            bindings.remove(binding)
            handles.values.reversed().forEach { close(it, binding) }
        }
    }

    /** Adds [feature] for the bindings of [specId], now and later; the handle detaches it from all of them. */
    fun add(
        specId: String,
        feature: BindingFeature,
    ): AutoCloseable {
        val entry = Entry(specId, feature)
        entries += entry
        bindings.toList().forEach { (binding, handles) -> attach(binding, entry, handles) }
        return AutoCloseable {
            entries.remove(entry)
            bindings.forEach { (binding, handles) -> handles.remove(entry)?.let { close(it, binding) } }
        }
    }

    private fun attach(
        binding: DocumentBinding,
        entry: Entry,
        handles: MutableMap<Entry, AutoCloseable>,
    ) {
        if (binding.spec.id != entry.specId) return
        try {
            entry.feature.attach(binding)?.let { handles[entry] = it }
        } catch (e: RuntimeException) {
            log.log(System.Logger.Level.ERROR, "A code intelligence feature failed to attach to ${binding.file}", e)
        }
    }

    private fun close(
        handle: AutoCloseable,
        binding: DocumentBinding,
    ) {
        try {
            handle.close()
        } catch (e: Exception) {
            log.log(System.Logger.Level.ERROR, "Could not close a code intelligence feature of ${binding.file}", e)
        }
    }
}
