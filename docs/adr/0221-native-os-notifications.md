# 0221. Thoreau's own OS notifications: UNUserNotificationCenter on macOS, notify-send on Linux

- Status: accepted; amends [0220](0220-thoreau-mcp.md). Amended 2026-12-30: native library instead of JNA callbacks
- Date: 2026-12-30

## Context
Thoreau MCP's `notify` ([ADR 0220](0220-thoreau-mcp.md)) sends an OS notification when the window is not focused. On
macOS it ran `osascript -e 'display notification …'`, so macOS showed the notification as Script Editor's, with
Script Editor's icon, and a click opened Script Editor. The user asked for Thoreau to be the application that
notifies, and for a click that leads back to the session. Only the process that posts a notification owns it: macOS
gives it the posting app's name and icon and sends the click back to that app.

The first macOS backend called the Objective-C runtime through JNA, with JNA callbacks as blocks and delegate methods.
`Thoreau.app` crashed right after the user allowed notifications at the first prompt (`SIGABRT` from the JVM's
`JFR Sampler Thread`): macOS called the authorization block on a GCD thread
(`com.apple.usernotifications.UNUserNotificationServiceConnection.call-out`), JNA attached that thread to the JVM to
run the callback, and JFR (always on: the `diagnostics` module's ring buffer) suspends Java threads with
`pthread_kill`, which fails on GCD workqueue threads ("not created by pthread_create"); HotSpot then aborts. Every
callback from macOS (the authorization and settings answers, `willPresent`, `didReceive`) carried that risk. An
Objective-C exception raised inside an `objc_msgSend` that JNA made unwound into the JVM and ended the process too.
Neither can be caught in Kotlin.

## Decision
- A foundation module `os-notifications` (package `dev.sluide.osnotifications`) holds the singleton `OsNotifications`
  with `send(title, message, onClick)`: any thread, returns at once; `onClick` runs at most once, on any thread, when
  the user clicks. It holds no window state, only the clicks windows hand in; Spring closes it at app exit. A backend
  per system behind `NotificationBackend`, chosen from `os.name`: macOS `MacNotificationCenter`, Linux
  `NotifySendBackend`, none elsewhere. `WindowMcp` gets the singleton's `send` from `MainWindow`.
- **macOS:** the Thoreau process posts through `UNUserNotificationCenter` itself, through a small native library of
  its own (`libsluidenotifications.dylib`); no `osascript` any more. **No Java code ever runs on a thread macOS owns.**
  - The library: `modules/os-notifications/src/main/objc/notifications.m` (Objective-C, ARC) holds every call into
    `UNUserNotificationCenter` and every block and delegate method macOS calls, with a real delegate class
    (`SluideNotificationDelegate`), one instance for the process. The module's build compiles it with `clang` on macOS
    only (task `compileNotificationsLibrary`: macOS 12.0 deployment target, the build machine's architecture only, as
    the fat jar's other natives; the linker signs it ad hoc, which is all the ad-hoc signed app needs) into the class
    path folder `darwin-aarch64/` or `darwin-x86-64/`. JNA (already a dependency for the Keychain,
    [ADR 0122](0122-saved-secrets.md)) loads it from there at the first send (`NotificationsLibrary`, texts as UTF-8),
    extracting it as it does its own `jnidispatch`. Linux and Windows builds have no library: loading fails, and the
    backend logs "No OS notifications: …" once.
  - The events: the blocks and delegate methods macOS calls on its GCD threads only put an event (answered with
    granted and the error's domain and code, settings with the authorization status, clicked with the request's
    identifier) into a native queue (a ring of 128 under a lock; a full queue drops the new event) and signal a
    semaphore. The thread "OS notification events" (`EventPump` on a `NamedThreads` daemon platform thread,
    [ADR 0060](0060-logging-conventions.md), started by the first successful set-up) waits in `sluideNextEvent` for
    the next one and hands it to the backend, in order. No JNA callback exists.
  - Exception guards: every exported function that messages Objective-C, and every block and delegate method, runs in
    an autorelease pool inside `@try`/`@catch` (`NSException *` and `id`); a caught exception is the return code
    `EXCEPTION`, which the Kotlin side turns into an exception naming the call (never the texts). The delegate calls
    its completion handlers exactly once, also when reading the response fails.
  - Only from a real app bundle: `[NSBundle mainBundle]` has a path ending in `.app` and a bundle identifier
    (`Thoreau.app`, bundle id `dev.sluide.ide`, [ADR 0011](0011-native-app-packaging.md); its launcher runs the JVM
    in-process). Without one, `[UNUserNotificationCenter currentNotificationCenter]` raises, so the library's set-up
    checks the bundle first and answers `NO_BUNDLE` without asking for the center: the plain jar and the Gradle test JVM
    get no OS notification, logged once. Some JDKs' `java` carries a bundle identifier of its own; its folder is no
    app, so both are checked.
  - Set up lazily at the first send, on a `NamedThreads` thread, never on the FX thread: the center and the delegate,
    once per process.
  - Permission: each send asks with `requestAuthorizationWithOptions:completionHandler:`, alerts only (no sound, no
    badge). macOS asks the user the first time and afterwards only reports the stored answer, so allowing it later in
    System Settings → Notifications → Thoreau takes effect at the next notification. Sends wait in a queue (the latest
    100, in case macOS never answers) until the answer: granted posts them all; **refused** (an error: macOS did not
    let Thoreau ask) drops them. Not granted without an error is read again from the stored permission
    (`getNotificationSettingsWithCompletionHandler:`, `authorizationStatus`): **denied** drops them, allowed posts
    them, and not determined keeps them, as a second request may be answered so while the first prompt is still open
    (two sessions notify before the user decides), and the first request's answer follows. Denied and refused are
    logged once each, naming which, never with the texts. A post, a request or a settings read that fails is logged
    by its exception class, and later sends, posts and answers go on.
  - Posting: `UNMutableNotificationContent` (title, body, no sound) in a `UNNotificationRequest` with a UUID identifier
    and no trigger, added without a completion handler.
  - `willPresentNotification` answers banner | list, so a notification shows while Thoreau is the active app too (the
    window that got the notify is not focused, another Thoreau window is). `didReceiveNotificationResponse` queues the
    click of the request's identifier and calls the completion handler; the backend runs the click and drops it. The
    clicks of the latest 100 notifications are kept, the oldest dropped. A click that throws is logged by its
    exception class; so is any event whose delivery throws, and the event thread goes on.
  - Test entry points (`sluideTest…`, exported for `UserNotificationsTest` only): they call the real blocks and the
    delegate from a GCD worker thread (`dispatch_async`, not `dispatch_sync`, which may run the block on the calling
    thread) and report that it was another thread, hand `didReceive` a response that raises when read, check the
    bundle rule for a given path and identifier, and raise an `NSException` inside the functions' guard.
- **Linux:** `notify-send`, run with argument lists off the calling thread, the texts escaped as in
  [ADR 0220](0220-thoreau-mcp.md). The behavior was measured with libnotify 0.8.6 and dunst 1.12.2; the recordings are
  in `modules/os-notifications/src/test/resources/notify-send/`.
  - Once per backend, at the first send, `notify-send --version`; its last word is the version (old builds print their
    full path first). From 0.7.10 on the command is
    `notify-send --app-name=Thoreau --action=default=Show --wait -- <title> <body>`. An older or unreadable version gets
    the plain command without a click, as an old `notify-send` rejects `--action` and shows nothing.
  - The click: the process runs until the notification is gone, and only `default` as the first line of its stdout is
    a click. A close and an expiry print nothing and exit with 0; a server without actions exits with 1. Each process
    is waited for on a virtual thread of its own.
  - No `-t`: it would bound the wait, but lose the clicks on a notification that the server keeps longer.
  - The wait can last forever (no notification service, no session bus, the server killed, a server without actions
    that never closes), so a waiting process is killed after 1 h, the oldest is killed when a sixth starts, and all are
    killed at app exit. Killing leaves the notification on screen, and a later click reaches nobody: only `SIGINT`
    would close it, and Java's `Process` API cannot send it. A process that has ended is never killed for a newer
    one, as the JDK closes its stdout on destroy even then, which would lose a click it printed.
  - The version probe and the plain command are killed after 5 s. A `notify-send` that cannot be started is logged
    once. A click that throws is logged by its exception class; the texts are never logged.
- **The click in the window** (`WindowMcp`): the window that got the notify is de-iconified, raised and focused, and
  the calling session's tab is selected if it is still open (as the notice row's Show); a closed tab leaves only the
  window, a closed window nothing. The click is queued with `Platform.runLater`, not the waiting `FxHop`, as on macOS
  it may arrive on the AppKit main thread, which is the FX thread there. It holds the window and the tab weakly, since
  the backends keep clicks long after a window may have closed (macOS the latest 100, Linux up to 1 h), and a flag set
  when the window closes makes a click still queued do nothing.
- Elsewhere nothing is shown, as before.

## Consequences
- Unverified risk: macOS may refuse notifications to the ad-hoc signed app ([ADR 0011](0011-native-app-packaging.md));
  then there is no OS notification, and the log says it was refused with the error's domain and code. The notice row
  and the tab's dot are unaffected either way.
- On Linux the click is the server's default action: dunst runs it on a middle click (`mouse_middle_click`) or
  `dunstctl action`, while its left click only closes the notification.
- Running from the jar (`./gradlew :ide:bootRun`, `java -jar`) shows no OS notification on macOS.
- Building on macOS needs the Xcode Command Line Tools' `clang` (`xcode-select --install`); a missing `clang` fails the
  build there. Linux and Windows builds carry no library, so a fat jar built there shows no OS notification on macOS.
- The native side is tested on CI's macOS job only (`UserNotificationsTest` against the real library: no bundle answers
  `NO_BUNDLE` and the bundle rule's cases, nothing is asked or posted before a set-up, the authorization and settings
  blocks called on a GCD thread arrive as events, in order, a full queue drops the newest, a long text is cut at a
  character boundary, `willPresent` answers banner | list, `didReceive` with a nil response or one that raises
  completes once and queues nothing, a raised exception becomes the `EXCEPTION` code); the event layout and decoding,
  the return codes, the event thread, the backend's queue, the logs and the clicks are tested on every system. What
  needs the app bundle and the permission (the set-up past the bundle check, asking, reading the settings, posting,
  the prompt, the icon and the click) is checked by hand in `Thoreau.app` (`docs/todos/human-todos.md`).
