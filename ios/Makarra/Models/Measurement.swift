import Foundation

/// The body parts this app knows how to name. The wire `kind` stays a String: a newer server may
/// add a kind, and an old app must keep decoding the list instead of failing it.
enum MeasurementKind: String, CaseIterable, Identifiable, Sendable {
    case waist
    case chest
    case hips
    case neck
    case shoulders
    case armLeft = "arm_left"
    case armRight = "arm_right"
    case forearmLeft = "forearm_left"
    case forearmRight = "forearm_right"
    case thighLeft = "thigh_left"
    case thighRight = "thigh_right"
    case calfLeft = "calf_left"
    case calfRight = "calf_right"

    var id: String { rawValue }

    var title: String {
        switch self {
        case .waist: String(localized: "Taille")
        case .chest: String(localized: "Brust")
        case .hips: String(localized: "Hüfte")
        case .neck: String(localized: "Nacken")
        case .shoulders: String(localized: "Schultern")
        case .armLeft: String(localized: "Oberarm links")
        case .armRight: String(localized: "Oberarm rechts")
        case .forearmLeft: String(localized: "Unterarm links")
        case .forearmRight: String(localized: "Unterarm rechts")
        case .thighLeft: String(localized: "Oberschenkel links")
        case .thighRight: String(localized: "Oberschenkel rechts")
        case .calfLeft: String(localized: "Wade links")
        case .calfRight: String(localized: "Wade rechts")
        }
    }

    /// A kind from the server, or the raw string when this app does not know it yet.
    static func title(of kind: String) -> String {
        MeasurementKind(rawValue: kind)?.title ?? kind
    }

    /// The bounds `POST /api/measurements` accepts for `value_cm`.
    static let range = 1.0...500.0
}

struct Measurement: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let measuredOn: CalendarDate
    let kind: String
    let valueCm: Double
    @Nullable var notes: String?
    let createdAt: Date

    enum CodingKeys: String, CodingKey {
        case id
        case measuredOn = "measured_on"
        case kind
        case valueCm = "value_cm"
        case notes
        case createdAt = "created_at"
    }
}

struct MeasurementList: Codable, Sendable, Equatable {
    let entries: [Measurement]
}

struct MeasurementTrendPoint: Codable, Sendable, Equatable, Identifiable {
    let id: String
    let measuredOn: CalendarDate
    let valueCm: Double
    @Nullable var notes: String?

    enum CodingKeys: String, CodingKey {
        case id
        case measuredOn = "measured_on"
        case valueCm = "value_cm"
        case notes
    }
}

struct MeasurementTrend: Codable, Sendable, Equatable {
    let kind: String
    let from: CalendarDate
    let to: CalendarDate
    let points: [MeasurementTrendPoint]
    @Nullable var latest: MeasurementTrendPoint?
    @Nullable var deltaCm: Double?
    @Nullable var windowDeltaCm: Double?
    @Nullable var slopeCmPerWeek: Double?

    enum CodingKeys: String, CodingKey {
        case kind
        case from
        case to
        case points
        case latest
        case deltaCm = "delta_cm"
        case windowDeltaCm = "window_delta_cm"
        case slopeCmPerWeek = "slope_cm_per_week"
    }
}

/// "84,5 cm" and the signed chips of the trend.
enum MeasurementFormat {
    static func cm(_ value: Double, locale: Locale = .current) -> String {
        String(localized: "\(value.formatted(.number.precision(.fractionLength(0...1)).locale(locale))) cm")
    }

    static func signedCm(_ value: Double?, locale: Locale = .current) -> String? {
        guard let value else { return nil }
        let text = value.formatted(.number.precision(.fractionLength(1)).sign(strategy: .always()).locale(locale))
        return String(localized: "\(text) cm")
    }
}
