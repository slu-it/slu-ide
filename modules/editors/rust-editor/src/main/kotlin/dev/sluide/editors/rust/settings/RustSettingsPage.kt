package dev.sluide.editors.rust.settings

import dev.sluide.editors.rust.RustAnalyzerInstaller
import dev.sluide.editors.rust.RustAnalyzerUpdates
import dev.sluide.editors.rust.RustCheckCommand
import dev.sluide.editors.rust.RustSettings
import dev.sluide.rustcommon.CargoSettings
import dev.sluide.servertools.ServerToolDialogs
import dev.sluide.servertools.ServerToolPageTexts
import dev.sluide.servertools.ServerToolSettingsPage
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.ComboBox
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.VBox
import javafx.stage.FileChooser
import javafx.util.StringConverter
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component
import java.io.File
import java.nio.file.Path

private val TEXTS =
    ServerToolPageTexts(
        language = "Rust",
        heading = "rust-analyzer, the language server for Rust",
        note =
            "Thoreau downloads rust-analyzer from GitHub only on Install or Update, and checks for updates only " +
                "when asked. rust-analyzer needs a Rust toolchain (cargo, rustc and the rust-src component, " +
                "installed with rustup). Once the folder is trusted it loads the project with cargo: that runs its " +
                "build scripts and proc macros and downloads its crates.",
    )

/** Languages → Rust: rust-analyzer, the language server of Rust code intelligence, with the cargo path and the check. */
@Component
class RustSettingsPage internal constructor(
    settings: RustSettings,
    cargo: CargoSettings,
    installer: RustAnalyzerInstaller,
    updates: RustAnalyzerUpdates,
    dialogs: ServerToolDialogs?,
    chooseCargo: ((current: String) -> Path?)? = null,
) : ServerToolSettingsPage(listOf("Languages", "Rust"), TEXTS, settings, installer, updates, dialogs) {
    @Autowired
    constructor(
        settings: RustSettings,
        cargo: CargoSettings,
        installer: RustAnalyzerInstaller,
        updates: RustAnalyzerUpdates,
    ) : this(settings, cargo, installer, updates, null)

    internal val extraModel = RustSettingsPageModel(settings, cargo, chooseCargo ?: ::chooseCargoFile)

    override fun extraContent(): Node {
        extraModel.load()
        val cargoField =
            TextField().apply {
                id = "rust-cargo-path"
                promptText = "Found automatically"
                textProperty().bindBidirectional(extraModel.cargoPath)
            }
        val browse =
            Button("Browse…").apply {
                id = "rust-cargo-browse"
                setOnAction { extraModel.browse() }
            }
        // subscribe calls the listener at once, which sets the hint of the loaded path.
        val cargoHint = caption("")
        extraModel.cargoPath.subscribe { _ -> cargoHint.text = extraModel.cargoHint() }
        val check =
            ComboBox<RustCheckCommand>().apply {
                id = "rust-check-command"
                items.setAll(RustCheckCommand.entries)
                converter =
                    object : StringConverter<RustCheckCommand>() {
                        override fun toString(value: RustCheckCommand?) =
                            value?.let(RustSettingsPageModel::label).orEmpty()

                        override fun fromString(text: String?): RustCheckCommand? = null
                    }
                valueProperty().bindBidirectional(extraModel.checkCommand)
            }
        HBox.setHgrow(cargoField, Priority.ALWAYS)
        return VBox(
            10.0,
            heading("Cargo"),
            HBox(8.0, cargoField, browse),
            cargoHint,
            heading("Check on save"),
            HBox(8.0, check),
            caption(RustSettingsPageModel.CHECK_HINT),
        )
    }

    override fun loadExtra() = extraModel.load()

    override fun applyExtra() = extraModel.apply()

    private fun heading(text: String) = Label(text).apply { styleClass += "label-heading" }

    private fun caption(text: String) =
        Label(text).apply {
            styleClass += "preview-caption"
            isWrapText = true
        }

    /** The real chooser for cargo, owned by the window of the page. */
    private fun chooseCargoFile(current: String): Path? {
        val chooser = FileChooser().apply { title = "cargo Executable" }
        val folder = current.takeIf { it.isNotBlank() }?.let { File(it).parentFile }
        if (folder != null && folder.isDirectory) chooser.initialDirectory = folder
        return chooser.showOpenDialog(node.scene?.window)?.toPath()
    }
}
