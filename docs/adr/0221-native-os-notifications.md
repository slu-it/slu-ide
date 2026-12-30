# 0221. Thoreau's own OS notifications: UNUserNotificationCenter on macOS, notify-send on Linux

- Status: accepted; amends [0220](0220-thoreau-mcp.md)
- Date: 2026-12-30

## Context
Thoreau MCP's `notify` ([ADR 0220](0220-thoreau-mcp.md)) sends an OS notification when the window is not focused. On
macOS it ran `osascript -e 'display notification …'`, so macOS showed the notification as Script Editor's, with
Script Editor's icon, and a click opened Script Editor. The user asked for Thoreau to be the application that
notifies, and for a click that leads back to the session. Only the process that posts a notification owns it: macOS
gives it the posting app's name and icon and sends the click back to that app.

## Decision
- A foundation module `os-notifications` (package `dev.sluide.osnotifications`) holds the singleton `OsNotifications`
  with `send(title, message, onClick)`: any thread, returns at once; `onClick` runs at most once, on any thread, when
  the user clicks. It holds no window state, only the clicks windows hand in; Spring closes it at app exit. A backend
  per system behind `NotificationBackend`, chosen from `os.name`: macOS `MacNotificationCenter`, Linux
  `NotifySendBackend`, none elsewhere. `WindowMcp` gets the singleton's `send` from `MainWindow`.
- **macOS:** the Thoreau process posts through `UNUserNotificationCenter` itself, over JNA (already a dependency for the
  Keychain, [ADR 0122](0122-saved-secrets.md)); no new library and no `osascript` any more.
  - Only from a real app bundle: `[NSBundle mainBundle]` has a path ending in `.app` and a bundle identifier
    (`Thoreau.app`, bundle id `dev.sluide.ide`, [ADR 0011](0011-native-app-packaging.md); its launcher runs the JVM
    in-process). Without one, `[UNUserNotificationCenter currentNotificationCenter]` raises an Objective-C exception
    that ends the process, so it is never called: the plain jar and the Gradle test JVM get no OS notification, logged
    once. Some JDKs' `java` carries a bundle identifier of its own; its folder is no app, so both are checked.
  - Set up lazily at the first send, on a `NamedThreads` thread, never on the FX thread: the center and a delegate.
  - Permission: each send asks with `requestAuthorizationWithOptions:completionHandler:`, alerts only (no sound, no
    badge). macOS asks the user the first time and afterwards only reports the stored answer, so allowing it later in
    System Settings → Notifications → Thoreau takes effect at the next notification. Sends wait in a queue (the latest
    100, in case macOS never answers) until the answer: granted posts them all; **refused** (an error: macOS did not
    let Thoreau ask) drops them. Not granted without an error is read again from the stored permission
    (`getNotificationSettingsWithCompletionHandler:`, `authorizationStatus`): **denied** drops them, allowed posts
    them, and not determined keeps them, as a second request may be answered so while the first prompt is still open
    (two sessions notify before the user decides), and the first request's answer follows. Denied and refused are
    logged once each, naming which, never with the texts. A post that fails is logged by its exception class and the
    others are still posted.
  - Posting: `UNMutableNotificationContent` (title, body, no sound) in a `UNNotificationRequest` with a UUID identifier
    and no trigger, added without a completion handler.
  - The delegate is a class made at runtime from `NSObject` (`objc_allocateClassPair`, `class_addMethod`, the
    `UNUserNotificationCenterDelegate` protocol when the runtime has it), once per process.
    `willPresentNotification` answers banner | list, so a notification shows while Thoreau is the active app too (the
    window that got the notify is not focused, another Thoreau window is). `didReceiveNotificationResponse` runs the
    click of the request's identifier and drops it, then calls the completion handler. The clicks of the latest 100
    notifications are kept, the oldest dropped. A click that throws is logged by its exception class; nothing thrown
    crosses into native code.
  - Interop rules: `objc_msgSend` is called with a fixed prototype per call (JNA's `Function` with an argument array),
    never variadically, as arm64 passes variadic arguments differently. Texts go in through `stringWithUTF8String:`
    as UTF-8 bytes and come out through `UTF8String`. Native calls on our threads run in an autorelease pool.
  - Blocks: the authorization and the settings answers are global block literals (isa `_NSConcreteGlobalBlock`, flags
    `BLOCK_IS_GLOBAL`, invoke a JNA callback, descriptor {0, 32}); `_Block_copy` returns such a block as it is, so
    the blocks and their callbacks stay referenced for the app's life, one block per kind that routes to the backend,
    not one per call. Blocks macOS hands in (the delegate's completion handlers) are called through their invoke
    pointer (offset 16) with the block as first argument. The delegate class, its instance and its callbacks stay
    referenced too.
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
- The Objective-C side is tested on CI's macOS job only (`UserNotificationsTest`: NSString round trip, a block called
  by Foundation, a block's class and copy, the delegate's `willPresent` and `didReceive` without a notification, the
  authorization and settings blocks, no center without a bundle); the block layout, the queue, the logs and the clicks
  are tested on every system. What needs the app bundle and the permission (the set-up past the bundle check, asking,
  reading the settings, posting, the prompt, the icon and the click) is checked by hand in `Thoreau.app`
  (`docs/todos/human-todos.md`).
