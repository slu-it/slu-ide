---
paths:
  - "modules/**/src/main/**/*.kt"
  - "ide/src/main/**/*.kt"
---

# Native interop (JNA)

- No JNA `Callback` that a foreign library may call on a thread of its own, above all a GCD dispatch-queue thread on
  macOS (completion handlers, delegate methods, `dispatch_async`): JNA attaches that thread to the JVM, and JFR, which
  Thoreau always runs ([ADR 0127](../../docs/adr/0127-in-process-diagnostics.md)), aborts the whole JVM when
  `pthread_kill` cannot suspend it. Such callbacks go into a small native library that queues the event, and a Java
  thread of ours waits for it ([ADR 0221](../../docs/adr/0221-native-os-notifications.md), the crash of 2026-12-30).
- An Objective-C exception raised inside a call JNA made ends the process; Kotlin cannot catch it. Calls that may
  raise go through native code that catches it (`@try/@catch`) and returns a code.
