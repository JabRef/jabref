import ApplicationServices
import Foundation

/// Inspects the accessibility element at screen coordinates (X, Y) and dumps its hierarchy.
///
/// Usage: ax-at X Y
///
/// Example: ax-at 240.75 312.85
let args = CommandLine.arguments.dropFirst().compactMap(Double.init)
guard args.count == 2 else {
    print("Usage: ax-at X Y")
    exit(2)
}
var found: AXUIElement?
let result = AXUIElementCopyElementAtPosition(AXUIElementCreateSystemWide(), Float(args[0]), Float(args[1]), &found)
guard result == .success, let element = found else {
    print("Could not find element at (\(args[0]), \(args[1])): \(result.rawValue)")
    exit(1)
}

func attr(_ element: AXUIElement, _ name: String) -> CFTypeRef? {
    var value: CFTypeRef?
    guard AXUIElementCopyAttributeValue(element, name as CFString, &value) == .success else { return nil }
    return value
}

func dump(_ element: AXUIElement, _ depth: Int, _ parentDepth: Int) {
    print(String(repeating: " ", count: depth) + ["AXRole", "AXTitle", "AXDescription", "AXValue"].compactMap {
        attr(element, $0) as? String
    }.joined(separator: " | "))
    if depth < 2 {
        (attr(element, "AXChildren") as? [AXUIElement] ?? []).prefix(40).forEach { dump($0, depth + 1, 0) }
    }
    if parentDepth > 0, let parent = attr(element, "AXParent") {
        dump(parent as! AXUIElement, 0, parentDepth - 1)
    }
}
dump(element, 0, 3)
