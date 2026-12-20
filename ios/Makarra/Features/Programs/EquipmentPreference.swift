import Foundation

/// What the user can train with besides the body (ADR-037), on this device only. Bodyweight is
/// always there, so an empty set is "nur Körpergewicht".
enum OwnedEquipment: String, CaseIterable, Identifiable, Sendable {
    case band
    case kettlebell
    case dumbbells
    case gym

    var id: Self { self }

    var label: String {
        switch self {
        case .band: String(localized: "Band")
        case .kettlebell: String(localized: "Kettlebell")
        case .dumbbells: String(localized: "Kurzhanteln")
        case .gym: String(localized: "Studio")
        }
    }

    /// The catalog equipment this choice makes available. A gym has everything.
    var provides: Set<ExerciseEquipment> {
        switch self {
        case .band: [.band]
        case .kettlebell: [.kettlebell]
        case .dumbbells: [.dumbbell]
        case .gym: Set(ExerciseEquipment.allCases)
        }
    }
}

/// The user's equipment, or `unset` before onboarding or Einstellungen chose any. Unset filters
/// nothing, so an account from before this setting keeps every plan.
enum EquipmentChoice: Equatable, Sendable {
    case unset
    case owned(Set<OwnedEquipment>)

    var available: Set<ExerciseEquipment>? {
        switch self {
        case .unset: nil
        case .owned(let owned): owned.reduce(into: [.bodyweight]) { $0.formUnion($1.provides) }
        }
    }

    /// `requires ⊆ available`. Missing `requires` (a Worker before ADR-037) always fits.
    func fits(_ requires: [ExerciseEquipment]?) -> Bool {
        guard let available, let requires else { return true }
        return requires.allSatisfy(available.contains)
    }

    func contains(_ item: OwnedEquipment) -> Bool {
        if case .owned(let owned) = self { owned.contains(item) } else { false }
    }

    func toggling(_ item: OwnedEquipment) -> EquipmentChoice {
        var owned: Set<OwnedEquipment> = if case .owned(let current) = self { current } else { [] }
        if owned.contains(item) { owned.remove(item) } else { owned.insert(item) }
        return .owned(owned)
    }

    /// The onboarding answer as equipment.
    init(_ answer: ProgramAnswers.Equipment) {
        switch answer {
        case .gym: self = .owned([.gym])
        case .dumbbells: self = .owned([.dumbbells])
        case .home: self = .owned([])
        }
    }

    /// "Studio", "Kurzhanteln · Band", "Nur Körpergewicht", "Alles" when unset.
    var summary: String {
        switch self {
        case .unset:
            String(localized: "Alles")
        case .owned(let owned) where owned.isEmpty:
            String(localized: "Nur Körpergewicht")
        case .owned(let owned):
            OwnedEquipment.allCases.filter(owned.contains).map(\.label).joined(separator: " · ")
        }
    }
}

/// `@AppStorage` keeps a string: absent is unset, "" is bodyweight only, else comma-separated ids.
enum EquipmentPreference {
    static let key = "ownedEquipment"
    static let unsetRaw = "unset"

    static func choice(raw: String) -> EquipmentChoice {
        guard raw != unsetRaw else { return .unset }
        return .owned(Set(raw.split(separator: ",").compactMap { OwnedEquipment(rawValue: String($0)) }))
    }

    static func raw(_ choice: EquipmentChoice) -> String {
        switch choice {
        case .unset: unsetRaw
        case .owned(let owned): OwnedEquipment.allCases.filter(owned.contains).map(\.rawValue).joined(separator: ",")
        }
    }

    static func load(from defaults: UserDefaults = .standard) -> EquipmentChoice {
        choice(raw: defaults.string(forKey: key) ?? unsetRaw)
    }

    static func save(_ choice: EquipmentChoice, to defaults: UserDefaults = .standard) {
        defaults.set(raw(choice), forKey: key)
    }
}
