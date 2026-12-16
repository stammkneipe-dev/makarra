import Foundation
import Testing
@testable import Makarra

private let squatJSON = #"""
{"id":"barbell-squat","user_id":null,"name":"Barbell Squat","muscle_group":"legs","kind":"strength",
 "video_url":"https://www.youtube.com/watch?v=x","name_de":"Kniebeuge mit Langhantel",
 "instructions":["Stand under the bar.","Squat down."],"instructions_de":["Stell dich unter die Stange.","Geh in die Hocke."],
 "image_count":2,"created_at":"2026-12-01T00:00:00.000Z"}
"""#

private let customJSON = #"""
{"id":"c-1","user_id":"u-1","name":"Landmine Press","muscle_group":"shoulders","kind":"strength","video_url":null,
 "name_de":null,"instructions":[],"instructions_de":[],"image_count":0,"created_at":"2026-12-01T00:00:00.000Z"}
"""#

private let squatSpanishJSON = #"""
{"id":"barbell-squat","user_id":null,"name":"Barbell Squat","muscle_group":"legs","kind":"strength",
 "video_url":null,"name_de":"Kniebeuge mit Langhantel",
 "instructions":["Stand under the bar.","Squat down."],"instructions_de":["Stell dich unter die Stange.","Geh in die Hocke."],
 "image_count":2,"created_at":"2026-12-01T00:00:00.000Z",
 "display_name":"Sentadilla con barra","display_instructions":["Ponte bajo la barra.","Baja en sentadilla."]}
"""#

private func exercise(_ json: String) throws -> Exercise {
    try MakarraJSON.decode(Exercise.self, from: Data(json.utf8))
}

struct ExerciseHowToTests {
    @Test func showsTheGermanNameAndFallsBackToTheEnglishOne() throws {
        #expect(try exercise(squatJSON).displayName == "Kniebeuge mit Langhantel")
        #expect(try exercise(customJSON).displayName == "Landmine Press")
    }

    /// ADR-019: the Worker's display_name wins; a Worker without it keeps the German name.
    @Test func prefersTheWorkersNameForTheAppLanguage() throws {
        let spanish = try exercise(squatSpanishJSON)
        #expect(spanish.displayName == "Sentadilla con barra")
        let howTo = ExerciseHowTo(exercise: spanish)
        // Selected app language and English only; German and other translations never appear.
        #expect(howTo.languages(appLanguage: "es") == [.local, .english])
        #expect(howTo.languages(appLanguage: "de") == [.german, .english])
        #expect(howTo.languages(appLanguage: "en") == [.english])
        #expect(howTo.preferredSteps(in: .local, appLanguage: "es")?.steps.first == "Ponte bajo la barra.")
        #expect(howTo.preferredSteps(in: .local, appLanguage: "de")?.steps.first == "Stell dich unter die Stange.")
        #expect(howTo.preferredSteps(in: .german, appLanguage: "es")?.language == .local)
        #expect(ExerciseHowTo(exercise: try exercise(squatJSON)).languages(appLanguage: "de") == [.german, .english])
    }

    @Test func buildsOneCdnUrlPerImage() throws {
        let urls = ExerciseHowTo(exercise: try exercise(squatJSON)).imageURLs.map(\.absoluteString)
        #expect(urls == [
            "https://images.makarra.stammkneipe.dev/barbell-squat/0.jpg",
            "https://images.makarra.stammkneipe.dev/barbell-squat/1.jpg",
        ])
        #expect(ExerciseHowTo(exercise: try exercise(customJSON)).imageURLs.isEmpty)
    }

    @Test func togglesBetweenGermanAndEnglishSteps() throws {
        let howTo = ExerciseHowTo(exercise: try exercise(squatJSON))
        #expect(howTo.languages(appLanguage: "de") == [.german, .english])
        #expect(howTo.preferredSteps(in: .german)?.steps.first == "Stell dich unter die Stange.")
        #expect(howTo.preferredSteps(in: .english)?.steps.first == "Stand under the bar.")
        #expect(ExerciseHowTo(exercise: try exercise(customJSON)).preferredSteps(in: .german) == nil)
    }

    @Test func alternatesFramesAndHoldsOneWithASingleImage() {
        let start = Date(timeIntervalSinceReferenceDate: 0)
        let next = start.addingTimeInterval(ExerciseHowTo.frameSeconds)
        #expect(ExerciseHowTo.frame(at: start, count: 2) == 0)
        #expect(ExerciseHowTo.frame(at: next, count: 2) == 1)
        #expect(ExerciseHowTo.frame(at: next.addingTimeInterval(ExerciseHowTo.frameSeconds), count: 2) == 0)
        #expect(ExerciseHowTo.frame(at: next, count: 1) == 0)
    }

    @Test func rejectsAnExerciseWithoutTheNewFields() {
        let old = #"{"id":"x","user_id":null,"name":"X","muscle_group":"legs","kind":"strength","video_url":null,"created_at":"2026-12-01T00:00:00.000Z"}"#
        #expect(throws: MalformedPayload.self) { try MakarraJSON.decode(Exercise.self, from: Data(old.utf8)) }
    }
}
