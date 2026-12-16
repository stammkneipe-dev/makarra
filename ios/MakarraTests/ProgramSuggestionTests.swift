import Foundation
import Testing
@testable import Makarra

struct ProgramSuggestionTests {
    private typealias A = ProgramAnswers

    private static let table: [(A.Equipment, A.Experience, A.Frequency, String)] = {
        var rows: [(A.Equipment, A.Experience, A.Frequency, String)] = []
        for experience in A.Experience.allCases {
            rows += [
                (.dumbbells, experience, .one, ProgramSuggestion.dumbbells1),
                (.dumbbells, experience, .two, ProgramSuggestion.dumbbells2),
                (.dumbbells, experience, .three, ProgramSuggestion.dumbbells),
                (.dumbbells, experience, .four, ProgramSuggestion.dumbbells),
                (.dumbbells, experience, .fiveToSix, ProgramSuggestion.dumbbells),
                (.gym, experience, .one, ProgramSuggestion.fullBody1),
                (.gym, experience, .two, ProgramSuggestion.fullBody2),
            ]
        }
        rows += [
            (.gym, .new, .three, ProgramSuggestion.fullBody),
            (.gym, .new, .four, ProgramSuggestion.fullBody),
            (.gym, .new, .fiveToSix, ProgramSuggestion.fullBody),
            (.gym, .underAYear, .three, ProgramSuggestion.fullBody),
            (.gym, .underAYear, .four, ProgramSuggestion.upperLower),
            (.gym, .underAYear, .fiveToSix, ProgramSuggestion.upperLower),
            (.gym, .overAYear, .three, ProgramSuggestion.pushPullLegs3),
            (.gym, .overAYear, .four, ProgramSuggestion.upperLower),
            (.gym, .overAYear, .fiveToSix, ProgramSuggestion.pushPullLegs6),
        ]
        return rows
    }()

    @Test func coversEveryRowOfTheTable() {
        #expect(Self.table.count == 30)
        for (equipment, experience, frequency, expected) in Self.table {
            let answers = A(frequency: frequency, experience: experience, equipment: equipment)
            #expect(ProgramSuggestion.bestID(answers) == expected, "\(equipment) \(experience) \(frequency)")
        }
    }

    @Test func pickReturnsTheOthersWithoutTheBest() throws {
        let programs = try MakarraJSON.decode(ProgramList.self, from: Data(builtinProgramsJSON.utf8)).programs
        let pick = try #require(ProgramSuggestion.pick(A(), programs: programs))
        #expect(pick.best.id == ProgramSuggestion.fullBody)
        #expect(pick.others.isEmpty)
        // Only one built-in in the fixture: an unknown suggestion falls back to it.
        let other = try #require(ProgramSuggestion.pick(A(frequency: .four, experience: .overAYear, equipment: .gym), programs: programs))
        #expect(other.best.id == ProgramSuggestion.fullBody)
        #expect(ProgramSuggestion.pick(A(), programs: []) == nil)
    }
}

struct ProgramComposerDraftTests {
    @Test func needsATitleAndOneToSevenTemplates() throws {
        var draft = ProgramComposerDraft(requestID: "app-c")
        #expect(!draft.canSave)
        draft.title = "  Mein Plan "
        #expect(!draft.canSave)
        let templates = try MakarraJSON.decode(TemplateList.self, from: Data(#"{"templates":[{"id":"t1","client_request_id":null,"title":"Beine","notes":null,"weekdays":[],"weights":"fixed","paused":false,"exercises":[],"created_at":"2026-12-02T12:00:00.000Z","updated_at":"2026-12-02T12:00:00.000Z"}]}"#.utf8)).templates
        draft.templates = templates
        let body = try #require(draft.body)
        #expect(body.title == "Mein Plan")
        #expect(body.deloadWeek == nil)
        #expect(body.workouts == [.init(title: "Beine", templateID: "t1")])
        draft.templates = Array(repeating: templates[0], count: 8)
        #expect(!draft.canSave)
    }

    @Test func deloadWeekMustFitTheWeeks() {
        var draft = ProgramComposerDraft(requestID: "app-c")
        draft.title = "X"
        draft.hasDeload = true
        draft.weeks = 4
        draft.deloadWeek = 5
        #expect(!draft.canSave)
    }
}
