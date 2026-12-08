# 0208. Game modules per game

- Status: accepted; amends [0131](0131-games-menu-minesweeper.md) (the `games` module) and
  [0185](0185-mutation-testing-with-pitest.md) (a move exception, as [0203](0203-editor-modules-per-file-type.md) made)
- Date: 2026-12-08

## Context
All nine games share the module `games` (about 18,100 lines of code, 1,301 tests, 241 of them UI tests). A new
game or a change to one game reruns every game's tests, and a mutation run's UI stage covers the whole module. `ide`
names every game twice: nine constructor parameters in `MainWindow` (at 599 lines) and in `WindowTools`, which
builds one menu entry per game. The editors had the same problem and were split per file type
([ADR 0203](0203-editor-modules-per-file-type.md)).

## Decision
**Layout.** Game modules are nested Gradle projects `:modules:games:<leaf>` in `modules/games/<leaf>/`, included as
`include("modules:games:<leaf>")`. Leaves: `game-core` (what the games share) and one `game-<name>` per game
(`game-blockbreaker`, `game-doubles`, `game-minesweeper`, `game-minigolf`, `game-orbitguard`, `game-pipepuzzle`,
`game-solitaire`, `game-sudoku`, `game-wordguess`). The `game-` prefix keeps the leaves unique across the repository:
the Boot fat jar names jars by project name. The parent `:modules:games` has no build file.

**Packages stay.** A game keeps `dev.sluide.games.<name>` with its subpackages; `game-core` holds
`dev.sluide.games.common` (+ `.ui`) and the `Game` extension point in `dev.sluide.games`. Each game's window bean
(`Sudoku`, `Solitaire`, …) moves from `dev.sluide.games` into its game's package. Resources keep
`/dev/sluide/games/<name>/…`. Shared test helpers are `testFixtures` of `game-core`.

**Dependency rules.** A game module depends on `game-core`, the editors base (`editor-area`, `editor-core`) and
foundation modules, never on another game module. `game-core` depends on no game. `ide` wires everything.
`HINT_PENALTY_MILLIS`, which Pipe Puzzle took from Sudoku, moves to `game-core`.

**The `Game` extension point** (`game-core`, `dev.sluide.games`):
```kotlin
interface Game {                 // a window-scoped Spring bean per game
    val title: String            // the Games menu item and the tab title
    fun createTab(): EditorTab   // a new tab on the window's game, which outlives the tab
    fun logo(): Node             // a new 16 by 16 logo for the menu item and the tab header
    var showTab: () -> Unit      // set by ide: opens or selects the game's tab
}
```
`WindowTools` takes `List<Game>`; `gamesToolsMenu` (`ide`, `GamesToolsMenu.kt`) builds the Games menu from it,
sorted by title, and sets each `showTab`. Adding a game needs its module, an `include` in `settings.gradle.kts` and a
dependency in `ide/build.gradle.kts`, but no production code in `ide`; the window-type lists of the `ide` wiring tests
and the fixture's game list name it too.

**Process.** The split moves code. A moved file whose diff (`git diff -M`) changes only `package` or `import` lines
or a visibility modifier gets verify and review but no mutation run. Any other changed line in a production file
gets a change-mode mutation run (UI stage with the game's UI tests). The `Game` extension point gets the full process.

## Consequences
- A change to one game runs only that game's tests and mutation stages; `game-core` changes still run every game.
- New games follow the layout above; a game that needs code of another game moves that code to `game-core` first.
- `MainWindow` loses nine constructor parameters.
