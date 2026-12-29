package dev.sluide.mcp.tools

/** The server's `instructions` for the agents (ADR 0220); at most 4096 characters. */
val THOREAU_MCP_INSTRUCTIONS: String =
    """
    You are working in a project that the user has open in their IDE, Thoreau. These tools act on that IDE:

    - open_file shows the user a place in the code. Use it to point at an answer, a change or a problem instead of
      only naming the file and line.
    - create_scratch hands over longer generated text the user may want to keep, such as a draft, a script or a
      report, instead of a long paste into the chat.
    - notify tells the user something. Use it once when a long task is done or when you need their input.

    Use them where they help the user; do not repeat calls or open files the user has no reason to see. Paths must
    be inside the project. Lines and columns are 1-based.
    """.trimIndent()
