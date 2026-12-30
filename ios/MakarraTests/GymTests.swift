import Foundation
import Testing
@testable import Makarra

private func gymJSON(equipment: String = #"["barbell","dumbbell"]"#) -> Data {
    Data(
        """
        {"id":"g1","name":"Home","equipment":\(equipment),"active":true,"created_at":"2026-12-15T10:00:00.000Z"}
        """.utf8
    )
}

private func exercise(equipmentRaw: String?) -> Exercise {
    Exercise(
        id: "e1", userID: nil, name: "Bankdrücken", muscleGroup: "chest", kind: .strength,
        videoURL: nil, nameDE: nil, instructions: [], instructionsDE: [], imageCount: 0,
        createdAt: Date(timeIntervalSince1970: 0), muscles: .absent, equipmentRaw: equipmentRaw,
        notes: nil, archivedAt: nil, measureRaw: nil, localizedName: nil, localizedInstructions: nil
    )
}

@Test func gymDecodesItsEquipmentAndSkipsUnknownValues() throws {
    let gym = try MakarraJSON.decode(Gym.self, from: gymJSON(equipment: #"["barbell","rope","dumbbell"]"#))

    #expect(gym.id == "g1")
    #expect(gym.name == "Home")
    #expect(gym.equipment == [.barbell, .dumbbell])
    #expect(gym.active)
}

@Test func availabilityWithoutASavedListKeepsEverything() {
    #expect(GymAvailability.isAvailable(exercise(equipmentRaw: "barbell"), equipment: nil))
    #expect(GymAvailability.ranked([exercise(equipmentRaw: "barbell")], equipment: nil).count == 1)
}

@Test func availabilityTreatsBodyweightAndUnknownEquipmentAsUsable() {
    #expect(GymAvailability.isAvailable(exercise(equipmentRaw: "barbell"), equipment: [.dumbbell]) == false)
    #expect(GymAvailability.isAvailable(exercise(equipmentRaw: "dumbbell"), equipment: [.dumbbell]))
    #expect(GymAvailability.isAvailable(exercise(equipmentRaw: "bodyweight"), equipment: []))
    #expect(GymAvailability.isAvailable(exercise(equipmentRaw: nil), equipment: []))
}

@Test func rankedKeepsUnavailableExercisesButAfterTheAvailableOnes() {
    let bar = exercise(equipmentRaw: "barbell")
    let bell = exercise(equipmentRaw: "dumbbell")
    let ranked = GymAvailability.ranked([bar, bell], equipment: [.dumbbell])

    #expect(ranked.map(\.id) == [bell.id, bar.id])
}

@Test func patchBodyLeavesUnsetFieldsOut() throws {
    let encoded = try MakarraJSON.encode(GymPatchBody(name: "Keller", equipment: nil))
    let object = try jsonObject(encoded)

    #expect(object["name"] as? String == "Keller")
    #expect(object["equipment"] == nil)
    #expect(object["equipment_detail"] == nil)
    #expect(object["weights"] == nil)
}

@Test func oldGymJSONStillDecodes() throws {
    let gym = try MakarraJSON.decode(Gym.self, from: gymJSON())

    #expect(gym.equipment == [.barbell, .dumbbell])
    #expect(gym.equipmentDetail.isEmpty)
    #expect(gym.weights.isEmpty)
    #expect(gym.exerciseAllow.isEmpty)
    #expect(gym.exerciseDeny.isEmpty)
}

@Test func newGymFieldsDecodeAndSkipUnknownIds() throws {
    let data = Data(
        """
        {"id":"g2","name":"Keller","equipment":["dumbbell"],"equipment_detail":["dumbbells","rope","kettlebells"],
         "weights":[{"equipment":"dumbbells","exercise_id":null,"ranges":[{"min_kg":1,"max_kg":10,"step_kg":1}]},{"equipment":"future","ranges":[{"min_kg":1,"max_kg":2,"step_kg":1}]}],
         "exercise_allow":["plank"],"exercise_deny":["sled-drag"],"active":false,"created_at":"2026-12-15T10:00:00.000Z"}
        """.utf8
    )
    let gym = try MakarraJSON.decode(Gym.self, from: data)

    #expect(gym.equipmentDetail == [.dumbbells, .kettlebells])
    #expect(gym.weights.map(\.equipment) == [.dumbbells])
    #expect(gym.weights.first?.exerciseId == nil)
    #expect(gym.exerciseAllow == ["plank"])
    #expect(gym.exerciseDeny == ["sled-drag"])
}

@Test func saveSendsEquipmentDetailNotTheCoarseList() throws {
    var draft = GymDraft(gym: nil)
    draft.name = "Keller"
    draft.toggle(.dumbbells)
    draft.apply(draft.suggestion(for: .dumbbells))
    draft.toggle(.flatBench)
    draft.rules.set("plank", to: .allowed)
    draft.rules.set("plank", to: .denied)
    let encoded = try MakarraJSON.encode(draft.create)
    let object = try jsonObject(encoded)

    #expect(object["equipment"] == nil)
    #expect(object["equipment_detail"] as? [String] == ["dumbbells", "flat_bench"])
    #expect(object["exercise_allow"] as? [String] == [])
    #expect(object["exercise_deny"] as? [String] == ["plank"])
    let weights = try #require(object["weights"] as? [[String: Any]])
    #expect(weights.count == 1)
    #expect(weights.first?["equipment"] as? String == "dumbbells")
}

@Test func rangeDefaultsMatchTheUsualGym() {
    #expect(WeightDefaults.ranges(for: .dumbbells) == [
        WeightRange(minKg: 1, maxKg: 10, stepKg: 1),
        WeightRange(minKg: 10, maxKg: 50, stepKg: 2.5),
    ])
    #expect(WeightDefaults.ranges(for: .kettlebells) == [WeightRange(minKg: 4, maxKg: 32, stepKg: 4)])
    #expect(WeightDefaults.ranges(for: .cable) == [WeightRange(minKg: 5, maxKg: 100, stepKg: 5)])
    #expect(WeightDefaults.ranges(for: .legPress) == [WeightRange(minKg: 5, maxKg: 100, stepKg: 5)])
    #expect(WeightDefaults.ranges(for: .barbell).isEmpty)
    #expect(WeightDefaults.ranges(for: .ezBar).isEmpty)
    #expect(WeightDefaults.ranges(for: .trapBar).isEmpty)
    #expect(EquipmentId.flatBench.takesRanges == false)
}

