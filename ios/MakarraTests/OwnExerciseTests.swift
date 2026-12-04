import Foundation
import Testing
@testable import Makarra

private func decoded(_ json: String) throws -> Exercise {
    try MakarraJSON.decode(Exercise.self, from: Data(json.utf8))
}

private func body(_ endpoint: Endpoint<Exercise>) -> String {
    String(decoding: endpoint.body ?? Data(), as: UTF8.self)
}

struct OwnExerciseTests {
    @Test func ownExercisesComeFirstAndArchivedOnesStayOut() throws {
        let archived = #","archived_at":"2026-12-02T10:00:00.000Z""#
        let list = [
            try decoded(ownExerciseJSON(id: "squat", name: "Squat", userID: nil, extra: "")),
            try decoded(ownExerciseJSON(id: "row", name: "Rowing", userID: nil, kind: "cardio", extra: "")),
            try decoded(ownExerciseJSON(id: "o-1", name: "Brustpresse")),
            try decoded(ownExerciseJSON(id: "o-2", name: "Alt", extra: archived)),
        ]
        let groups = ExerciseCatalog.groups(list)
        #expect(groups.map(\.title) == ["Eigene", "Ausdauer", "Kraft"])
        #expect(groups.map { $0.exercises.map(\.id) } == [["o-1"], ["row"], ["squat"]])
    }

    @Test func searchFindsOwnNames() throws {
        let own = try decoded(ownExerciseJSON(id: "o-1", name: "Brustpresse Studio"))
        #expect(ExerciseSearch.filter([own], query: "brustpresse").map(\.id) == ["o-1"])
    }

    @Test func aStrengthDraftNeedsNameAndMuscle() {
        var draft = OwnExerciseDraft(name: "  ")
        #expect(!draft.canSave)
        draft.name = "Brustpresse"
        #expect(!draft.canSave)
        draft.muscle = .chest
        #expect(draft.canSave)
        #expect(OwnExerciseDraft(name: "Laufband Studio", kind: .cardio).canSave)
    }

    @Test func createSendsThePrimaryMuscleAndNoGroup() throws {
        var draft = OwnExerciseDraft(name: " Brustpresse ")
        draft.muscle = .chest
        draft.equipment = .machine
        #expect(body(try .createExercise(draft))
            == #"{"equipment":"machine","kind":"strength","measure":"reps","muscles":[{"muscle":"chest","role":"primary"}],"name":"Brustpresse","notes":null}"#)
        #expect(body(try .createExercise(OwnExerciseDraft(name: "Rad", kind: .cardio)))
            == #"{"equipment":null,"kind":"cardio","name":"Rad","notes":null}"#)
    }

    /// ADR-016: a hold like a wall sit is created with measure time; cardio never sends it.
    @Test func aTimeExerciseSendsItsMeasure() throws {
        var draft = OwnExerciseDraft(name: "Wandsitzen")
        draft.muscle = .quads
        draft.measure = .time
        #expect(body(try .createExercise(draft)).contains(#""measure":"time""#))
        #expect(body(try .updateExercise(id: "o-1", .details(draft))).contains(#""measure":"time""#))
        var cardio = OwnExerciseDraft(name: "Rad", kind: .cardio)
        cardio.measure = .time
        #expect(!body(try .createExercise(cardio)).contains("measure"))
    }

    @Test func archiveSendsOneField() throws {
        #expect(body(try .updateExercise(id: "o-1", .archived(true))) == #"{"archived":true}"#)
        var draft = OwnExerciseDraft(name: "Rudern")
        draft.muscle = .back
        draft.notes = "Stufe 3"
        #expect(!body(try .updateExercise(id: "o-1", .details(draft))).contains("kind"))
    }

    @Test func captionNamesMuscleAndEquipment() throws {
        let exercise = try decoded(ownExerciseJSON(id: "o-1", name: "Brustpresse"))
        #expect(ExerciseCaption.text(exercise) == "Brust · Maschine")
        let old = try decoded(ownExerciseJSON(id: "o-2", name: "Alt", extra: ""))
        #expect(ExerciseCaption.text(old) == "Brust")
    }
}
