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
    let text = try #require(String(data: encoded, encoding: .utf8))

    #expect(text.contains("name"))
    #expect(text.contains("equipment") == false)
}
