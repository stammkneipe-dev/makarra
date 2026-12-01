import SwiftUI
import UIKit

/// The few tokens the Live Activity and the widgets need. The extension cannot read the app's asset catalog, so
/// these repeat the hex values from docs/ios/design-tokens.md.
enum WidgetPalette {
    static let kraft = dynamic(light: 0xD9481C, dark: 0xFF6A3D)
    static let surface = dynamic(light: 0xFBF8F2, dark: 0x1C1C1C)
    static let ink = dynamic(light: 0x1F1B16, dark: 0xEDEAE4)
    static let inkSecondary = dynamic(light: 0x5E574D, dark: 0xA8A39B)
    static let rad = dynamic(light: 0x4E7D1A, dark: 0xC6F03C)
    static let stahl = dynamic(light: 0x35698F, dark: 0x7FB2D9)

    private static func dynamic(light: UInt32, dark: UInt32) -> Color {
        Color(UIColor { traits in traits.userInterfaceStyle == .dark ? rgb(dark) : rgb(light) })
    }

    private static func rgb(_ hex: UInt32) -> UIColor {
        UIColor(
            red: CGFloat((hex >> 16) & 0xFF) / 255,
            green: CGFloat((hex >> 8) & 0xFF) / 255,
            blue: CGFloat(hex & 0xFF) / 255,
            alpha: 1
        )
    }
}
