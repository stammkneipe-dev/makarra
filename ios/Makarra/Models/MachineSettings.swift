import Foundation

/// `ExerciseSetting`: one machine setting the user remembers, e.g. label "Sitz", value "4" (#94).
struct MachineSetting: Codable, Sendable, Equatable {
    let label: String
    let value: String
}

/// `ExerciseSettings` from `GET` and `PUT /api/exercises/:id/settings`. `updated_at` is not read.
struct MachineSettings: Decodable, Sendable, Equatable {
    let exerciseID: String
    let settings: [MachineSetting]

    enum CodingKeys: String, CodingKey {
        case exerciseID = "exercise_id"
        case settings
    }
}

/// The settings as one line under the exercise name and as VoiceOver reads it.
enum MachineSettingsText {
    /// "Sitz 4 · Polster 2"; nil when nothing is stored.
    static func line(_ settings: [MachineSetting]) -> String? {
        settings.isEmpty ? nil : settings.map { "\($0.label) \($0.value)" }.joined(separator: " · ")
    }

    /// "Einstellungen: Sitz 4, Polster 2"; the middle dot would be read as a word.
    static func spoken(_ settings: [MachineSetting]) -> String {
        String(localized: "Einstellungen: \(settings.map { "\($0.label) \($0.value)" }.joined(separator: ", "))")
    }
}

/// The editor's rows. Limits match the server (migrations/0019): 5 entries, 24 characters each,
/// every label once, compared without case.
struct MachineSettingsDraft: Sendable, Equatable {
    struct Row: Identifiable, Sendable, Equatable {
        let id: UUID
        var label: String
        var value: String
    }

    enum Problem: Sendable, Equatable {
        /// A row has a name without a value or the other way round.
        case incomplete
        case duplicateLabel
    }

    static let maxRows = 5
    static let maxLength = 24
    static let suggestedLabels = [
        String(localized: "Sitz"), String(localized: "Rückenlehne"), String(localized: "Polster"),
        String(localized: "Griff"), String(localized: "Fußplatte"), String(localized: "Gewichtsstift"),
    ]

    private(set) var rows: [Row]

    init(_ settings: [MachineSetting]) {
        rows = settings.prefix(Self.maxRows).map { Row(id: UUID(), label: $0.label, value: $0.value) }
    }

    var canAdd: Bool { rows.count < Self.maxRows }

    /// Suggestions whose label no row has yet; none once the list is full.
    var suggestions: [String] {
        guard canAdd else { return [] }
        let used = Set(rows.map { Self.key($0.label) })
        return Self.suggestedLabels.filter { !used.contains(Self.key($0)) }
    }

    /// Appends a row and returns its id, or nil when the list is full.
    @discardableResult
    mutating func add(label: String = "") -> UUID? {
        guard canAdd else { return nil }
        let row = Row(id: UUID(), label: Self.clamped(label), value: "")
        rows.append(row)
        return row.id
    }

    mutating func remove(id: UUID) {
        rows.removeAll { $0.id == id }
    }

    mutating func remove(atOffsets offsets: IndexSet) {
        rows.remove(atOffsets: offsets)
    }

    mutating func setLabel(_ text: String, id: UUID) {
        guard let index = rows.firstIndex(where: { $0.id == id }) else { return }
        rows[index].label = Self.clamped(text)
    }

    mutating func setValue(_ text: String, id: UUID) {
        guard let index = rows.firstIndex(where: { $0.id == id }) else { return }
        rows[index].value = Self.clamped(text)
    }

    /// What `PUT` sends: trimmed, in row order, rows without name and value left out.
    var settings: [MachineSetting] {
        rows.compactMap { row in
            let label = Self.trimmed(row.label)
            let value = Self.trimmed(row.value)
            return label.isEmpty || value.isEmpty ? nil : MachineSetting(label: label, value: value)
        }
    }

    var problem: Problem? {
        let filled = rows.filter { !Self.trimmed($0.label).isEmpty || !Self.trimmed($0.value).isEmpty }
        if filled.count != settings.count { return .incomplete }
        let keys = settings.map { Self.key($0.label) }
        return Set(keys).count == keys.count ? nil : .duplicateLabel
    }

    var canSave: Bool { problem == nil }

    private static func trimmed(_ text: String) -> String {
        text.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func key(_ label: String) -> String {
        trimmed(label).lowercased(with: Locale(identifier: "de_DE"))
    }

    private static func clamped(_ text: String) -> String {
        String(text.prefix(maxLength))
    }
}
