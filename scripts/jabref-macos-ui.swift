import AppKit
import ApplicationServices

let usage = """
Usage: swift scripts/jabref-macos-ui.swift PID COMMAND [ARGUMENT]
       swiftc scripts/jabref-macos-ui.swift -o /tmp/jabref-ui

Commands:
  dump [DEPTH]              List windows and accessibility elements (default depth: 10).
  focus                     Show the focused element.
  front                     Show the frontmost process ID.
  point PATH                Show an element's center and size.
  press PATH                Invoke the element's accessibility press action.
  click PATH                Click an element at its center.
  double PATH               Double-click an element at its center.
  key CODE [cmd|cmdshift]    Send a macOS virtual key code.
  type TEXT                 Send Unicode keystrokes to the focused control.
  paste TEXT                Paste into the focused control and restore the clipboard.

Use the dot-separated element path from dump, such as 0.1.2. Refresh the
dump after the UI changes. Select the target JabRef PID with Activity Monitor
or jps. Grant Accessibility access to the terminal or launcher running the helper.
"""

func fail(_ message: String) -> Never {
    FileHandle.standardError.write(Data((message + "\n").utf8))
    exit(1)
}

func attribute(_ element: AXUIElement, _ name: String) -> CFTypeRef? {
    var result: CFTypeRef?
    return AXUIElementCopyAttributeValue(element, name as CFString, &result) == .success ? result : nil
}

func label(_ element: AXUIElement) -> String {
    ["AXRole", "AXTitle", "AXDescription", "AXValue"].compactMap { name in
        (attribute(element, name) as? String).map { String($0.prefix(160)).replacingOccurrences(of: "\n", with: " ") }
    }.joined(separator: " | ")
}

func locate(_ path: String, in application: AXUIElement) -> AXUIElement {
    var element = application
    for (depth, component) in path.components(separatedBy: ".").enumerated() {
        let name = depth == 0 ? "AXWindows" : "AXChildren"
        guard let index = Int(component),
              let children = attribute(element, name) as? [AXUIElement],
              children.indices.contains(index) else {
            fail("Element path \(path) is invalid or stale. Run dump for the current paths.")
        }
        element = children[index]
    }
    return element
}

func dump(_ element: AXUIElement, path: String, depth: Int) {
    print(path + " " + label(element))
    if depth > 0 {
        let children = attribute(element, "AXChildren") as? [AXUIElement] ?? []
        for (index, child) in children.enumerated() {
            dump(child, path: "\(path).\(index)", depth: depth - 1)
        }
    }
}

func bounds(_ element: AXUIElement) -> CGRect {
    guard let positionValue = attribute(element, "AXPosition"),
          let sizeValue = attribute(element, "AXSize"),
          CFGetTypeID(positionValue) == AXValueGetTypeID(),
          CFGetTypeID(sizeValue) == AXValueGetTypeID() else {
        fail("The element does not have screen bounds.")
    }

    var position = CGPoint.zero
    var size = CGSize.zero
    guard AXValueGetValue(positionValue as! AXValue, .cgPoint, &position),
          AXValueGetValue(sizeValue as! AXValue, .cgSize, &size),
          size.width > 0, size.height > 0 else {
        fail("The element has no clickable area.")
    }
    return CGRect(origin: position, size: size)
}

func requireFrontmost(_ pid: pid_t) {
    guard NSWorkspace.shared.frontmostApplication?.processIdentifier == pid else {
        fail("The target application is not frontmost.")
    }
}

func postKey(_ code: UInt16, pid: pid_t, flags: CGEventFlags = [], unicode: [UInt16] = []) -> Bool {
    guard NSWorkspace.shared.frontmostApplication?.processIdentifier == pid,
          let keyDown = CGEvent(keyboardEventSource: nil, virtualKey: code, keyDown: true),
          let keyUp = CGEvent(keyboardEventSource: nil, virtualKey: code, keyDown: false) else {
        return false
    }
    for event in [keyDown, keyUp] {
        event.flags = flags
        if !unicode.isEmpty {
            unicode.withUnsafeBufferPointer {
                event.keyboardSetUnicodeString(stringLength: $0.count, unicodeString: $0.baseAddress)
            }
        }
        event.post(tap: .cghidEventTap)
    }
    return true
}

