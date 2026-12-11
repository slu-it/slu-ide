package dev.sluide.ide

import dev.sluide.editors.core.SharedStatusLineChoices
import dev.sluide.editors.core.StatusLineChoices
import dev.sluide.projectdata.ProjectDataStore
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * The one [StatusLineChoices] of all windows (ADR 0213): a singleton, so that hiding a metric in one window hides it in
 * all of them. It lives here and not in editor-core, whose beans the viewer scan finds.
 */
@Configuration(proxyBeanMethods = false)
class StatusLineConfiguration {
    @Bean
    fun statusLineChoices(projectData: ProjectDataStore): StatusLineChoices = SharedStatusLineChoices(projectData)
}
