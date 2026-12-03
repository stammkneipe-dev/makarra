import Foundation

/// The one place raw JSON becomes typed values. Every response decodes through `MakarraJSON.decode`,
/// so a malformed payload always surfaces as `MalformedPayload` and never as a crash.
enum MakarraJSON {
    static func decode<T: Decodable>(_ type: T.Type, from data: Data) throws(MalformedPayload) -> T {
        do {
            return try makeDecoder().decode(type, from: data)
        } catch let error as DecodingError {
            throw MalformedPayload(error)
        } catch {
            throw MalformedPayload(path: "", reason: .notJSON, detail: String(describing: error))
        }
    }

    static func encode<T: Encodable>(_ value: T) throws(UnencodableBody) -> Data {
        do {
            return try makeEncoder().encode(value)
        } catch {
            throw UnencodableBody(detail: String(describing: error))
        }
    }

    private static func makeDecoder() -> JSONDecoder {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .custom { decoder in
            let container = try decoder.singleValueContainer()
            let raw = try container.decode(String.self)
            guard let date = Timestamp.parse(raw) else {
                throw DecodingError.dataCorruptedError(
                    in: container, debugDescription: "not an ISO-8601 timestamp: \(raw)")
            }
            return date
        }
        return decoder
    }

    private static func makeEncoder() -> JSONEncoder {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        encoder.dateEncodingStrategy = .custom { date, encoder in
            var container = encoder.singleValueContainer()
            try container.encode(Timestamp.format(date))
        }
        return encoder
    }
}

/// UTC ISO-8601 timestamps as the Worker writes them with `toISOString()`, exact to the millisecond.
/// `ISO8601FormatStyle` alone rounds some fractions down by one millisecond, so a decoded and
/// re-encoded timestamp would drift; the fraction is handled here instead.
enum Timestamp {
    private static let wholeSeconds = Date.ISO8601FormatStyle()

    static func parse(_ text: String) -> Date? {
        guard let dot = text.firstIndex(of: "."), text[..<dot].contains("T") else {
            return try? wholeSeconds.parse(text)
        }
        let digits = text[text.index(after: dot)...].prefix(while: { $0.isASCII && $0.isNumber })
        guard !digits.isEmpty, let whole = try? wholeSeconds.parse(String(text[..<dot]) + String(text[digits.endIndex...])) else {
            return nil
        }
        // Milliseconds are the contract's precision; finer digits are rounded to them.
        let fraction = (Double("0." + digits) ?? 0) * 1000
        return Date(timeIntervalSince1970: whole.timeIntervalSince1970.rounded(.down) + fraction.rounded() / 1000)
    }

    static func format(_ date: Date) -> String {
        let millis = Int64((date.timeIntervalSince1970 * 1000).rounded())
        let seconds = Int64((Double(millis) / 1000).rounded(.down))
        let remainder = millis - seconds * 1000
        let base = wholeSeconds.format(Date(timeIntervalSince1970: Double(seconds)))
        let padded = String(repeating: "0", count: 3 - String(remainder).count) + String(remainder)
        return base.replacingOccurrences(of: "Z", with: ".\(padded)Z")
    }
}

/// A payload that does not match the contract in openapi.json.
struct MalformedPayload: Error, Equatable, Sendable {
    enum Reason: Equatable, Sendable {
        case notJSON
        case missingKey
        case unexpectedNull
        case wrongType
        case invalidValue
    }

    /// Where decoding failed, for example `sessions[0].exercises`. Empty for the document root.
    let path: String
    let reason: Reason
    let detail: String

    init(path: String, reason: Reason, detail: String) {
        self.path = path
        self.reason = reason
        self.detail = detail
    }

    init(_ error: DecodingError) {
        switch error {
        case .keyNotFound(let key, let context):
            self.init(path: Self.render(context.codingPath + [key]), reason: .missingKey, detail: context.debugDescription)
        case .valueNotFound(_, let context):
            self.init(path: Self.render(context.codingPath), reason: .unexpectedNull, detail: context.debugDescription)
        case .typeMismatch(_, let context):
            self.init(path: Self.render(context.codingPath), reason: .wrongType, detail: context.debugDescription)
        case .dataCorrupted(let context):
            // An empty path with an underlying error means the bytes were not JSON at all.
            let reason: Reason = context.codingPath.isEmpty && context.underlyingError != nil ? .notJSON : .invalidValue
            self.init(path: Self.render(context.codingPath), reason: reason, detail: context.debugDescription)
        @unknown default:
            self.init(path: "", reason: .invalidValue, detail: String(describing: error))
        }
    }

    private static func render(_ path: [any CodingKey]) -> String {
        path.reduce(into: "") { rendered, key in
            if let index = key.intValue {
                rendered += "[\(index)]"
            } else {
                rendered += rendered.isEmpty ? key.stringValue : ".\(key.stringValue)"
            }
        }
    }
}

struct UnencodableBody: Error, Equatable, Sendable {
    let detail: String
}

/// A field the contract requires but allows to be `null`. Plain `Optional` would also accept a
/// missing key and would drop the key when encoding; this wrapper rejects the first and writes `null`.
@propertyWrapper
struct Nullable<Value: Codable & Sendable & Equatable>: Codable, Sendable, Equatable {
    var wrappedValue: Value?

    init(wrappedValue: Value?) {
        self.wrappedValue = wrappedValue
    }

    init(from decoder: any Decoder) throws {
        let container = try decoder.singleValueContainer()
        wrappedValue = container.decodeNil() ? nil : try container.decode(Value.self)
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.singleValueContainer()
        if let wrappedValue {
            try container.encode(wrappedValue)
        } else {
            try container.encodeNil()
        }
    }
}

/// A `const: true` field such as `Deleted.deleted` or `Health.ok`.
struct TrueLiteral: Codable, Sendable, Equatable {
    init() {}

    init(from decoder: any Decoder) throws {
        let container = try decoder.singleValueContainer()
        guard try container.decode(Bool.self) else {
            throw DecodingError.dataCorruptedError(in: container, debugDescription: "expected true")
        }
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.singleValueContainer()
        try container.encode(true)
    }
}

/// A value a newer server adds to a shape: a missing key decodes to `absent`, so the app still
/// reads a Worker from before the field (ADR-009). A present key of the wrong type still fails.
protocol AbsentDefault: Codable, Equatable {
    static var absent: Self { get }
}

extension Bool: AbsentDefault {
    static var absent: Bool { false }
}

extension Array: AbsentDefault where Element: Codable & Equatable {
    static var absent: [Element] { [] }
}

/// A nullable field a newer server adds, like `superset` (ADR-012): missing and `null` both read as nil.
extension Optional: AbsentDefault where Wrapped: Codable & Equatable {
    static var absent: Wrapped? { nil }
}

@propertyWrapper
struct OrAbsent<Value: AbsentDefault & Sendable>: Codable, Sendable, Equatable {
    var wrappedValue: Value

    init(wrappedValue: Value) {
        self.wrappedValue = wrappedValue
    }

    init(from decoder: any Decoder) throws {
        wrappedValue = try decoder.singleValueContainer().decode(Value.self)
    }

    func encode(to encoder: any Encoder) throws {
        var container = encoder.singleValueContainer()
        try container.encode(wrappedValue)
    }
}

extension KeyedDecodingContainer {
    /// Picked by synthesized `Codable` for `@OrAbsent` fields, so a missing key is the default.
    func decode<Value>(_ type: OrAbsent<Value>.Type, forKey key: Key) throws -> OrAbsent<Value> {
        OrAbsent(wrappedValue: try decodeIfPresent(Value.self, forKey: key) ?? .absent)
    }
}
