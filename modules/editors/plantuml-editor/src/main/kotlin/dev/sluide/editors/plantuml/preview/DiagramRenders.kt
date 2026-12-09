package dev.sluide.editors.plantuml.preview

import dev.sluide.editors.plantuml.engine.PlantUml
import dev.sluide.editors.plantuml.engine.Rendering
import java.util.concurrent.CompletableFuture

/**
 * The PlantUML renderings of one view (a `.puml` file's preview, a Markdown page's fences): each (source, first line)
 * is drawn by [render] in the background once (fences always ask with first line 1 and shift the error lines
 * themselves, so a moved fence is the same key), and kept, the [cacheSize] most recently used of them; more while the
 * page asks for more, since a key the page asks for is never dropped (it would be requested again, endlessly).
 *
 * A page asks [get] for each of its diagrams while it is built. A missing one is requested (once while it is pending),
 * and when it arrives [rerender] runs on the FX thread ([runLater]), so that the page is built again with it, but only
 * if the page asked for it: if its key is among those [get] was called with since the previous rerender began (since
 * creation before the first). A page built again forgets what earlier pages asked for, so a result for a text that was
 * edited away in the meantime is kept without a pointless reload. Pages built for other reasons (a save) in between add
 * their keys to the set: a result for a text saved over before it arrived still causes one reload, which shows the
 * page of the newer text again.
 *
 * Calls come from any thread: a Markdown preview builds its pages on the build thread (ADR 0209), a `.puml` preview
 * on the FX thread; the state is guarded by a lock, held for no call of [render] or [rerender]. Results are taken in
 * and [rerender] runs on the FX thread; [render]'s futures complete on any thread. After [detach] a result is dropped.
 * [getNewest] cancels the pending requests of other keys (the engine then skips those it has not started); [get]
 * never cancels one.
 */
internal class DiagramRenders(
    private val render: (source: String, firstLine: Int) -> CompletableFuture<Rendering>,
    private val rerender: () -> Unit,
    private val runLater: (Runnable) -> Unit,
    private val cacheSize: Int = 64,
) {
    /** With [plantUml]'s renders; the pages pass `Platform::runLater`. */
    constructor(plantUml: PlantUml, rerender: () -> Unit, runLater: (Runnable) -> Unit) :
        this(plantUml::render, rerender, runLater)

    private data class Key(
        val source: String,
        val firstLine: Int,
    )

    /** In the order of use, the least recently used first. */
    private val cache = LinkedHashMap<Key, Rendering>(16, 0.75f, true)

    /**
     * The requests not arrived yet, with their futures (null between the claim of a key and the return of [render]),
     * which [getNewest] cancels.
     */
    private val pending = HashMap<Key, CompletableFuture<Rendering>?>()

    /** The keys [get] was asked for since the previous rerender began. */
    private val asked = HashSet<Key>()

    private var detached = false

    /** Guards [cache], [pending], [asked] and [detached]; held for no call of [render] or [rerender]. */
    private val lock = Any()

    /**
     * Any thread. The kept rendering of [source] whose first line is [firstLine] in the caller's numbering, or null:
     * then it is requested (once while pending) and [rerender] runs on the FX thread when it arrives.
     */
    fun get(
        source: String,
        firstLine: Int,
    ): Rendering? {
        val key = Key(source, firstLine)
        val request =
            synchronized(lock) {
                asked += key
                cache[key]?.let { return it }
                (!detached && key !in pending).also { if (it) pending[key] = null }
            }
        if (request) request(key, source, firstLine)
        return null
    }

    private fun request(
        key: Key,
        source: String,
        firstLine: Int,
    ) {
        val future = render(source, firstLine)
        // A newer text may have taken the key's claim meanwhile: then this request is outdated already.
        val outdated =
            synchronized(lock) {
                if (key in pending) pending[key] = future
                key !in pending
            }
        if (outdated) future.cancel(false)
        future.thenAccept { rendering -> runLater { arrived(key, rendering) } }
    }

    /**
     * Any thread. Like [get] for a view that shows one text at a time and asks again for each edit: the page now wants
     * only this key, so the pending requests of other texts are cancelled (a render the engine has not started is
     * skipped; one it draws already runs on and its result is dropped) and a result for them no longer rerenders.
     */
    fun getNewest(
        source: String,
        firstLine: Int,
    ): Rendering? {
        val key = Key(source, firstLine)
        val outdated =
            synchronized(lock) {
                asked.clear()
                pending.keys.filter { it != key }.mapNotNull { pending.remove(it) }
            }
        // Outside the lock: a future's dependents run on this thread.
        outdated.forEach { it.cancel(false) }
        return get(source, firstLine)
    }

    /** Any thread. The kept rendering of [source] with [firstLine], or null; unlike [get] it requests nothing. */
    fun peek(
        source: String,
        firstLine: Int,
    ): Rendering? = synchronized(lock) { cache[Key(source, firstLine)] }

    private fun arrived(
        key: Key,
        rendering: Rendering,
    ) {
        val wanted =
            synchronized(lock) {
                pending.remove(key)
                if (detached) return
                cache[key] = rendering
                // Never a key the page asks for: it would be requested again and evict another, endlessly.
                val keys = cache.keys.iterator()
                while (cache.size > cacheSize && keys.hasNext()) if (keys.next() !in asked) keys.remove()
                // Before the rerender: what the new page asks for is the set the next result is checked against.
                (key in asked).also { if (it) asked.clear() }
            }
        if (wanted) rerender()
    }

    /**
     * Any thread. Drops the results of pending requests and cancels them (a drawing the engine runs already goes on); no
     * rerender afterwards.
     */
    fun detach() {
        val outdated =
            synchronized(lock) {
                detached = true
                pending.values.filterNotNull()
            }
        outdated.forEach { it.cancel(false) }
    }
}
