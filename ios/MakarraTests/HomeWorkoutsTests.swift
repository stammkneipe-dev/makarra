import Foundation
import Testing
@testable import Makarra

/// ADR-037: categories, equipment needs, ready workouts and the home suggestion.
struct HomeWorkoutsTests {
    private func decode<T: Decodable>(_ type: T.Type, _ json: String) throws -> T {
        try MakarraJSON.decode(type, from: Data(json.utf8))
    }

    private static let homeProgramJSON = builtinProgramsJSON
        .replacingOccurrences(of: #""id":"ganzkoerper-einsteiger-3","#, with: #""id":"zuhause-ganzkoerper-3","#)
        .replacingOccurrences(of: #""equipment":"gym""#, with: #""equipment":"home","categories":["home","full_body","levitation"],"requires":[]"#)
        .replacingOccurrences(of: #""title":"Ganzkörper A","#, with: #""title":"Ganzkörper A","estimated_minutes":30,"#)
        .replacingOccurrences(of: #""title":"Ganzkörper B","#, with: #""title":"Ganzkörper B","estimated_minutes":35,"#)

    private static let readyJSON = #"""
    {"ready_workouts":[
     {"id":"zuhause-core-10","title":"Core 10 min","description":null,"display_title":"Core 10 min","display_description":null,"categories":["core","home"],"requires":[],"estimated_minutes":10,
      "exercises":[{"id":"c1","exercise_id":"plank","exercise_name":"Plank","exercise_name_de":"Unterarmstütz","exercise_display_name":"Unterarmstütz","exercise_measure":"time","exercise_equipment":"bodyweight","position":1,"sets":2,"reps":1,"rest_seconds":60,"duration_s":30}]},
     {"id":"zuhause-band-15","title":"Band 15 min","description":null,"display_title":"Band 15 min","display_description":null,"categories":["home","upper_body"],"requires":["band"],"estimated_minutes":15,"exercises":[]},
     {"id":"future","title":"Neu","description":null,"display_title":"Neu","display_description":null,"categories":["yoga"],"requires":["trx"],"estimated_minutes":20,"exercises":[]}
    ]}
    """#

    @Test func oldProgramPayloadDecodesWithoutTheNewFields() throws {
        let program = try #require(try decode(ProgramList.self, builtinProgramsJSON).programs.first)
        #expect(program.categoriesRaw.isEmpty)
        #expect(program.requires == nil)
        #expect(program.estimatedMinutes == nil)
        #expect(program.section == .gym)
        #expect(EquipmentChoice.owned([]).fits(program.requires))
    }

    @Test func newProgramPayloadDecodesHomeAndIgnoresUnknownCategories() throws {
        let program = try #require(try decode(ProgramList.self, Self.homeProgramJSON).programs.first)
        #expect(program.equipment == .home)
        #expect(program.section == .home)
        #expect(WorkoutCategory.known(program.categoriesRaw) == [.home, .fullBody])
        #expect(program.requires == [])
        #expect(program.estimatedMinutes == 35)
    }

    @Test func readyWorkoutsDecodeAndUnknownValuesStaySafe() throws {
        let list = try decode(ReadyWorkoutList.self, Self.readyJSON).readyWorkouts
        #expect(list.map(\.id) == ["zuhause-core-10", "zuhause-band-15", "future"])
        #expect(list[0].section == .core)
        #expect(list[0].exercises.first?.durationS == 30)
        #expect(list[2].section == nil)
        // An unknown equipment id is "other", so no home filter ever shows it.
        #expect(list[2].requires == [.other])
        #expect(!EquipmentChoice.owned([.band, .kettlebell, .dumbbells]).fits(list[2].requires))
    }

    @Test func filterIsASubsetCheck() {
        let bodyweight = EquipmentChoice.owned([])
        #expect(bodyweight.fits([]))
        #expect(!bodyweight.fits([.band]))
        let band = EquipmentChoice.owned([.band])
        #expect(band.fits([.band]))
        #expect(!band.fits([.band, .kettlebell]))
        let home = EquipmentChoice.owned([.band, .kettlebell])
        #expect(home.fits([.band, .kettlebell]))
        #expect(!home.fits([.dumbbell]))
        #expect(EquipmentChoice.owned([.dumbbells]).fits([.dumbbell]))
        #expect(!EquipmentChoice.owned([.dumbbells]).fits([.dumbbell, .kettlebell]))
        #expect(EquipmentChoice.owned([.gym]).fits([.barbell, .cable, .machine, .other]))
        #expect(EquipmentChoice.unset.fits([.barbell]))
    }

    @Test func preferenceRoundTripsAndKeepsUnsetApart() {
        for choice in [EquipmentChoice.unset, .owned([]), .owned([.band, .gym])] {
            #expect(EquipmentPreference.choice(raw: EquipmentPreference.raw(choice)) == choice)
        }
        #expect(EquipmentPreference.raw(.owned([])) == "")
        #expect(EquipmentChoice.unset.toggling(.band) == .owned([.band]))
        #expect(EquipmentChoice.owned([.band]).toggling(.band) == .owned([]))
    }

    @Test func onboardingAnswerSetsTheDefault() {
        #expect(EquipmentChoice(.home) == .owned([]))
        #expect(EquipmentChoice(.dumbbells) == .owned([.dumbbells]))
        #expect(EquipmentChoice(.gym) == .owned([.gym]))
    }

    @Test func homeAnswerSuggestsTheHomeProgramByFrequency() throws {
        typealias A = ProgramAnswers
        for experience in A.Experience.allCases {
            #expect(ProgramSuggestion.bestID(A(frequency: .one, experience: experience, equipment: .home)) == ProgramSuggestion.home1)
            #expect(ProgramSuggestion.bestID(A(frequency: .two, experience: experience, equipment: .home)) == ProgramSuggestion.home2)
            for frequency in [A.Frequency.three, .four, .fiveToSix] {
                #expect(ProgramSuggestion.bestID(A(frequency: frequency, experience: experience, equipment: .home)) == ProgramSuggestion.home3)
            }
        }
        let programs = try decode(ProgramList.self, Self.homeProgramJSON).programs
            + decode(ProgramList.self, builtinProgramsJSON).programs
        let pick = try #require(ProgramSuggestion.pick(A(frequency: .three, experience: .new, equipment: .home), programs: programs))
        #expect(pick.best.id == ProgramSuggestion.home3)
    }

    @Test func sectionsFollowTheAppOrder() {
        struct Item: Identifiable { let id: String; let section: WorkoutCategory? }
        let items = [
            Item(id: "core", section: .core), Item(id: "db", section: .dumbbells), Item(id: "none", section: nil),
            Item(id: "home", section: .home), Item(id: "gym", section: .gym), Item(id: "legs", section: .lowerBody),
            Item(id: "home2", section: .home),
        ]
        let sections = CategorySections.group(items, by: \.section)
        #expect(sections.map(\.category) == [.gym, .home, .dumbbells, .lowerBody, .core])
        #expect(sections[1].items.map(\.id) == ["home", "home2"])
    }
}
