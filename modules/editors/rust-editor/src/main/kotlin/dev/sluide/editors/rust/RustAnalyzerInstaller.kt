package dev.sluide.editors.rust

import dev.sluide.localmodels.ToolInstaller
import dev.sluide.servertools.ServerTool
import dev.sluide.servertools.ServerToolInstaller
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component

/**
 * rust-analyzer for Rust code intelligence (ADR 0159): Thoreau's download under `~/.sluide/tools/rust-analyzer` (the
 * pinned version on install, a newer one on update, the previous one kept for rollback), or the executable the user
 * set in [RustSettings], which wins while it is set; it runs without arguments.
 */
@Component
class RustAnalyzerInstaller internal constructor(
    settings: RustSettings,
    tool: ServerTool,
    tools: ToolInstaller = ToolInstaller(tool.root, tool.smokeTest()::check, tool::taskName),
) : ServerToolInstaller(tool, settings, tools) {
    @Autowired
    constructor(settings: RustSettings) : this(settings, RustAnalyzerTool.tool())
}
