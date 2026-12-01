package dev.sluide.editors.simple.languages

import dev.sluide.editors.core.code.CodeFileViewer
import dev.sluide.editors.core.highlight.RSyntaxHighlighter
import dev.sluide.textediting.CommentSyntax
import org.springframework.stereotype.Component

/** Shows OpenSSH configuration (`sshd_config`, `ssh_config`) with options and `Host`/`Match` blocks highlighted. */
@Component
class SshConfigFileViewer :
    CodeFileViewer(
        emptySet(),
        RSyntaxHighlighter.sshConfig,
        CommentSyntax.HASH,
        names = setOf("sshd_config", "ssh_config"),
    )
