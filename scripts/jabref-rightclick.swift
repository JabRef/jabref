import CoreGraphics

let args = Array(CommandLine.arguments.dropFirst())
guard args.count >= 3 else {
    print("Usage: jabref-rightclick PID X Y")
    exit(1)
}
guard let pid = Int32(args[0]) else {
    print("Invalid PID: \(args[0])")
    exit(1)
}
guard let x = Double(args[1]), let y = Double(args[2]) else {
    print("Invalid coordinates: \(args[1]), \(args[2])")
    exit(1)
}

let point = CGPoint(x: x, y: y)
for type in [CGEventType.rightMouseDown, .rightMouseUp] {
    guard let event = CGEvent(mouseEventSource: nil, mouseType: type, mouseCursorPosition: point, mouseButton: .right) else {
        print("Could not create event")
        exit(1)
    }
    event.post(tap: .cghidEventTap)
    usleep(60_000)
}
print("Right-clicked at \(point) for PID \(pid)")
