import Foundation
import Testing
@testable import Makarra

struct WeightInputTests {
    @Test func acceptsACommaOrADot() {
        #expect(WeightInput.parse("62,5") == .value(62.5))
        #expect(WeightInput.parse("62.5") == .value(62.5))
        #expect(WeightInput.parse(" 80 ") == .value(80))
    }

    @Test func keepsAHalfTypedDecimal() {
        #expect(WeightInput.parse("62,") == .value(62))
    }

    @Test func treatsEmptyAsBodyweight() {
        #expect(WeightInput.parse("") == .empty)
        #expect(WeightInput.parse("  ") == .empty)
    }

    @Test func rejectsTextAndOutOfRangeWeights() {
        #expect(WeightInput.parse("abc") == .invalid)
        #expect(WeightInput.parse("-5") == .invalid)
        #expect(WeightInput.parse("501") == .invalid)
    }

    @Test func formatsWithTheDeviceDecimalSeparator() {
        let german = Locale(identifier: "de_DE")
        #expect(WeightInput.text(for: 62.5, locale: german) == "62,5")
        #expect(WeightInput.text(for: 100, locale: german) == "100")
        #expect(WeightInput.text(for: nil, locale: german) == "")
    }
}

struct RestPreferenceTests {
    @Test func fallsBackToTwoMinutesWhenUnsetOrOutOfRange() throws {
        let defaults = try #require(UserDefaults(suiteName: "rest-preference-tests"))
        defaults.removePersistentDomain(forName: "rest-preference-tests")
        #expect(RestPreference.seconds(in: defaults) == 120)
        defaults.set(5, forKey: RestPreference.key)
        #expect(RestPreference.seconds(in: defaults) == 120)
        defaults.set(90, forKey: RestPreference.key)
        #expect(RestPreference.seconds(in: defaults) == 90)
        defaults.removePersistentDomain(forName: "rest-preference-tests")
    }

    @Test func labelsMinutesAndSeconds() {
        #expect(RestPreference.label(90) == "1:30")
        #expect(RestPreference.label(120) == "2:00")
        #expect(RestPreference.label(45) == "0:45")
    }
}
