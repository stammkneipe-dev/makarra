import Foundation
import SwiftUI
import Testing
import UIKit
@testable import Makarra

private struct SwitchRefused: Error {}

@MainActor
private final class FakeSwitcher: AppIconSwitcher {
    var supportsAlternateIcons = true
    var alternateIconName: String?
    var refuses = false
    private(set) var requested: [String?] = []

    init(current: String? = nil) {
        alternateIconName = current
    }

    func setAlternateIconName(_ alternateIconName: String?) async throws {
        requested.append(alternateIconName)
        if refuses { throw SwitchRefused() }
        self.alternateIconName = alternateIconName
    }
}

@MainActor
@Suite("App-Icon picker: choices, names, switching")
struct AppIconTests {
    @Test func fourChoicesInPickerOrder() {
        #expect(AppIconChoice.allCases.map(\.title) == ["Automatisch", "Papier", "Graphit", "Orange"])
        #expect(AppIconChoice.automatic.detail == "Folgt dem Stil deines Home-Bildschirms (hell, dunkel, getönt).")
        #expect(AppIconChoice.allCases.filter { $0.detail != nil } == [.automatic])
    }

    @Test func automaticIsThePrimaryIcon() {
        #expect(AppIconChoice.allCases.map(\.alternateIconName) == [nil, "AppIconPaper", "AppIconGraphite", "AppIconOrange"])
    }

    @Test(arguments: AppIconChoice.allCases)
    func alternateNameRoundTrips(choice: AppIconChoice) {
        #expect(AppIconChoice(alternateIconName: choice.alternateIconName) == choice)
    }

    @Test func unknownAlternateNameCountsAsAutomatic() {
        #expect(AppIconChoice(alternateIconName: "AppIconRetired") == .automatic)
    }

    @Test(arguments: AppIconChoice.allCases)
    func everyChoiceHasAPreviewImage(choice: AppIconChoice) {
        #expect(UIImage(resource: choice.preview).size.width > 0)
    }

    @Test func readsTheCurrentIconFromTheSystem() {
        let model = AppIconModel(switcher: FakeSwitcher(current: "AppIconGraphite"))
        #expect(model.selection == .graphite)
        #expect(model.isAvailable)
    }

    @Test func choosingSendsTheAlternateNameAndSelects() async {
        let switcher = FakeSwitcher()
        let model = AppIconModel(switcher: switcher)
        await model.choose(.orange)
        #expect(switcher.requested == ["AppIconOrange"])
        #expect(model.selection == .orange)
        await model.choose(.automatic)
        #expect(switcher.requested == ["AppIconOrange", nil])
        #expect(model.selection == .automatic)
        #expect(model.failure == nil)
    }

    @Test func choosingTheCurrentIconDoesNothing() async {
        let switcher = FakeSwitcher(current: "AppIconPaper")
        let model = AppIconModel(switcher: switcher)
        await model.choose(.paper)
        #expect(switcher.requested.isEmpty)
    }

    @Test func aRefusedSwitchKeepsTheSelectionAndReports() async {
        let switcher = FakeSwitcher(current: "AppIconPaper")
        switcher.refuses = true
        let model = AppIconModel(switcher: switcher)
        await model.choose(.graphite)
        #expect(switcher.requested == ["AppIconGraphite"])
        #expect(model.selection == .paper)
        #expect(model.failure == .graphite)
    }

    @Test func hiddenWithoutAlternateIconSupport() {
        let switcher = FakeSwitcher()
        switcher.supportsAlternateIcons = false
        #expect(!AppIconModel(switcher: switcher).isAvailable)
    }
}