func paste(_ text: String, pid: pid_t) {
    requireFrontmost(pid)
    let board = NSPasteboard.general
    let previous: [NSPasteboardItem] = (board.pasteboardItems ?? []).map { item in
        let copy = NSPasteboardItem()
        for type in item.types {
            if let data = item.data(forType: type) {
                copy.setData(data, forType: type)
            }
        }
        return copy
    }

    board.clearContents()
    let wroteText = board.setString(text, forType: .string)
    let pasteChange = board.changeCount
    // Virtual key code 9 is V on the Mac keyboard.
    let pasted = wroteText && postKey(9, pid: pid, flags: .maskCommand)
    if pasted {
        usleep(300_000)
    }
    // Leave the clipboard alone if another application changed it during the paste.
    if board.changeCount == pasteChange {
        board.clearContents()
        if !previous.isEmpty {
            board.writeObjects(previous)
        }
    }
    guard pasted else { fail("Could not send Paste to the target application.") }
}

let arguments = Array(CommandLine.arguments.dropFirst())
if arguments.isEmpty || arguments == ["--help"] || arguments == ["-h"] {
    print(usage)
    exit(0)
}
guard arguments.count >= 2, let pid = pid_t(arguments[0]), pid > 0 else {
    fail(usage)
}

let command = arguments[1]
let operands = Array(arguments.dropFirst(2))
let commandOperandCounts = [
    "dump": 0...1, "focus": 0...0, "front": 0...0,
    "point": 1...1, "press": 1...1, "click": 1...1, "double": 1...1,
    "key": 1...2, "type": 1...1, "paste": 1...1,
]
guard let counts = commandOperandCounts[command], counts.contains(operands.count) else {
    fail(usage)
}
guard let runningApplication = NSRunningApplication(processIdentifier: pid), !runningApplication.isTerminated else {
    fail("No running application has PID \(pid).")
}
guard AXIsProcessTrusted() else {
    fail("Accessibility access is required. Grant it to the terminal or launcher running this helper.")
}

let application = AXUIElementCreateApplication(pid)
if ["press", "click", "double", "key", "type", "paste"].contains(command) {
    runningApplication.activate()
    AXUIElementSetAttributeValue(application, "AXFrontmost" as CFString, kCFBooleanTrue)
    usleep(200_000)
    requireFrontmost(pid)
}

switch command {
case "dump":
    let depth = operands.first.flatMap(Int.init) ?? (operands.isEmpty ? 10 : -1)
    guard depth >= 0 else { fail("Depth must be a nonnegative integer.") }
    let windows = attribute(application, "AXWindows") as? [AXUIElement] ?? []
    for (index, window) in windows.enumerated() {
        dump(window, path: String(index), depth: depth)
    }
case "focus":
    if let focused = attribute(application, "AXFocusedUIElement"), CFGetTypeID(focused) == AXUIElementGetTypeID() {
        print(label(focused as! AXUIElement))
    }
case "front":
    if let frontmost = NSWorkspace.shared.frontmostApplication {
        print(frontmost.processIdentifier)
    }
case "press":
    let result = AXUIElementPerformAction(locate(operands[0], in: application), "AXPress" as CFString)
    guard result == .success else { fail("The accessibility press action failed (\(result.rawValue)).") }
case "point", "click", "double":
    let frame = bounds(locate(operands[0], in: application))
    let point = CGPoint(x: frame.midX, y: frame.midY)
    print(point, frame.size)
    if command != "point" {
        for click in 1...(command == "double" ? 2 : 1) {
            requireFrontmost(pid)
            for type in [CGEventType.leftMouseDown, .leftMouseUp] {
                guard let event = CGEvent(mouseEventSource: nil, mouseType: type, mouseCursorPosition: point, mouseButton: .left) else {
                    fail("Could not create a mouse event.")
                }
                event.setIntegerValueField(.mouseEventClickState, value: Int64(click))
                event.post(tap: .cghidEventTap)
            }
            usleep(60_000)
        }
    }
case "key":
    guard let code = UInt16(operands[0]) else { fail("Key code must be a number from 0 to 65535.") }
    let flags: CGEventFlags
    switch operands.dropFirst().first {
    case nil: flags = []
    case "cmd": flags = .maskCommand
    case "cmdshift": flags = [.maskCommand, .maskShift]
    default: fail("Key modifiers must be cmd or cmdshift.")
    }
    guard postKey(code, pid: pid, flags: flags) else { fail("Could not send the key to the target application.") }
case "type":
    for character in operands[0] {
        guard postKey(0, pid: pid, unicode: Array(String(character).utf16)) else {
            fail("Could not send text to the target application.")
        }
        usleep(40_000)
    }
case "paste":
    paste(operands[0], pid: pid)
default:
    fail(usage)
}
