import SwiftUI
import Testing
import UIKit
@testable import Makarra

struct TrackerTests {
    @Test func trackersInPickerOrder() {
        #expect(Tracker.allCases == [.weight, .measurements, .bike, .swim])
        #expect(Tracker.allCases.map(\.title) == ["Gewicht", "Maße", "Rad", "Schwimmen"])
        #expect(Tracker.allCases.map(\.addLabel) == ["Wiegen", "Maß eintragen", "Neue Fahrt", "Schwimmen eintragen"])
        #expect(Tracker.allCases.map(\.tint) == [Color.stahl, Color.stahl, Color.rad, Color.wasser])
        #expect(Tracker.allCases.map(\.fill) == [Color.stahl, Color.stahl, Color.radFill, Color.wasserFill])
        for tracker in Tracker.allCases {
            #expect(UIImage(systemName: tracker.symbol) != nil, "missing SF Symbol \(tracker.symbol)")
        }
    }

    /// Scene storage and Shortcuts keep the raw value; renaming one loses the stored page.
    @Test func rawValuesAreStable() {
        #expect(Tracker.allCases.map(\.rawValue) == ["weight", "measurements", "bike", "swim"])
        #expect(Tracker(rawValue: "bike") == .bike)
        #expect(Tracker(rawValue: "sleep") == nil)
        #expect(Tracker.initial == .weight)
    }

    @Test(arguments: Tracker.allCases)
    func addMenuListsTheCurrentTrackerFirstAndEveryTrackerOnce(_ current: Tracker) {
        let order = Tracker.addOrder(current: current)
        #expect(order.first == current)
        #expect(order.count == Tracker.allCases.count)
        #expect(Set(order) == Set(Tracker.allCases))
    }

    @Test func addMenuKeepsPickerOrderAfterTheCurrentTracker() {
        #expect(Tracker.addOrder(current: .weight) == [.weight, .measurements, .bike, .swim])
        #expect(Tracker.addOrder(current: .measurements) == [.measurements, .weight, .bike, .swim])
        #expect(Tracker.addOrder(current: .bike) == [.bike, .weight, .measurements, .swim])
        #expect(Tracker.addOrder(current: .swim) == [.swim, .weight, .measurements, .bike])
    }
}
