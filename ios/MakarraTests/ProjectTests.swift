import Foundation
import SwiftUI
import Testing
import UIKit
@testable import Makarra

@Suite("Project wiring: identifiers, app name, design tokens, tabs")
struct ProjectTests {
    @Test func bundleIdentifiersMatchTheSingleSource() throws {
        #expect(Bundle.main.bundleIdentifier == AppIdentifiers.app)
        let plugins = try #require(Bundle.main.builtInPlugInsURL)
        let widgets = try #require(Bundle(url: plugins.appending(component: "MakarraWidgets.appex")))
        #expect(widgets.bundleIdentifier == AppIdentifiers.widgets)
    }

    @Test func refreshTaskIsPermitted() {
        let permitted = Bundle.main.object(forInfoDictionaryKey: "BGTaskSchedulerPermittedIdentifiers") as? [String]
        #expect(permitted == [AppIdentifiers.refreshTask])
    }

    @Test func debugBuildAllowsCleartextOnlyToLoopback() throws {
        let ats = try #require(Bundle.main.object(forInfoDictionaryKey: "NSAppTransportSecurity") as? [String: Any])
        #expect(ats["NSAllowsArbitraryLoads"] == nil)
        let domains = try #require(ats["NSExceptionDomains"] as? [String: Any])
        #expect(Array(domains.keys) == ["127.0.0.1"])
    }

    @Test func readyForTestFlight() throws {
        #expect(Bundle.main.object(forInfoDictionaryKey: "ITSAppUsesNonExemptEncryption") as? Bool == false)
        #expect(Bundle.main.object(forInfoDictionaryKey: "LSApplicationCategoryType") as? String == "public.app-category.healthcare-fitness")
        let manifest = try #require(Bundle.main.url(forResource: "PrivacyInfo", withExtension: "xcprivacy"))
        let plist = try #require(NSDictionary(contentsOf: manifest))
        #expect(plist["NSPrivacyTracking"] as? Bool == false)
    }

    @Test func registersTheLoginCallbackScheme() throws {
        let types = try #require(Bundle.main.object(forInfoDictionaryKey: "CFBundleURLTypes") as? [[String: Any]])
        let schemes = types.flatMap { $0["CFBundleURLSchemes"] as? [String] ?? [] }
        #expect(schemes == [AppLogin.callbackScheme])
    }

    @Test func appDeclaresLiveActivities() {
        #expect(Bundle.main.object(forInfoDictionaryKey: "NSSupportsLiveActivities") as? Bool == true)
    }

    /// Audio only for the rest gong in the background. No other mode, so App Review sees one reason.
    @Test func backgroundModesAreOnlyAudio() {
        #expect(Bundle.main.object(forInfoDictionaryKey: "UIBackgroundModes") as? [String] == ["audio"])
    }

    @Test func entitlementsAllowHealthOnlyBeyondTheAppGroup() throws {
        let file = URL(filePath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
            .appending(path: "Makarra/Support/Makarra.entitlements")
        let plist = try #require(NSDictionary(contentsOf: file))
        #expect(plist["com.apple.developer.healthkit"] as? Bool == true)
        #expect(plist["com.apple.developer.usernotifications.time-sensitive"] == nil)
    }

    @Test func appNameComesFromTheBundle() {
        let configured = Bundle.main.object(forInfoDictionaryKey: "CFBundleDisplayName") as? String
        #expect(configured?.isEmpty == false)
        #expect(AppName.current == configured)
    }

    @Test func fiveTabsInPlanOrder() {
        #expect(AppTab.allCases.map(\.title) == ["Kraft", "Rad", "Gewicht", "Verlauf", "Einstellungen"])
        #expect(AppTab.allCases.map(\.symbol) == ["dumbbell", "bicycle", "scalemass", "list.bullet.rectangle", "gearshape"])
        for tab in AppTab.allCases {
            #expect(UIImage(systemName: tab.symbol) != nil, "missing SF Symbol \(tab.symbol)")
        }
    }

    /// docs/ios/design-tokens.md, "Farben": light and dark hex per token.
    @Test(arguments: [
        ("paper", 0xF4EFE6, 0x121212), ("surface", 0xFBF8F2, 0x1C1C1C), ("ink", 0x1F1B16, 0xEDEAE4),
        ("inkSecondary", 0x5E574D, 0xA8A39B), ("inkTertiary", 0x8E867A, 0x6F6A63), ("hairline", 0xDDD5C8, 0x2E2E2E),
        ("kraft", 0xD9481C, 0xFF6A3D), ("kraftSoft", 0xF7DDD2, 0x3A1E14), ("rad", 0x4E7D1A, 0xC6F03C),
        ("radSoft", 0xE1EDCF, 0x2A3312), ("stahl", 0x35698F, 0x7FB2D9), ("stahlSoft", 0xD8E5EF, 0x18283A),
        ("danger", 0xB3261E, 0xFF6B60),
    ])
    func colorTokenHasBothAppearances(name: String, light: Int, dark: Int) throws {
        let color = try #require(UIColor(named: name, in: Bundle.main, compatibleWith: nil), "no asset color \(name)")
        #expect(rgb(color, .light) == light)
        #expect(rgb(color, .dark) == dark)
    }

    /// Shared/Colors.xcassets is compiled into the extension too, so widgets use the same tokens.
    @Test(arguments: ["surface", "ink", "inkSecondary", "kraft", "rad", "stahl"])
    func widgetExtensionShipsTheColorTokens(name: String) throws {
        let plugins = try #require(Bundle.main.builtInPlugInsURL)
        let widgets = try #require(Bundle(url: plugins.appending(component: "MakarraWidgets.appex")))
        let inWidget = try #require(UIColor(named: name, in: widgets, compatibleWith: nil), "widget lacks \(name)")
        let inApp = try #require(UIColor(named: name, in: Bundle.main, compatibleWith: nil))
        #expect(rgb(inWidget, .light) == rgb(inApp, .light))
        #expect(rgb(inWidget, .dark) == rgb(inApp, .dark))
    }

    @Test func typeRolesFollowTheTokenTable() {
        let roles: [TypeRole] = [.display, .title, .sectionHead, .metric, .body, .callout, .subhead, .footnote, .caption]
        #expect(roles.map(\.size) == [40, 28, 20, 28, 17, 16, 15, 13, 12])
        #expect(roles.filter(\.usesTabularDigits) == [.display, .metric])
    }

    @Test func spacingStaysOnTheFourPointGrid() {
        let spaces = [Theme.Space.row, Theme.Space.cardGap, Theme.Space.cardPad, Theme.Space.edge, Theme.Space.section]
        #expect(spaces == [8, 12, 16, 20, 24])
        #expect(spaces.allSatisfy { $0.truncatingRemainder(dividingBy: Theme.Space.unit) == 0 })
        #expect([Theme.Radius.card, Theme.Radius.control, Theme.Radius.chip, Theme.Radius.bar] == [16, 12, 8, 3])
    }

    private func rgb(_ color: UIColor, _ style: UIUserInterfaceStyle) -> Int {
        let resolved = color.resolvedColor(with: UITraitCollection(userInterfaceStyle: style))
        var red: CGFloat = 0, green: CGFloat = 0, blue: CGFloat = 0, alpha: CGFloat = 0
        resolved.getRed(&red, green: &green, blue: &blue, alpha: &alpha)
        let channel = { (value: CGFloat) in Int((value * 255).rounded()) }
        return channel(red) << 16 | channel(green) << 8 | channel(blue)
    }
}
