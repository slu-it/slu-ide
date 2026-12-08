package dev.sluide.games.common.ui

/**
 * The widest "hh:mm:ss" of a timer ([dev.sluide.games.common.formatTime]), digits at their widest. The ceiling: the
 * format has no hour limit, so a timer past 99 hours is cut (a game that long is not played).
 */
internal const val WIDEST_TIME = "88:88:88"

/** The widest whole seconds of Minesweeper's timer (raw seconds): beyond 99999 s (27 hours) it is cut. */
internal const val WIDEST_SECONDS = "88888"

/** The widest mines counter: a board has at most 1491 mines and as many flags below zero as 1499. */
internal const val WIDEST_COUNTER = "-8888"

/** The widest regular score of Solitaire. */
internal const val WIDEST_SCORE = "Score: 88,888"

/** The widest regular move count of Solitaire. */
internal const val WIDEST_MOVES = "Moves: 8888"
