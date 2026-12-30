# notify-send recordings

Tools: notify-send / libnotify 0.8.6 (Debian trixie 0.8.6-1+deb13u0+dhi0), dunst 1.12.2 with its stock `/etc/xdg/dunst/dunstrc`, Xvfb, private D-Bus session bus without service files, Linux arm64.
Made with `python3 -I harness.py` (old-0.7.9: `oldrun.py`; capability-less and odd servers: `fakeserver.py`). `version*.json` were recorded later with a small script of their own (libnotify-bin 0.8.6-1+deb13u0+dhi0).
Each JSON holds argv, stdout, stderr, exit (128+n = signal n), times in seconds since the first start, and the harness' actions.
`${SCRATCH}` replaces the spike folder.

## Recordings and fake contracts

'alive' = still running when the harness killed it (the 137 is the harness' SIGKILL, not the tool's). Times are since start of the process.

| file | what was done | stdout | stderr | exit | ends |
|---|---|---|---|---|---|
| actions-invoked-never-closed.json | fake server that sends ActionInvoked only  | 'default\n' | empty | 0 | 1.01 s |
| clicked-dunstctl.json | `dunstctl action 0`  | 'default\n' | empty | 0 | 0.71 s |
| clicked-middle.json | mouse middle click (dunst default mouse_middle_click = do_action, close_current)  | 'default\n' | empty | 0 | 0.92 s |
| close-all.json | `dunstctl close-all`  | empty | empty | 0 | 0.71 s |
| closed.json | `dunstctl close`  | empty | empty | 0 | 0.71 s |
| expired-default.json | nothing; dunst's 10 s timeout elapses  | empty | empty | 0 | 10.03 s |
| expired-t2000.json | nothing; `-t 2000` elapses  | empty | 'Wait timeout expired\n' | 0 | 2.02 s |
| expired-then-history-click.json | expiry, then `history-pop` and `action 0`  | empty | 'Wait timeout expired\n' | 0 | 2.02 s |
| history-pop-click.json | close, then `history-pop` and `action 0`  | empty | empty | 0 | 0.71 s |
| hostile-body.json | body `<b>x</b> & \074 -e` escaped as Thoreau does, then `dunstctl close`  | empty | empty | 0 | 0.75 s |
| ignores-expiry-t2000.json | fake server that ignores expire_timeout, `-t 2000`  | empty | 'Wait timeout expired\n' | 0 | 2.02 s |
| left-click.json | mouse left click (close_current)  | empty | empty | 0 | 0.93 s |
| no-server-nowait-action.json | same, no `--wait`  | empty | '\n(notify-send:7887): libnotify-WARNING **: 12:07:17.481: Failed to connect to proxy\nAction...' | 1 | 0.01 s |
| no-server-plain.json | same, today's command  | empty | 'GDBus.Error:org.freedesktop.DBus.Error.ServiceUnknown: The name org.freedesktop.Notificati...' | 1 | 0.00 s |
| no-server-t2000.json | same, `-t 2000`  | empty | '\n(notify-send:7879): libnotify-WARNING **: 12:07:14.653: Failed to connect to proxy\nAction...' | 1 | 2.02 s |
| no-server.json | session bus without a notification service  | empty | '\n(notify-send:6505): libnotify-WARNING **: 12:03:52.596: Failed to connect to proxy\nAction...' | none | alive after 40.71 s |
| no-session-bus.json | DBUS_SESSION_BUS_ADDRESS points at no socket  | empty | '\n(notify-send:6769): libnotify-WARNING **: 12:04:58.532: Failed to connect to proxy\nAction...' | none | alive after 20.71 s |
| noactions-closed.json | fake server without the actions capability, closes after 1 s  | empty | 'Actions are not supported by this notifications server. Displaying non-interactively.\n' | 1 | 1.02 s |
| noactions-never-closed-t3000.json | same, `-t 3000`  | empty | 'Actions are not supported by this notifications server. Displaying non-interactively.\nWait...' | 1 | 3.01 s |
| noactions-never-closed.json | fake server without actions that never closes  | empty | 'Actions are not supported by this notifications server. Displaying non-interactively.\n' | none | alive after 8.71 s |
| noactions-nowait.json | same, no `--wait`  | empty | 'Actions are not supported by this notifications server. Displaying non-interactively.\n' | 1 | 0.01 s |
| nowait-clicked.json | no `--wait`, middle click  | 'default\n' | empty | 0 | 0.94 s |
| nowait-expired.json | no `--wait`, `-t 2000`  | empty | 'Wait timeout expired\n' | 0 | 2.01 s |
| old-0.7.9.json | notify-send.c 0.7.9 built against libnotify 0.8.6, on dunst  | '${SCRATCH}/old/notify-send 0.7.9\n' | empty | 0 | at once |
| old-0.7.9.json | notify-send.c 0.7.9 built against libnotify 0.8.6, on dunst --action=default=Show --wait -- T B | empty | 'Unknown option --action=default=Show\n' | 1 | at once |
| old-0.7.9.json | notify-send.c 0.7.9 built against libnotify 0.8.6, on dunst --wait -- T B | empty | 'Unknown option --wait\n' | 1 | at once |
| old-0.7.9.json | notify-send.c 0.7.9 built against libnotify 0.8.6, on dunst --action=default=Show -- T B | empty | 'Unknown option --action=default=Show\n' | 1 | at once |
| old-0.7.9.json | notify-send.c 0.7.9 built against libnotify 0.8.6, on dunst -- T B | empty | empty | 0 | at once |
| other-only-middle.json | only `other=Other`, middle click  | 'other\n' | empty | 0 | 0.93 s |
| paused.json | `dunstctl set-paused true` first, `-t 2000`  | empty | 'Wait timeout expired\n' | 0 | 2.02 s |
| plain.json | no action, no wait (today's command)  | empty | empty | 0 | 0.02 s |
| right-click.json | mouse right click (close_all)  | empty | empty | 0 | 0.92 s |
| server-killed-while-waiting.json | SIGKILL to dunst while waiting  | empty | empty | none | alive after 15.71 s |
| server-terminated-while-waiting.json | SIGTERM to dunst while waiting  | empty | empty | none | alive after 15.72 s |
| sigint.json | SIGINT to notify-send  | empty | 'Wait cancelled, closing notification\n' | 0 | 0.72 s |
| sigkill.json | SIGKILL to notify-send, then middle click  | empty | empty | 137 | 0.72 s |
| sigterm.json | SIGTERM to notify-send, then middle click  | empty | empty | 143 | 0.72 s |
| two-dunstctl0.json | two actions, `dunstctl action 0`  | 'default\n' | empty | 0 | 0.71 s |
| two-left.json | two actions, left click  | empty | empty | 0 | 0.93 s |
| two-middle.json | two actions, middle click  | 'default\n' | empty | 0 | 0.92 s |
| two-waiting.json | two processes waiting, `dunstctl action 0` first | 'default\n' | empty | 0 | 1.42 s |
| two-waiting.json | two processes waiting, `dunstctl action 0` second | empty | empty | 0 | 10.03 s |
| unknown-option.json | `--nonsense`  | empty | 'Unknown option --nonsense\n' | 1 | 0.00 s |
| unnamed-action-middle.json | `--action=Show` without a key, middle click  | '0\n' | empty | 0 | 0.93 s |
| version-no-session-bus.json | `--version`, DBUS_SESSION_BUS_ADDRESS points at no socket  | 'notify-send 0.8.6\n' | empty | 0 | at once |
| version.json | `--version` on a reachable session bus without a notification service  | 'notify-send 0.8.6\n' | empty | 0 | at once |

## What a fake must never do

- Print anything for a close, dismiss or expiry: stdout stays empty and the exit is 0, so only stdout `default\n` means a click.
- End on its own when the server dies while it waits (server-*-while-waiting): no output, no exit.
- Remove the notification when the process is terminated or killed (sigterm, sigkill); only SIGINT closes it.
- Deliver a later click to an ended process (history-pop-click, expired-then-history-click).

Committed here: this file and `recordings/`. The scripts named above and the logs stay in the spike's folder.
`NotifySendBackendTest` copies the cases it relies on and names the recording of each.
