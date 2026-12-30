plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-library`
}

// Thoreau's own OS notifications (ADR 0221): a foundation module without JavaFX.
dependencies {
    // OsNotifications is a singleton found by component scan.
    implementation(libs.spring.context)
    // The macOS backend loads its native library (below) through JNA (ADR 0221); the same version pty4j brings.
    implementation(libs.jna)

    // The notifications are set up and posted on a logged NamedThreads thread (ADR 0060).
    implementation(project(":modules:background-tasks"))

    // LogCapture for the warnings, which never carry a notification's texts.
    testImplementation(project(":modules:test-support"))
}

// The macOS backend's native library (ADR 0221), built with the Xcode Command Line Tools' clang on macOS only, for the
// build machine's architecture (as the fat jar's other natives). It lands where JNA looks for it on the class path:
// darwin-aarch64/ or darwin-x86-64/ (JNA's Platform.RESOURCE_PREFIX). Other systems build no library; the backend then
// logs that there are no OS notifications.
val compileNotificationsLibrary =
    tasks.register<Exec>("compileNotificationsLibrary") {
        description = "Compiles the macOS notifications library (libsluidenotifications.dylib) with clang."
        val mac = providers.systemProperty("os.name").get().startsWith("Mac")
        val arm = providers.systemProperty("os.arch").get() in setOf("aarch64", "arm64")
        val source = layout.projectDirectory.file("src/main/objc/notifications.m")
        val outputDir = layout.buildDirectory.dir("native")
        val resourcePrefix = if (arm) "darwin-aarch64" else "darwin-x86-64"
        val library = outputDir.map { it.file("$resourcePrefix/libsluidenotifications.dylib") }
        val flags =
            listOf(
                "-dynamiclib",
                "-fobjc-arc",
                "-O2",
                "-Wall",
                "-mmacosx-version-min=12.0",
                "-arch",
                if (arm) "arm64" else "x86_64",
                "-framework",
                "Foundation",
                "-framework",
                "UserNotifications",
                "-install_name",
                "@rpath/libsluidenotifications.dylib",
            )
        onlyIf("running on macOS") { mac }
        inputs.file(source)
        inputs.property("flags", flags)
        // Not in the build cache: the version of clang and the SDK is no input, and a library of an older Xcode must not
        // come back from it.
        outputs.dir(outputDir)
        executable("clang")
        argumentProviders.add { flags + listOf("-o", library.get().asFile.path, source.asFile.path) }
        doFirst {
            outputDir.get().asFile.deleteRecursively()
            outputDir
                .get()
                .dir(resourcePrefix)
                .asFile
                .mkdirs()
        }
    }

sourceSets.main { resources.srcDir(compileNotificationsLibrary) }
