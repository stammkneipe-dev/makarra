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

    /// XcodeGen #1613: the watch app must sit in Watch/, where iOS looks for it on install.
    @Test func watchAppIsEmbeddedUnderWatch() throws {
        let url = Bundle.main.bundleURL.appending(path: "Watch/MakarraWatch.app")
        let watch = try #require(Bundle(url: url))
        #expect(watch.bundleIdentifier == AppIdentifiers.watchApp)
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
        let collected = try #require(plist["NSPrivacyCollectedDataTypes"] as? [[String: Any]])
        let types = collected.compactMap { $0["NSPrivacyCollectedDataType"] as? String }
        #expect(Set(types) == [
            "NSPrivacyCollectedDataTypeFitness", "NSPrivacyCollectedDataTypeHealth",
            "NSPrivacyCollectedDataTypeEmailAddress", "NSPrivacyCollectedDataTypeName",
            "NSPrivacyCollectedDataTypeUserID",
        ])
        #expect(collected.allSatisfy { $0["NSPrivacyCollectedDataTypeTracking"] as? Bool == false })
    }

    /// Every embedded bundle ships its own manifest; the watch and widgets never reach the API.
    @Test(arguments: ["PlugIns/MakarraWidgets.appex", "Watch/MakarraWatch.app"])
    func embeddedBundleShipsAPrivacyManifest(path: String) throws {
        let bundle = try #require(Bundle(url: Bundle.main.bundleURL.appending(path: path)))
        let manifest = try #require(bundle.url(forResource: "PrivacyInfo", withExtension: "xcprivacy"))
        let plist = try #require(NSDictionary(contentsOf: manifest))
        #expect(plist["NSPrivacyTracking"] as? Bool == false)
        #expect((plist["NSPrivacyCollectedDataTypes"] as? [Any])?.isEmpty == true)
    }

    @Test func registersTheLoginCallbackScheme() throws {
        let types = try #require(Bundle.main.object(forInfoDictionaryKey: "CFBundleURLTypes") as? [[String: Any]])
        let schemes = types.flatMap { $0["CFBundleURLSchemes"] as? [String] ?? [] }
        #expect(schemes == [AppLogin.callbackScheme])
    }

    @Test func appDeclaresLiveActivities() {
        #expect(Bundle.main.object(forInfoDictionaryKey: "NSSupportsLiveActivities") as? Bool == true)
    }

    /// No background modes: App Review rejected "audio" for the rest gong (guideline 2.5.4).
    @Test func declaresNoBackgroundModes() {
        #expect(Bundle.main.object(forInfoDictionaryKey: "UIBackgroundModes") == nil)
    }

    /// Read types are workouts, swimming distance, and body mass. Write types are workouts and body mass.
    @Test func healthUsageDescriptionsNameTheAuthorizedTypes() throws {
        let share = try #require(Bundle.main.object(forInfoDictionaryKey: "NSHealthShareUsageDescription") as? String)
        let update = try #require(Bundle.main.object(forInfoDictionaryKey: "NSHealthUpdateUsageDescription") as? String)
        #expect(share.contains("Rad- und Schwimmtrainings"))
        #expect(share.contains("Schwimmdistanz"))
        #expect(share.contains("Körpergewicht"))
        #expect(update.contains("Krafttrainings"))
        #expect(update.contains("Wiegungen"))
    }

    @Test func entitlementsAllowHealthOnlyBeyondTheAppGroup() throws {
        let file = URL(filePath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
            .appending(path: "Makarra/Support/Makarra.entitlements")
        let plist = try #require(NSDictionary(contentsOf: file))
        #expect(plist["com.apple.developer.healthkit"] as? Bool == true)
        #expect(plist["com.apple.developer.usernotifications.time-sensitive"] == nil)
    }

    @MainActor
    @Test func simulatorSupportsAlternateIcons() {
        #expect(UIApplication.shared.supportsAlternateIcons)
    }

    /// project.yml `ASSETCATALOG_COMPILER_ALTERNATE_APPICON_NAMES` matches the names the picker sends.
    @Test func bundleListsEveryAlternateIcon() throws {
        let icons = try #require(Bundle.main.object(forInfoDictionaryKey: "CFBundleIcons") as? [String: Any])
        let alternates = try #require(icons["CFBundleAlternateIcons"] as? [String: Any])
        let names = AppIconChoice.allCases.compactMap(\.alternateIconName)
        #expect(Set(alternates.keys) == Set(names))
        let primary = try #require(icons["CFBundlePrimaryIcon"] as? [String: Any])
        #expect(primary["CFBundleIconName"] as? String == "AppIcon")
    }

    @Test func appNameComesFromTheBundle() {
        let configured = Bundle.main.object(forInfoDictionaryKey: "CFBundleDisplayName") as? String
        #expect(configured?.isEmpty == false)
        #expect(AppName.current == configured)
    }

    @Test func fourTabsInPlanOrder() {
        #expect(AppTab.allCases.map(\.title) == ["Heute", "Plan", "Coach", "Fortschritt"])
        #expect(AppTab.allCases.map(\.symbol) == ["dumbbell", "calendar", "bubble.left.and.bubble.right", "chart.line.uptrend.xyaxis"])
        for tab in AppTab.allCases {
            #expect(UIImage(systemName: tab.symbol) != nil, "missing SF Symbol \(tab.symbol)")
        }
    }

    /// docs/ios/design-tokens.md, "Farben": light and dark hex per token.
    @Test(arguments: [
        ("paper", 0xF4EFE6, 0x121212), ("surface", 0xFBF8F2, 0x1C1C1C), ("ink", 0x1F1B16, 0xEDEAE4),
        ("inkSecondary", 0x5E574D, 0xA8A39B), ("inkTertiary", 0x706859, 0x8A847B), ("hairline", 0xDDD5C8, 0x2E2E2E),
        ("kraft", 0xD9481C, 0xFF6A3D), ("kraftSoft", 0xF7DDD2, 0x3A1E14), ("rad", 0x4E7D1A, 0xC6F03C),
        ("radSoft", 0xE1EDCF, 0x1F260C), ("stahl", 0x35698F, 0x7FB2D9), ("stahlSoft", 0xD8E5EF, 0x18283A),
        ("danger", 0xB3261E, 0xFF6B60), ("radFill", 0x4E7D1A, 0x2F4D24), ("kraftFill", 0xC4411A, 0xC4411A),
        ("wasser", 0x0B6F6E, 0x4FD8D0), ("wasserSoft", 0xD3EDEA, 0x12302E), ("wasserFill", 0x0B6F6E, 0x1D4F4C),
        ("kraftInk", 0xB03A17, 0xFF6A3D), ("radInk", 0x2F520C, 0xD2F75A),
        ("kraftFillStrong", 0x933012, 0xFF6A3D),
    ])
    func colorTokenHasBothAppearances(name: String, light: Int, dark: Int) throws {
        let color = try #require(UIColor(named: name, in: Bundle.main, compatibleWith: nil), "no asset color \(name)")
        #expect(rgb(color, .light) == light)
        #expect(rgb(color, .dark) == dark)
    }

    /// Shared/Colors.xcassets is compiled into the extension too, so widgets use the same tokens.
    @Test(arguments: ["surface", "ink", "inkSecondary", "inkTertiary", "kraft", "kraftInk", "rad", "radInk", "stahl"])
    func widgetExtensionShipsTheColorTokens(name: String) throws {
        let plugins = try #require(Bundle.main.builtInPlugInsURL)
        let widgets = try #require(Bundle(url: plugins.appending(component: "MakarraWidgets.appex")))
        let inWidget = try #require(UIColor(named: name, in: widgets, compatibleWith: nil), "widget lacks \(name)")
        let inApp = try #require(UIColor(named: name, in: Bundle.main, compatibleWith: nil))
        #expect(rgb(inWidget, .light) == rgb(inApp, .light))
        #expect(rgb(inWidget, .dark) == rgb(inApp, .dark))
    }

    /// Prominent buttons put white text on the fill tokens: WCAG AA for body text, 4.5:1, in both modes.
    @Test(arguments: ["radFill", "kraftFill", "wasserFill"], [UIUserInterfaceStyle.light, .dark])
    func whiteTextOnAButtonFillMeetsAA(name: String, style: UIUserInterfaceStyle) throws {
        let color = try #require(UIColor(named: name, in: Bundle.main, compatibleWith: nil), "no asset color \(name)")
        let ratio = Contrast.ratio(rgb(color, style), 0xFFFFFF)
        #expect(ratio >= 4.5, "white on \(name) is \(ratio):1")
    }

    /// The intro primary buttons use paper on kraftFillStrong; pass with a wide margin in both modes.
    @Test(arguments: [UIUserInterfaceStyle.light, .dark])
    func introButtonPaperMeetsAAOnKraftFillStrong(style: UIUserInterfaceStyle) throws {
        let paper = try #require(UIColor(named: "paper", in: Bundle.main, compatibleWith: nil))
        let fill = try #require(UIColor(named: "kraftFillStrong", in: Bundle.main, compatibleWith: nil))
        let ratio = Contrast.ratio(rgb(paper, style), rgb(fill, style))
        #expect(ratio >= 6.5, "paper on kraftFillStrong is \(ratio):1")
    }

    /// Text tokens on the screen and card backgrounds: WCAG AA for body text, 4.5:1, in both modes (#238).
    @Test(arguments: ["ink", "inkSecondary", "inkTertiary", "kraftInk", "radInk", "wasser", "stahl", "danger"], [UIUserInterfaceStyle.light, .dark])
    func textTokenMeetsAAOnPaperAndSurface(name: String, style: UIUserInterfaceStyle) throws {
        let text = try #require(UIColor(named: name, in: Bundle.main, compatibleWith: nil), "no asset color \(name)")
        for background in ["paper", "surface"] {
            let fill = try #require(UIColor(named: background, in: Bundle.main, compatibleWith: nil))
            let ratio = Contrast.ratio(rgb(text, style), rgb(fill, style))
            #expect(ratio >= 4.5, "\(name) on \(background) is \(ratio):1")
        }
    }

    /// Badge text tokens on their soft fills: WCAG AA for body text, 4.5:1, in both modes.
    @Test(arguments: ["kraftInk", "radInk", "wasser"], [UIUserInterfaceStyle.light, .dark])
    func badgeTextMeetsAAOnSoftFill(name: String, style: UIUserInterfaceStyle) throws {
        let fillName = switch name {
        case "kraftInk": "kraftSoft"
        case "radInk": "radSoft"
        default: "wasserSoft"
        }
        let text = try #require(UIColor(named: name, in: Bundle.main, compatibleWith: nil), "no asset color \(name)")
        let fill = try #require(UIColor(named: fillName, in: Bundle.main, compatibleWith: nil), "no asset color \(fillName)")
        let ratio = Contrast.ratio(rgb(text, style), rgb(fill, style))
        #expect(ratio >= 4.5, "\(name) on \(fillName) is \(ratio):1")
    }

    @Test func contrastMatchesTheWCAGReferenceValues() {
        #expect(Contrast.ratio(0x000000, 0xFFFFFF) == 21)
        #expect(Contrast.ratio(0xFFFFFF, 0xFFFFFF) == 1)
        #expect(abs(Contrast.ratio(0x777777, 0xFFFFFF) - 4.48) < 0.01)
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

/// WCAG 2.x contrast ratio of two sRGB colours, `0xRRGGBB`.
private enum Contrast {
    static func ratio(_ a: Int, _ b: Int) -> Double {
        let (light, dark) = (max(luminance(a), luminance(b)), min(luminance(a), luminance(b)))
        return (light + 0.05) / (dark + 0.05)
    }

    private static func luminance(_ rgb: Int) -> Double {
        let channel = { (shift: Int) -> Double in
            let value = Double((rgb >> shift) & 0xFF) / 255
            return value <= 0.04045 ? value / 12.92 : pow((value + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }
}
