import Foundation

/// A bearer token the Worker accepts: its own `ft_` token (`ft_` plus 43 base64url characters) or a
/// personal Talos API key (`stk_v1_` plus 16 to 256 base64url characters).
/// The paste field parses into this, so nothing past it handles an unchecked string.
struct APIToken: Sendable, Equatable, CustomStringConvertible, CustomDebugStringConvertible {
    let value: String

    init?(_ raw: String) {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.wholeMatch(of: #/ft_[A-Za-z0-9_-]{43}|stk_v1_[A-Za-z0-9_-]{16,256}/#) != nil else { return nil }
        value = trimmed
    }

    // The value never reaches logs or string interpolation; only the kind's prefix does.
    var description: String { value.hasPrefix("stk_v1_") ? "stk_v1_…" : "ft_…" }
    var debugDescription: String { description }
}
