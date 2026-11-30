import Foundation

/// A per-user API token as the Worker mints it: `ft_` plus 43 base64url characters.
/// The paste field parses into this, so nothing past it handles an unchecked string.
struct APIToken: Sendable, Equatable, CustomStringConvertible, CustomDebugStringConvertible {
    let value: String

    init?(_ raw: String) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.wholeMatch(of: #/ft_[A-Za-z0-9_-]{43}/#) != nil else { return nil }
        value = trimmed
    }

    // The value never reaches logs or string interpolation.
    var description: String { "ft_…" }
    var debugDescription: String { description }
}
