import Foundation

/// One sheet owns the edits until the server confirms the save. Suggestions are never sent
/// unless the user applies them. Deselecting and reselecting a device restores its draft.
struct GymDraft: Equatable, Sendable {
    private let original: Gym?
    var name: String
    private(set) var selected: Set<EquipmentId>
    private var entries: [GymWeights]
    var rules: ExerciseRules

    init(gym: Gym?) {
        original = gym
        name = gym?.name ?? ""
        selected = Set(gym?.equipmentDetail ?? [])
        entries = gym?.weights ?? []
        rules = ExerciseRules(allow: gym?.exerciseAllow ?? [], deny: gym?.exerciseDeny ?? [])
    }

    var trimmedName: String { name.trimmingCharacters(in: .whitespacesAndNewlines) }
    var orderedDetail: [EquipmentId] { EquipmentId.allCases.filter(selected.contains) }
    var rangedSelection: [EquipmentId] { orderedDetail.filter(\.takesRanges) }
    var weights: [GymWeights] {
        entries.filter { entry in
            selected.contains(entry.equipment) ||
                (original?.equipmentDetail.contains(entry.equipment) == false && isSaved(entry))
        }
    }

    var issue: String? {
        if trimmedName.utf16.count > 80 { return String(localized: "Höchstens 80 Zeichen.") }
        if weights.count > 100 { return String(localized: "Maximal 100 Gewichtsprofile pro Studio.") }
        if rules.allow.count > 500 || rules.deny.count > 500 {
            return String(localized: "Maximal 500 Übungen pro Liste.")
        }
        return nil
    }

    var canSave: Bool {
        !trimmedName.isEmpty && issue == nil && (original == nil || patch != GymPatchBody())
    }

    mutating func toggle(_ id: EquipmentId) {
        if !selected.insert(id).inserted { selected.remove(id) }
    }

    mutating func setGroup(_ group: EquipmentGroup, on: Bool) {
        if on { selected.formUnion(group.ids) } else { selected.subtract(group.ids) }
    }

    func equipmentRanges(_ id: EquipmentId) -> GymWeights? {
        weights.first { $0.equipment == id && $0.exerciseId == nil }
    }

    func overrides(for id: EquipmentId) -> [GymWeights] {
        weights.filter { $0.equipment == id && $0.exerciseId != nil }
    }

    func suggestion(for id: EquipmentId, exercise: String? = nil) -> GymWeights {
        GymWeights(equipment: id, exerciseId: exercise, ranges: equipmentRanges(id)?.ranges ?? WeightDefaults.ranges(for: id))
    }

    mutating func apply(_ value: GymWeights) {
        guard selected.contains(value.equipment), value.equipment.takesRanges,
              (1...WeightRangeRules.maxRanges).contains(value.ranges.count),
              value.ranges.allSatisfy({ WeightRangeRules.issue($0) == nil }) else { return }
        if let index = entries.firstIndex(where: { $0.id == value.id }) {
            entries[index] = value
        } else {
            entries.append(value)
        }
    }

    mutating func remove(_ value: GymWeights) {
        entries.removeAll { $0.id == value.id }
    }

    func isSaved(_ value: GymWeights) -> Bool { original?.weights.contains(value) == true }

    /// Omit untouched fields. In particular, a rename must not replace legacy coarse equipment.
    var patch: GymPatchBody {
        GymPatchBody(
            name: trimmedName == original?.name ? nil : trimmedName,
            equipmentDetail: selected == Set(original?.equipmentDetail ?? []) ? nil : orderedDetail,
            weights: weights == original?.weights ? nil : weights,
            exerciseAllow: rules.allow == original?.exerciseAllow ? nil : rules.allow,
            exerciseDeny: rules.deny == original?.exerciseDeny ? nil : rules.deny
        )
    }

    var create: GymCreateBody {
        GymCreateBody(
            name: trimmedName,
            equipmentDetail: orderedDetail,
            weights: weights,
            exerciseAllow: rules.allow,
            exerciseDeny: rules.deny
        )
    }
}