import Foundation
import Testing
@testable import MakarraWatch

/// Issue #312: the watch shows the weight the phone stores, hundredths included, and never a
/// rounded text next to a different sent value.
@Suite("Watch weight text")
struct WatchWeightTests {
    private let german = Locale(identifier: "de_DE")
    private let english = Locale(identifier: "en_US")

    @Test func keepsHundredthsWithoutTrailingZeros() {
        #expect(WatchWeight.text(80, locale: german) == "80 kg")
        #expect(WatchWeight.text(62.5, locale: german) == "62,5 kg")
        #expect(WatchWeight.text(61.25, locale: german) == "61,25 kg")
        #expect(WatchWeight.text(61.25, locale: english) == "61.25 kg")
        #expect(WatchWeight.text(61.2, locale: german) == "61,2 kg")
    }

    @Test func noGroupingForLargeWeights() {
        #expect(WatchWeight.text(1000, locale: german) == "1000 kg")
    }

    @Test func aMissingWeightIsNotAnEnteredZero() {
        #expect(WatchWeight.text(0, locale: german) == "0 kg")
        #expect(WatchWeight.text(nil, locale: german) != WatchWeight.text(0, locale: german))
    }

    @Test func floatNoiseStaysAtTwoDigits() {
        #expect(WatchWeight.text(0.1 + 0.2, locale: german) == "0,3 kg")
        #expect(WatchWeight.text(62.499999, locale: german) == "62,5 kg")
    }
}
