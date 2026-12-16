import Foundation
import Testing
@testable import Makarra

/// Issue #52: every catalog key has English, Spanish, Portuguese, Ukrainian and Arabic. Keys still
/// waiting for a translator are listed in ios/i18n-pending.json; scripts/i18n-import.mjs removes
/// them as translations arrive, and a new key outside that list fails here until it is translated
/// (or exported again).
@Suite("String Catalogs: de, en, es, pt, uk, ar")
struct LocalizationTests {
    static let catalogs = [
        "Shared/Localizable.xcstrings",
        "Makarra/Resources/AppShortcuts.xcstrings",
        "Makarra/Support/InfoPlist.xcstrings",
        "MakarraWatch/Support/InfoPlist.xcstrings",
    ]
    static let languages = ["en", "es", "pt", "uk", "ar"]

    private static let ios = URL(filePath: #filePath).deletingLastPathComponent().deletingLastPathComponent()

    private static func json(_ path: String) throws -> [String: Any] {
        let data = try Data(contentsOf: ios.appending(path: path))
        return try #require(JSONSerialization.jsonObject(with: data) as? [String: Any])
    }

    private static func strings(_ catalog: String) throws -> [String: [String: Any]] {
        try #require(json(catalog)["strings"] as? [String: [String: Any]])
    }

    private static func pending(_ catalog: String) throws -> Set<String> {
        let all = try #require(json("i18n-pending.json") as? [String: [String]])
        return Set(all[catalog] ?? [])
    }

    private static func unitDone(_ unit: Any?) -> Bool {
        guard let unit = unit as? [String: Any] else { return false }
        return unit["state"] as? String == "translated" && (unit["value"] as? String)?.isEmpty == false
    }

    /// A plain string, every plural form, or a non-empty phrase list, all in state translated.
    static func translated(_ entry: [String: Any], _ language: String) -> Bool {
        guard let localization = (entry["localizations"] as? [String: Any])?[language] as? [String: Any] else { return false }
        if let set = localization["stringSet"] as? [String: Any] {
            return set["state"] as? String == "translated" && (set["values"] as? [String])?.isEmpty == false
        }
        if let plural = (localization["variations"] as? [String: Any])?["plural"] as? [String: [String: Any]] {
            return !plural.isEmpty && plural.values.allSatisfy { unitDone($0["stringUnit"]) }
        }
        return unitDone(localization["stringUnit"])
    }

    @Test(arguments: catalogs)
    func germanIsTheSourceLanguage(catalog: String) throws {
        #expect(try Self.json(catalog)["sourceLanguage"] as? String == "de")
    }

    @Test(arguments: catalogs)
    func everyKeyHasEveryLanguage(catalog: String) throws {
        let pending = try Self.pending(catalog)
        for (key, entry) in try Self.strings(catalog) where entry["shouldTranslate"] as? Bool != false {
            for language in Self.languages where !Self.translated(entry, language) {
                #expect(pending.contains(key), "\(catalog): \"\(key)\" has no \(language); translate it (scripts/i18n-export.mjs)")
            }
        }
    }

    /// The allowlist only shrinks: a key that is translated or gone must leave it.
    @Test(arguments: catalogs)
    func pendingListsOnlyUntranslatedKeys(catalog: String) throws {
        let strings = try Self.strings(catalog)
        for key in try Self.pending(catalog) {
            let entry = try #require(strings[key], "\(catalog): pending key \"\(key)\" is not in the catalog")
            #expect(!Self.languages.allSatisfy { Self.translated(entry, $0) }, "\(catalog): \"\(key)\" is translated; run scripts/i18n-import.mjs")
        }
    }

    @Test func bundleShipsTheGermanSource() {
        #expect(Bundle.main.developmentLocalization == "de")
        #expect(Bundle.main.localizations.contains("de"))
    }

    /// Guideline 5.1.1(iv): the button before the Health sheet stays Continue / Weiter / Continuar.
    @Test func healthPermissionButtonIsNeutral() throws {
        let strings = try Self.strings("Shared/Localizable.xcstrings")
        #expect(strings["Mit Apple Health verbinden"] == nil)
        let entry = try #require(strings["health.permission.continue"])
        #expect(try Self.unitValue(entry, "de") == "Weiter")
        #expect(try Self.unitValue(entry, "en") == "Continue")
        #expect(try Self.unitValue(entry, "es") == "Continuar")
    }

    private static func unitValue(_ entry: [String: Any], _ language: String) throws -> String {
        let localization = try #require((entry["localizations"] as? [String: Any])?[language] as? [String: Any])
        let unit = try #require(localization["stringUnit"] as? [String: Any])
        return try #require(unit["value"] as? String)
    }
}

/// Day names follow the device language; the API format stays YYYY-MM-DD.
@Suite("CalendarDate names in en and es")
struct CalendarDateLocaleTests {
    private let today = CalendarDate(year: 2026, month: 12, day: 2)
    private let english = Locale(identifier: "en_US")
    private let spanish = Locale(identifier: "es_ES")

    private func name(_ text: String, _ locale: Locale, _ style: CalendarDate.NameStyle = .abbreviated) throws -> String {
        try #require(CalendarDate(text)).name(style, today: today, locale: locale)
    }

    @Test func relativeDays() throws {
        #expect(try name("2026-12-02", english) == "Today")
        #expect(try name("2026-12-01", english) == "Yesterday")
        #expect(try name("2026-12-03", spanish) == "Mañana")
        #expect(try name("2026-12-02", spanish, .spoken) == "hoy")
        #expect(try name("2026-12-01", english, .spoken) == "yesterday")
    }

    @Test func weekdayInsideTheCurrentWeek() throws {
        #expect(try name("2026-11-30", english) == "Monday")
        #expect(try name("2026-12-04", spanish) == "Viernes")
        #expect(try name("2026-12-04", spanish, .spoken) == "viernes")
    }

    @Test func absoluteDates() throws {
        #expect(try name("2026-11-29", english) == "Sun, Nov 29")
        #expect(try name("2026-11-29", spanish) == "Dom, 29 nov")
        #expect(try name("2025-11-29", english, .spoken) == "Saturday, November 29, 2025")
        #expect(try name("2025-11-29", spanish, .spoken) == "sábado, 29 de noviembre de 2025")
    }

    @Test func descriptionStaysTheApiFormat() throws {
        #expect(try #require(CalendarDate("2026-12-02")).description == "2026-12-02")
    }
}
