package dev.sluide.cargo.view

import dev.sluide.cargo.model.CargoWorkspace
import dev.sluide.cargo.session.CargoLoad
import dev.sluide.cargo.session.realPath
import dev.sluide.rustcommon.CARGO_TRUST_CHECK_ID
import javafx.application.Platform
import java.nio.file.Path

/**
 * Keeps a Cargo view's [pane] showing the packages of its workspace root, as the window's session has them: loads the
 * root when the view opens and when the folder's trust comes to allow cargo ([LoadRule]), and on [refresh]; follows
 * what other views load and what saves make stale. FX thread; the session tells from its own.
 */
internal class CargoPackages(
    private val views: CargoViews,
    private val pane: PackageTreePane,
    private val file: () -> Path,
    private val projectFolder: () -> Path?,
) : AutoCloseable {
    private val session = views.session
    private val rule = LoadRule()

    /** The workspace root of the file, `null` outside the project folder (or before [opened]). */
    var root: Path? = null
        private set

    /** The file as cargo names manifests: its real path (links resolved), as `cargo metadata` gives them. */
    var manifest: Path = file()
        private set

    /** The workspace the tree shows, so that a change of another root keeps its expansion and selection. */
    var workspace: CargoWorkspace? = null
        private set

    /** Called after the pane changed. */
    var onShown: () -> Unit = {}

    private var closed = false

    private val subscriptions: List<AutoCloseable> =
        views.projectTrust.state
            // The trust changes on the FX thread.
            .subscribe { _, _ -> trustChanged() }
            .let { trust ->
                listOf(AutoCloseable { trust.unsubscribe() }, session.onChange { onFx(::rootChanged) })
            }

    private val allowed: Boolean get() = views.projectTrust.allows(CARGO_TRUST_CHECK_ID)

    /** The root is being looked up ([opened]); the pane says "Loading…" meanwhile. */
    private var looking = false

    /** Counts the lookups, so that only the last one's root is taken (the file may move again meanwhile). */
    private var lookupCount = 0

    /**
     * The view opened, or its file moved: finds the workspace root off the FX thread ([CargoViews.lookups]: it reads
     * the manifests on the way up to the project folder), then loads it unless the session has it.
     */
    fun opened() {
        if (closed) return
        val lookup = ++lookupCount
        val folder = projectFolder()
        val file = file()
        root = null
        looking = true
        show()
        views.lookups.execute {
            val manifest = realPath(file)
            // A failed lookup (an unreadable folder on the way up) ends as no root: the note says so, not Loading… for good.
            val root =
                try {
                    folder?.let { views.findRoot(file, it) }
                } catch (_: RuntimeException) {
                    null
                }
            Platform.runLater { if (!closed && lookup == lookupCount) found(manifest, root) }
        }
    }

    private fun found(
        manifest: Path,
        root: Path?,
    ) {
        this.manifest = manifest
        this.root = root
        looking = false
        root?.let { if (rule.opened(session.state(it))) session.load(it) }
        show()
    }

    /** Refresh: loads the root again; the session ignores it while it loads the root. */
    fun refresh() {
        val root = root ?: return
        session.load(root)
    }

    /** Retry: looks for cargo again; the session's reset of the root loads it ([rootChanged]), here and in every view. */
    fun retry() = session.forgetToolchain()

    /** Unsubscribed on [close]. */
    private fun trustChanged() {
        val root = root
        if (root != null && allowed && rule.trusted(session.state(root))) session.load(root)
        show()
    }

    private fun rootChanged() {
        val root = root
        if (closed) return
        if (root != null && allowed && rule.changed(session.state(root))) session.load(root)
        show()
    }

    /**
     * Shows the root's packages, or the note of its state: "Loading…" while the root is looked up, and outside the
     * trust check's coverage for a file outside the project folder.
     */
    private fun show() {
        val load = if (looking) CargoLoad.Loading else root?.let(session::state) ?: CargoLoad.OutsideCoverage
        val note = cargoNote(views.projectTrust.state.get(), load)
        if (note != null) {
            workspace = null
            pane.showNote(note)
        } else if (load is CargoLoad.Loaded && load.workspace != workspace) {
            workspace = load.workspace
            pane.showPackages(packageTree(load.workspace, manifest))
        }
        pane.showStale(note == null && load is CargoLoad.Loaded && load.stale)
        onShown()
    }

    override fun close() {
        closed = true
        subscriptions.forEach(AutoCloseable::close)
    }

    private fun onFx(action: () -> Unit) {
        if (Platform.isFxApplicationThread()) action() else Platform.runLater(action)
    }
}
