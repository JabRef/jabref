# Driving JabRef on macOS

Run [`jabref-macos-ui.swift`](jabref-macos-ui.swift) from a logged-in macOS desktop session with Swift installed. Grant the terminal or launcher Accessibility access in **System Settings → Privacy & Security → Accessibility**.

Start JabRef from the build you want to test. Find its PID with `jps -l` or Activity Monitor and use a disposable BibTeX library for changes.

```sh
swift scripts/jabref-macos-ui.swift --help
jabref_pid=12345 # Replace with the PID of the JabRef instance under test.
swift scripts/jabref-macos-ui.swift "$jabref_pid" dump
```

The dump lists the dot-separated paths of windows and controls. Pass a path from the latest dump to `click`, `double`, `press`, or `point`. Use `focus` to check the focused control before sending `key`, `type`, or `paste`. The `paste` command temporarily uses the system clipboard and restores its previous contents if they have not changed during the paste.

For repeated calls, compile the helper once and use the same commands with the resulting executable.

```sh
swiftc scripts/jabref-macos-ui.swift -o /tmp/jabref-ui
/tmp/jabref-ui "$jabref_pid" dump 6
```

After an action opens a dialog or rearranges controls, dump the tree again before reusing a path. When testing autosave or external changes, verify the state in JabRef and the contents of the fixture on disk.

## JSON output

Put `--json` before the PID. `dump` returns an array of window trees with element paths, roles, and available text or scalar values. `focus` returns an element or `null`. `point` returns screen coordinates and dimensions. Errors go to stderr with a nonzero exit status.

```sh
/tmp/jabref-ui --json "$jabref_pid" dump 6
/tmp/jabref-ui --json "$jabref_pid" focus
```

## GemsFX notifications

The `notifications` command always returns JSON. It lists visible cards with their title, summary, time, title path, dismiss path, and visible actions. An empty array indicates that the helper found no visible notification cards.

```sh
/tmp/jabref-ui "$jabref_pid" notifications
```

To reveal actions in a collapsed notification group, `click` the card's `path` once and run `notifications` again. Use `press` with a returned action path, such as the path for **Delete copy**. Refresh the list after expanding a group or running an action because paths can move. Clicking a card that's already expanded can dismiss it or run its default action.

## Right-click helper

The main helper does not support right-click. Use [`jabref-rightclick.swift`](jabref-rightclick.swift) to open context menus at screen coordinates obtained from `point`. The helper activates the target application before posting the click, so the event lands in the correct app:

```sh
swiftc scripts/jabref-rightclick.swift -o /tmp/jabref-rightclick
COORDS=$(/tmp/jabref-ui "$jabref_pid" point 0.2.8.20)
X=$(echo "$COORDS" | sed -E 's/^\(([0-9.]+),.*/\1/')
Y=$(echo "$COORDS" | sed -E 's/^\([0-9.]+, ([0-9.]+)\).*/\1/')
/tmp/jabref-rightclick "$jabref_pid" "$X" "$Y"
```

## Accessibility element inspector

Use [`jabref-ax-at.swift`](jabref-ax-at.swift) to inspect the accessibility element at screen coordinates and dump its hierarchy:

```sh
swiftc scripts/jabref-ax-at.swift -o /tmp/jabref-ax-at
/tmp/jabref-ax-at 240.75 312.85
```
