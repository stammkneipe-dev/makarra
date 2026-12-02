import SwiftUI
import Testing
import UIKit
@testable import Makarra

struct TrackerTests {
    @Test func trackersInPickerOrder() {
        #expect(Tracker.allCases == [.weight, .bike])
        #expect(Tracker.allCases.map(\.title) == ["Gewicht", "Rad"])
        #expect(Tracker.allCases.map(\.addLabel) == ["Wiegen", "Neue Fahrt"])
        #expect(Tracker.allCases.map(\.tint) == [Color.stahl, Color.rad])
        #expect(Tracker.allCases.map(\.fill) == [Color.stahl, Color.radFill])
        for tracker in Tracker.allCases {
            #expect(UIImage(systemName: tracker.symbol) != nil, "missing SF Symbol \(tracker.symbol)")
        }
    }

    /// Scene storage and Shortcuts keep the raw value; renaming one loses the stored page.
    @Test func rawValuesAreStable() {
        #expect(Tracker.allCases.map(\.rawValue) == ["weight", "bike"])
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
        #expect(Tracker.addOrder(current: .weight) == [.weight, .bike])
        #expect(Tracker.addOrder(current: .bike) == [.bike, .weight])
    }
}