@Test func defaultRangesAreSuggestionsUntilApplied() {
    var draft = GymDraft(gym: nil)
    draft.toggle(.dumbbells)
    let suggested = draft.suggestion(for: .dumbbells)
    #expect(suggested.ranges == WeightDefaults.ranges(for: .dumbbells))
    #expect(draft.create.weights == [])
    draft.apply(suggested)
    #expect(draft.equipmentRanges(.dumbbells) == suggested)
    draft.toggle(.barbell)
    #expect(draft.equipmentRanges(.barbell) == nil)
    draft.toggle(.dumbbells)
    #expect(draft.weights.isEmpty)
    draft.toggle(.dumbbells)
    #expect(draft.weights == [suggested])
}

@Test func applyingAnInvalidRangeKeepsThePreviousValue() {
    var draft = GymDraft(gym: nil)
    draft.toggle(.dumbbells)
    let suggested = draft.suggestion(for: .dumbbells)
    draft.apply(suggested)
    let valid = WeightRange(minKg: 1, maxKg: 10, stepKg: 1)
    let invalid = WeightRange(minKg: 1, maxKg: 10, stepKg: 0)
    for ranges in [[], [invalid], Array(repeating: valid, count: 11)] {
        draft.apply(GymWeights(equipment: .dumbbells, ranges: ranges))
        #expect(draft.weights == [suggested])
    }
}

@Test func groupSelectionRestoresItsAppliedRangesUntilSaved() {
    var draft = GymDraft(gym: nil)
    draft.setGroup(.freeWeights, on: true)
    #expect(draft.selected == Set(EquipmentGroup.freeWeights.ids))
    draft.apply(draft.suggestion(for: .kettlebells))
    let edited = draft.weights
    draft.setGroup(.freeWeights, on: false)
    #expect(draft.selected.isEmpty)
    #expect(draft.weights.isEmpty)
    draft.setGroup(.freeWeights, on: true)
    #expect(draft.weights == edited)
}

