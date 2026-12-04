package dev.sluide.gitlog

/** A [GitLogAskClaude] that records what it is asked to explain. */
internal class FakeAskClaude(
    var available: Boolean = true,
    var problem: String? = null,
) : GitLogAskClaude {
    val explained = mutableListOf<CommitExplainRequest>()

    override fun available() = available

    override fun problem(request: CommitExplainRequest) = problem

    override fun explain(request: CommitExplainRequest) {
        explained += request
    }
}
