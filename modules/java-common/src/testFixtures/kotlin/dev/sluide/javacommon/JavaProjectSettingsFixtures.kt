package dev.sluide.javacommon

import dev.sluide.projectdata.ProjectDataStore

/** The project settings over [store], telling its listeners on the calling thread instead of the FX thread. */
fun testJavaProjectSettings(store: ProjectDataStore): JavaProjectSettings = JavaProjectSettings(store) { it.run() }
