import Foundation

enum ApiTokenKind: String, Codable, Sendable {
    case legacy
    case talos
    case unknown

    init(from decoder: any Decoder) throws {
        let raw = try decoder.singleValueContainer().decode(String.self)
        self = Self(rawValue: raw) ?? .unknown
    }
}
