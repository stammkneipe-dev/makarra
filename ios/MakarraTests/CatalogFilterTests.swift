import Foundation
import Testing
@testable import Makarra

private func summary(
    _ id: String,
    muscleGroup: String = "chest",
    equipment: String? = "barbell",
    equipmentFree: Bool? = false,
    name: String = "Bankdrücken"
) throws -> ExerciseSummary {
    let equipmentJSON = equipment.map { "\"\($0)\"" } ?? "null"
    let freeJSON = equipmentFree.map { $0 ? "true" : "false" } ?? ""
    let freeField = freeJSON.isEmpty ? "" : ",\"equipment_free\":\(freeJSON)"
    let json = #"{"id":"\#(id)","user_id":null,"name":"\#(name)","muscle_group":"\#(muscleGroup)","kind":"strength","video_url":null,"name_de":null,"image_count":0,"created_at":"2026-12-01T00:00:00.000Z","muscles":[{"muscle":"chest","role":"primary"}],"equipment":\#(equipmentJSON)\#(freeField),"notes":null,"archived_at":null,"measure":"reps","display_name":"\#(name)"}"#
    return try MakarraJSON.decode(ExerciseSummary.self, from: Data(json.utf8))
}

struct CatalogFilterDecodingTests {
    @Test func equipmentFreeIsOnlyTrueWhenTheWorkerSaysSo() throws {
        #expect(try summary("free", equipmentFree: true).equipmentFree == true)
        #expect(try summary("false", equipmentFree: false).equipmentFree == false)
        #expect(try summary("missing", equipmentFree: nil).equipmentFree == nil)
        #expect(try summary("bodyweight-false", equipment: "bodyweight", equipmentFree: false).equipmentFree == false)
    }

    @Test func oldSummariesHaveNoEquipmentFreeAndFullExercisesNeverGuess() throws {
        let row = try summary("old", equipmentFree: nil)
        #expect(row.equipmentFree == nil)
        let full = try MakarraJSON.decode(Exercise.self, from: Data(ownExerciseJSON(id: "own", name: "Alt", extra: "").utf8))
        #expect(full.equipmentFree == nil)
    }
}

struct ExerciseCatalogFilterTests {
    @Test func ohneGeraeteNeedsExplicitTrueAndNeverBodyweightNullOrUnknown() throws {
        var filter = ExerciseCatalogFilter()
        filter.toggleEquipment(.equipmentFree)

        let free = try summary("push-up", equipment: "bodyweight", equipmentFree: true)
        let needingGear = try summary("bench-dips", equipment: "bodyweight", equipmentFree: false)
        let missing = try summary("missing", equipment: nil, equipmentFree: nil)
        let unknown = try summary("unknown", equipment: "sled", equipmentFree: nil)
        let barbell = try summary("bench", equipment: "barbell", equipmentFree: false)

        #expect(filter.matches(free))
        #expect(!filter.matches(needingGear))
        #expect(!filter.matches(missing))
        #expect(!filter.matches(unknown))
        #expect(!filter.matches(barbell))
    }

    @Test func equipmentChoicesExcludeMissingAndUnknownValues() throws {
        let dumbbell = try summary("bell", equipment: "dumbbell", equipmentFree: false)
        let barbell = try summary("bar", equipment: "barbell", equipmentFree: false)
        let missing = try summary("missing", equipment: nil, equipmentFree: nil)
        let unknown = try summary("unknown", equipment: "sled", equipmentFree: nil)

        var filter = ExerciseCatalogFilter()
        filter.toggleEquipment(.dumbbell)
        #expect(filter.matches(dumbbell))
        #expect(!filter.matches(barbell))
        #expect(!filter.matches(missing))
        #expect(!filter.matches(unknown))

        filter.toggleEquipment(.barbell)
        #expect(filter.matches(dumbbell))
        #expect(filter.matches(barbell))
        #expect(!filter.matches(missing))
    }

    @Test func orWithinCategoryAndAcrossCategories() throws {
        let chestFree = try summary("push-up", muscleGroup: "chest", equipment: "bodyweight", equipmentFree: true)
        let coreFree = try summary("plank", muscleGroup: "core", equipment: "bodyweight", equipmentFree: true)
        let backFree = try summary("back-ext", muscleGroup: "back", equipment: "bodyweight", equipmentFree: true)
        let chestGear = try summary("bell-press", muscleGroup: "chest", equipment: "dumbbell", equipmentFree: false)
        let coreGear = try summary("cable-crunch", muscleGroup: "core", equipment: "cable", equipmentFree: false)

        var muscles = ExerciseCatalogFilter()
        muscles.toggleMuscle(.chest)
        muscles.toggleMuscle(.core)
        #expect(muscles.matches(chestFree))
        #expect(muscles.matches(coreFree))
        #expect(!muscles.matches(backFree))
        #expect(muscles.matches(chestGear))
        #expect(muscles.matches(coreGear))

        var combined = ExerciseCatalogFilter()
        combined.toggleEquipment(.equipmentFree)
        combined.toggleEquipment(.dumbbell)
        combined.toggleMuscle(.chest)
        combined.toggleMuscle(.core)
        #expect(combined.matches(chestFree))
        #expect(combined.matches(coreFree))
        #expect(combined.matches(chestGear))
        #expect(!combined.matches(coreGear))
        #expect(!combined.matches(backFree))
    }

    @Test func clearResetsBothAndKeepsSearchSeparate() throws {
        var filter = ExerciseCatalogFilter()
        filter.toggleEquipment(.equipmentFree)
        filter.toggleMuscle(.core)
        #expect(filter.isActive)

        filter.clear()
        #expect(!filter.isActive)
        #expect(filter.equipment.isEmpty)
        #expect(filter.muscles.isEmpty)
    }

    @Test func homeShortcutIsATemporaryEquipmentFilter() throws {
        var filter = ExerciseCatalogFilter()
        filter.toggleMuscle(.chest)
        filter.applyHomeShortcut(equipmentFreeAvailable: true)
        #expect(filter.isHomeShortcutActive)
        #expect(filter.equipment == [.equipmentFree])
        #expect(filter.muscles == [.chest])

        filter.applyHomeShortcut(equipmentFreeAvailable: true)
        #expect(!filter.isHomeShortcutActive)
        #expect(filter.equipment.isEmpty)
        #expect(filter.muscles == [.chest])
    }

    @Test func homeShortcutAndEquipmentFreeStayOffWithoutTheServerField() throws {
        var filter = ExerciseCatalogFilter()
        filter.applyHomeShortcut(equipmentFreeAvailable: false)
        #expect(filter.equipment.isEmpty)
        #expect(!filter.isActive)
    }

    @Test func combinedFiltersKeepTheMultilingualSearch() throws {
        let rows = [
            try summary("bench", muscleGroup: "chest", equipment: "barbell", equipmentFree: false, name: "Bankdrücken"),
            try summary("incline", muscleGroup: "chest", equipment: "dumbbell", equipmentFree: false, name: "Schrägbankdrücken"),
            try summary("push-up", muscleGroup: "chest", equipment: "bodyweight", equipmentFree: true, name: "Liegestütz"),
        ]
        var filter = ExerciseCatalogFilter()
        filter.toggleEquipment(.equipmentFree)
        let filtered = ExerciseSearch.filter(filter.filter(rows), query: "liegestuetz")
        #expect(filtered.map(\.id) == ["push-up"])

        filter.toggleEquipment(.dumbbell)
        filter.toggleEquipment(.barbell)
        let combined = ExerciseSearch.filter(filter.filter(rows), query: "bank drücken")
        #expect(combined.map(\.id) == ["bench", "incline"])
    }
}