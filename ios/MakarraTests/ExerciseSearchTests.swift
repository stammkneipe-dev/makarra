import Foundation
import Testing
@testable import Makarra

private func exercise(_ id: String, _ name: String, _ nameDE: String?) throws -> Exercise {
    let german = nameDE.map { "\"\($0)\"" } ?? "null"
    let json = #"{"id":"\#(id)","user_id":null,"name":"\#(name)","muscle_group":"shoulders","kind":"strength","video_url":null,"name_de":\#(german),"instructions":[],"instructions_de":[],"image_count":0,"created_at":"2026-12-01T00:00:00.000Z"}"#
    return try MakarraJSON.decode(Exercise.self, from: Data(json.utf8))
}

private func catalog() throws -> [Exercise] {
    [
        try exercise("side-lateral-raise", "Side Lateral Raise", "Seitheben mit Kurzhanteln"),
        try exercise("cable-seated-lateral-raise", "Cable Seated Lateral Raise", "Kabelzug-Seitheben sitzend"),
        try exercise("barbell-bench-press-medium-grip", "Barbell Bench Press - Medium Grip", "Bankdrücken mit Langhantel, mittlerer Griff"),
        try exercise("pullups", "Pullups", "Klimmzüge"),
        try exercise("barbell-squat", "Barbell Squat", "Kniebeuge mit Langhantel"),
        try exercise("c-1", "Landmine Press", nil),
    ]
}

private func ids(_ query: String) throws -> [String] {
    ExerciseSearch.filter(try catalog(), query: query).map(\.id)
}

struct ExerciseSearchTests {
    @Test func findsSeitenhebenAlthoughTheCatalogSaysSeitheben() throws {
        #expect(try ids("Seitenheben") == ["side-lateral-raise", "cable-seated-lateral-raise"])
        #expect(try ids("seitheben") == ["side-lateral-raise", "cable-seated-lateral-raise"])
    }

    @Test func matchesWordsInAnyOrderAndInsideCompounds() throws {
        #expect(try ids("kurzhantel seitheben") == ["side-lateral-raise"])
        #expect(try ids("seitheben kabel") == ["cable-seated-lateral-raise"])
        #expect(try ids("bank drücken") == ["barbell-bench-press-medium-grip"])
    }

    @Test func ignoresUmlautsCaseAndPunctuation() throws {
        #expect(try ids("bankdruecken") == ["barbell-bench-press-medium-grip"])
        #expect(try ids("KLIMMZUG") == ["pullups"])
        #expect(try ids("kniebeugen") == ["barbell-squat"])
    }

    @Test func stillFindsEnglishNamesAndCustomExercises() throws {
        #expect(try ids("lateral raise") == ["side-lateral-raise", "cable-seated-lateral-raise"])
        #expect(try ids("landmine") == ["c-1"])
        #expect(try ids("   ").count == 6)
    }
}