@Test func renameOnlyPatchesNameAndRespectsServerLength() {
    let gym = Gym(id: "old", name: "Nord", equipment: [.barbell], active: true, createdAt: Date())
    var draft = GymDraft(gym: gym)
    #expect(!draft.canSave)
    draft.name = "  "
    #expect(!draft.canSave)
    draft.name = String(repeating: "🏋", count: 41)
    #expect(!draft.canSave)
    draft.name = "  Neues Studio  "
    #expect(draft.canSave)
    #expect(draft.patch == GymPatchBody(name: "Neues Studio"))
}

@Test func rangeEditsPreserveOverridesAndNeverDuplicateKeys() {
    let base = GymWeights(equipment: .dumbbells, ranges: WeightDefaults.ranges(for: .dumbbells))
    let gym = Gym(id: "g", name: "Gym", equipment: [.dumbbell], equipmentDetail: [.dumbbells], weights: [base], active: true, createdAt: Date())
    var draft = GymDraft(gym: gym)
    #expect(draft.isSaved(base))
    var override = draft.suggestion(for: .dumbbells, exercise: "raise")
    #expect(override.ranges == base.ranges)
    draft.apply(override)
    override.ranges[0].stepKg = 0.5
    draft.apply(override)
    #expect(draft.overrides(for: .dumbbells) == [override])
    #expect(!draft.isSaved(override))
    draft.remove(base)
    #expect(draft.patch == GymPatchBody(weights: [override]))
    draft.remove(override)
    #expect(draft.patch == GymPatchBody(weights: []))
    draft.toggle(.kettlebells)
    draft.apply(draft.suggestion(for: .kettlebells))
    draft.toggle(.kettlebells)
    #expect(draft.patch.weights == [])
}

@Test func rangeInputHandlesLocalizedDigitsAndRejectsPartialOrOutOfBoundsValues() {
    let valid = WeightRange(minKg: 0.5, maxKg: 100.5, stepKg: 0.25)
    for locale in ["ar_EG", "de_DE", "en_US", "pt_PT", "es_ES", "uk_UA"] {
        let input = GymRangeInput(valid, locale: Locale(identifier: locale))
        #expect(input.parsed == valid)
        #expect(input.issue == nil)
    }
    var input = GymRangeInput(valid, locale: Locale(identifier: "de_DE"))
    input.lower = "٠٫٥"
    input.upper = " 100,50 "
    input.step = "0.25"
    #expect(input.parsed == valid)
    for invalid in ["", "2,", "١٫", "-1", "3,2.1", "NaN", "1e2", "0", "0.24", "101"] {
        input.step = invalid
        #expect(input.issue != nil)
    }
    input.step = "0.25"
    input.upper = "100.51"
    #expect(input.issue != nil)
    input.upper = "0"
    #expect(input.issue != nil)
    input.upper = "501"
    #expect(input.issue != nil)
}
@Test func allowAndDenyNeverBothHoldAnExercise() {
    var rules = ExerciseRules(allow: [], deny: [])
    rules.set("plank", to: .allowed)
    #expect(rules.state(of: "plank") == .allowed)
    rules.set("plank", to: .denied)
    #expect(rules.state(of: "plank") == .denied)
    #expect(rules.allow.isEmpty)
    #expect(rules.deny == ["plank"])
    rules.set("plank", to: .standard)
    #expect(rules.allow.isEmpty)
    #expect(rules.deny.isEmpty)
}

@Test func gymQueryIsOmittedWhenNoGymIsConfigured() {
    #expect(GymActiveQuery.items(active: false).isEmpty)
    #expect(GymActiveQuery.items(active: true) == [URLQueryItem(name: "gym", value: "active")])
    #expect(Endpoint<ExerciseList>.exercises(gymActive: false).query.isEmpty)
    #expect(Endpoint<ExerciseSummaryList>.exerciseSummaries(includeArchived: false, gymActive: true).query.contains(URLQueryItem(name: "gym", value: "active")))
    #expect(Endpoint<ExerciseSuggestions>.similarExercises(id: "plank", gymActive: true).query == [URLQueryItem(name: "gym", value: "active")])
    #expect(Endpoint<ReadyWorkoutList>.readyWorkouts(gymActive: false).query.isEmpty)
    #expect(Endpoint<ReadyWorkoutList>.readyWorkouts(gymActive: true).query == [URLQueryItem(name: "gym", value: "active")])
}

private func jsonObject(_ data: Data) throws -> [String: Any] {
    try #require(JSONSerialization.jsonObject(with: data) as? [String: Any])
}
