import Foundation
import Testing
@testable import Makarra

private func decode<T: Decodable>(_ type: T.Type, _ json: String) throws -> T {
    try MakarraJSON.decode(type, from: Data(json.utf8))
}

private func entry(display: String?) -> String {
    let field = display.map { #","exercise_display_name":"\#($0)""# } ?? ""
    return #"{"id":"e1","exercise_id":"barbell-squat","exercise_name":"Barbell Squat","exercise_name_de":"Kniebeuge mit Langhantel"\#(field),"position":1,"notes":null,"sets":[]}"#
}

private func spanishSquat() throws -> Exercise {
    let json = #"{"id":"barbell-squat","user_id":null,"name":"Barbell Squat","muscle_group":"legs","kind":"strength","video_url":null,"name_de":"Kniebeuge mit Langhantel","instructions":[],"instructions_de":[],"image_count":0,"created_at":"2026-12-01T00:00:00.000Z","display_name":"Sentadilla con barra","display_instructions":[]}"#
    return try MakarraJSON.decode(Exercise.self, from: Data(json.utf8))
}

struct ExerciseNameTests {
    /// ADR-019: the Worker's name wins; without it German only in German, else English.
    @Test func fallsBackFromDisplayToGermanInGermanToEnglish() {
        #expect(ExerciseName.shown(display: "Sentadilla", german: "Kniebeuge", english: "Squat", language: "de") == "Sentadilla")
        #expect(ExerciseName.shown(display: nil, german: "Kniebeuge", english: "Squat", language: "de") == "Kniebeuge")
        #expect(ExerciseName.shown(display: nil, german: "Kniebeuge", english: "Squat", language: "es") == "Squat")
        #expect(ExerciseName.shown(display: nil, german: "Kniebeuge", english: "Squat", language: "en") == "Squat")
        #expect(ExerciseName.shown(display: nil, german: nil, english: "Squat", language: "de") == "Squat")
    }

    @Test func decodesExerciseDisplayNameOnEveryEntryAndToleratesItsAbsence() throws {
        let spanish = entry(display: "Sentadilla con barra")
        #expect(try decode(WorkoutExercise.self, spanish).displayName == "Sentadilla con barra")
        #expect(try decode(TemplateExercise.self, spanish).exerciseDisplayName == "Sentadilla con barra")
        #expect(try decode(WorkoutExercise.self, entry(display: nil)).exerciseDisplayName == nil)
        // The test scheme runs in German (#52).
        #expect(try decode(WorkoutExercise.self, entry(display: nil)).displayName == "Kniebeuge mit Langhantel")
    }

    @Test func showsTheProgramsTitlesInTheAppLanguage() throws {
        let english = builtinProgramsJSON
            .replacingOccurrences(of: #""title":"Ganzkörper Einsteiger","#, with: #""title":"Ganzkörper Einsteiger","display_title":"Full Body Beginner","display_description":"Two full-body workouts.","#)
            .replacingOccurrences(of: #""title":"Ganzkörper A","#, with: #""title":"Ganzkörper A","display_title":"Full Body A","#)
        let program = try #require(try decode(ProgramList.self, english).programs.first)
        #expect(program.shownTitle == "Full Body Beginner")
        #expect(program.shownDescription == "Two full-body workouts.")
        #expect(program.workouts.map(\.shownTitle) == ["Full Body A", "Ganzkörper B"])
        let old = try #require(try decode(ProgramList.self, builtinProgramsJSON).programs.first)
        #expect(old.shownTitle == "Ganzkörper Einsteiger")
    }

    @Test func searchFindsTheSpanishNameAndKeepsGermanAndEnglish() throws {
        let squat = try spanishSquat()
        #expect(ExerciseSearch.matches(squat, query: "Sentadilla"))
        #expect(ExerciseSearch.matches(squat, query: "sentadilla barra"))
        #expect(ExerciseSearch.matches(squat, query: "kniebeuge"))
        #expect(ExerciseSearch.matches(squat, query: "barbell squat"))
        #expect(!ExerciseSearch.matches(squat, query: "press de banca"))
    }

    @Test func catalogExerciseUsesExerciseNameFallbackAndSubtitle() throws {
        let json = #"{"id":"barbell-squat","user_id":null,"name":"Barbell Squat","muscle_group":"legs","kind":"strength","video_url":null,"name_de":"Kniebeuge mit Langhantel","instructions":[],"instructions_de":[],"image_count":0,"created_at":"2026-12-01T00:00:00.000Z"}"#
        let legacy = try decode(Exercise.self, json)
        #expect(legacy.displayName(in: "de") == "Kniebeuge mit Langhantel")
        #expect(legacy.displayName(in: "en") == "Barbell Squat")
        #expect(legacy.displayName(in: "es") == "Barbell Squat")
        #expect(legacy.displayName(in: "pt") == "Barbell Squat")
        #expect(legacy.displayName(in: "uk") == "Barbell Squat")
        #expect(legacy.displayName(in: "ar") == "Barbell Squat")
        #expect(ExerciseName.englishSubtitle(for: "Barbell Squat", english: "Barbell Squat") == nil)
        #expect(ExerciseName.englishSubtitle(for: "Sentadilla con barra", english: "Barbell Squat") == "Barbell Squat")
    }
}
