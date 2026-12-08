rootProject.name = "slu-ide"

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
        // JediTerm is only published to JetBrains' repository (ADR 0007); nothing else is taken from there.
        exclusiveContent {
            forRepository {
                maven("https://packages.jetbrains.team/maven/p/ij/intellij-dependencies")
            }
            filter { includeGroup("org.jetbrains.jediterm") }
        }
    }
}

// Editor modules are nested: include("modules:editors:<leaf>") for the folder modules/editors/<leaf> (ADR 0203). The
// parent project :modules:editors needs no build file of its own.
include("modules:file-explorer")
include("modules:file-icons")
include("modules:editors:editor-core")
include("modules:editors:editor-area")
include("modules:editors:editor-intelligence")
include("modules:editors:editor-preview")
include("modules:editors:mermaid-rendering")
include("modules:editors:mermaid-editor")
include("modules:editors:github-actions-editor")
include("modules:editors:bicep-editor")
include("modules:editors:markdown-editor")
include("modules:editors:json-yaml-editor")
include("modules:editors:pem-editor")
include("modules:editors:table-editor")
include("modules:editors:xml-editor")
include("modules:editors:kql-editor")
include("modules:editors:hcl-editor")
include("modules:editors:graphql-editor")
include("modules:editors:toml-editor")
include("modules:editors:image-editor")
include("modules:editors:html-editor")
include("modules:editors:python-editor")
include("modules:editors:typescript-editor")
include("modules:editors:notebook-editor")
include("modules:editors:simple-editors")
include("modules:file-watcher")
include("modules:login-shell")
include("modules:terminal")
include("modules:settings")
include("modules:docker-sandbox")
include("modules:git")
include("modules:text-editing")
include("modules:http-client")
include("modules:projects")
include("modules:project-trust")
include("modules:project-data")
include("modules:git-log")
include("modules:background-tasks")
include("modules:child-processes")
include("modules:scratches")
include("modules:github-actions")
include("modules:command-runs")
include("modules:gradle")
include("modules:shell-scripts")
include("modules:todos")
include("modules:coloring")
include("modules:codecs")
include("modules:barcodes")
include("modules:image-limits")
include("modules:clipboard-images")
include("modules:text-types")
include("modules:test-support")
include("modules:converting")
include("modules:docker")
include("modules:databases")
include("modules:media")
include("modules:secrets")
include("modules:encrypted-files")
include("modules:local-models")
include("modules:speech")
include("modules:games:game-core")
include("modules:games:game-blockbreaker")
include("modules:games:game-doubles")
include("modules:games:game-minesweeper")
include("modules:games:game-minigolf")
include("modules:games:game-orbitguard")
include("modules:games:game-pipepuzzle")
include("modules:games:game-solitaire")
include("modules:games:game-sudoku")
include("modules:games:game-wordguess")
include("modules:translation")
include("modules:diagnostics")
include("modules:resource-monitor")
include("modules:language-servers")
include("modules:server-tools")
include("modules:library-code")
include("modules:ebooks")
include("modules:pdf")
include("modules:java-common")
include("modules:editors:java-editor")
include("modules:jshell")
include("modules:code-review")
include("modules:find-in-files")
include("modules:editors:plantuml-editor")
include("modules:json-yaml")
include("modules:json-schema")
include("ide")
// Build tools that are not capability modules (docs/architecture.md, "Build tools").
include("tools:pitest-kotlin")
