package dev.sluide.editors.markdown.checks

import org.commonmark.node.Node

/** What [walk] does after a node. */
internal enum class Step { INTO, OVER, STOP }

/**
 * Visits the descendants of this node in document order, parents before their children, without recursion: a hostile
 * document can nest quotes or lists deeper than the stack. [visit] says whether to go [Step.INTO] the node's children,
 * skip them ([Step.OVER]) or end the walk ([Step.STOP]).
 */
internal fun Node.walk(visit: (Node) -> Step) {
    val root = this
    var node: Node? = root.firstChild
    while (node != null) {
        val step = visit(node)
        if (step == Step.STOP) return
        node = if (step == Step.INTO && node.firstChild != null) node.firstChild else nextAfter(node, root)
    }
}

/** The node after [node] and its subtree in document order within [root], none at the end. */
internal fun nextAfter(
    node: Node,
    root: Node,
): Node? {
    var up: Node? = node
    while (up != null && up !== root && up.next == null) up = up.parent
    return if (up == null || up === root) null else up.next
}
