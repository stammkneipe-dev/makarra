import Foundation

/// One dispatched server-sent event: its `event:` name (`message` when absent) and its `data:`
/// lines joined by newlines.
struct ServerSentEvent: Equatable, Sendable {
    let name: String
    let data: String
}

/// Reads a `text/event-stream` body line by line (WHATWG HTML, "Parsing an event stream"). Pure:
/// it holds only the event being read, so tests feed it lines without a network.
struct ServerSentEventParser: Sendable {
    private var name = ""
    private var data: [String] = []

    /// A blank line dispatches the event read so far; every other line adds to it.
    mutating func feed(_ rawLine: String) -> ServerSentEvent? {
        let line = rawLine.hasSuffix("\r") ? String(rawLine.dropLast()) : rawLine
        if line.isEmpty { return dispatch() }
        if line.hasPrefix(":") { return nil }
        let field: Substring
        var value: Substring
        if let colon = line.firstIndex(of: ":") {
            field = line[..<colon]
            value = line[line.index(after: colon)...]
            if value.hasPrefix(" ") { value = value.dropFirst() }
        } else {
            field = Substring(line)
            value = ""
        }
        switch field {
        case "event": name = String(value)
        case "data": data.append(String(value))
        default: break
        }
        return nil
    }

    /// The end of the body dispatches an event whose closing blank line never came.
    mutating func finish() -> ServerSentEvent? { dispatch() }

    private mutating func dispatch() -> ServerSentEvent? {
        defer {
            name = ""
            data = []
        }
        guard !data.isEmpty else { return nil }
        return ServerSentEvent(name: name.isEmpty ? "message" : name, data: data.joined(separator: "\n"))
    }
}
