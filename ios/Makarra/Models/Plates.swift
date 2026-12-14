import Foundation

/// The barbell plate hint (ADR-029): a 1:1 port of `src/domain/plates.ts`.
/// The shared vectors in `data/plates-vectors.json` pin all three platforms together.
enum PlatesPerSide: Sendable, Equatable {
    case exact(perSide: [Double])
    case nearest(perSide: [Double], loadKg: Double, deltaKg: Double)
    case belowBar
    case noPlates
}

/// The 1:1 port. Whole grams, so 0.1 kg steps cannot drift; unknown plates are ignored.
func platesPerSide(targetKg: Double, barKg: Double, enabledPlates: [Double]) -> PlatesPerSide {
    func grams(_ kg: Double) -> Int { Int((kg * 1000).rounded()) }

    let targetG = grams(targetKg)
    let barG = grams(barKg)
    guard targetKg.isFinite, barKg.isFinite, targetG >= barG else { return .belowBar }

    let enabled = Set(enabledPlates.map(grams))
    let platesG = PlateSettings.allPlates.map(grams).filter { enabled.contains($0) }
    let perSideG = Double(targetG - barG) / 2
    if perSideG == 0 { return .exact(perSide: []) }
    guard let smallestG = platesG.last else { return .noPlates }

    var perSide: [Double] = []
    var remainingG = perSideG
    for plateG in platesG {
        let count = Int(remainingG / Double(plateG))
        perSide.append(contentsOf: repeatElement(Double(plateG) / 1000, count: count))
        remainingG -= Double(count * plateG)
    }
    if remainingG == 0 { return .exact(perSide: perSide) }

    let above = remainingG * 2 > Double(smallestG)
    let chosenG = perSideG - remainingG + (above ? Double(smallestG) : 0)
    let chosen = above ? (perSide + [Double(smallestG) / 1000]).sorted(by: >) : perSide
    let loadG = Double(barG) + chosenG * 2
    return .nearest(perSide: chosen, loadKg: loadG / 1000, deltaKg: (loadG - Double(targetG)) / 1000)
}

/// The user's bar, plates, and colors (ADR-029), from `Profile`; defaults match the server's.
struct PlateSettings: Codable, Sendable, Equatable {
    var barKg: Double = 20
    var enabledPlatesKg: [Double] = PlateSettings.allPlates
    /// Overrides by denomination key ("25", "2.5"); absent means the standard color.
    var plateColors: [String: String] = [:]

    static let allPlates: [Double] = [25, 20, 15, 10, 5, 2.5, 1.25]
    /// The fixed palette (ADR-029): keys as the server sends them, names in the settings UI.
    static let paletteKeys = ["red", "blue", "yellow", "green", "white", "black", "silver", "orange", "purple"]
    static let defaultSettings = PlateSettings()
    static let barRange: ClosedRange<Double> = 0...50

    static func denomKey(_ plateKg: Double) -> String {
        plateKg.truncatingRemainder(dividingBy: 1) == 0 ? String(Int(plateKg)) : "\(plateKg)"
    }

    /// IWF/IPF standard key for a plate.
    static func standardColorKey(_ plateKg: Double) -> String {
        switch plateKg {
        case 25, 2.5: return "red"
        case 20: return "blue"
        case 15: return "yellow"
        case 10: return "green"
        case 5: return "white"
        default: return "silver"
        }
    }

    /// The chosen color key; an unknown key from a newer client falls back to standard.
    func colorKey(for plateKg: Double) -> String {
        let chosen = plateColors[Self.denomKey(plateKg)] ?? ""
        return Self.paletteKeys.contains(chosen) ? chosen : Self.standardColorKey(plateKg)
    }

    /// One 0.5 kg step on the bar stepper; the API rejects anything else.
    static func steppedBar(_ barKg: Double, by steps: Int) -> Double {
        let stepped = (barKg + Double(steps) * 0.5) * 100
        return min(max(stepped.rounded() / 100, barRange.lowerBound), barRange.upperBound)
    }
}

/// The last profile answer, so the live workout shows plates offline (ADR-029).
enum PlateSettingsStore {
    static let key = "plateSettings"

    static func load(defaults: UserDefaults = .standard) -> PlateSettings {
        guard let data = defaults.data(forKey: key),
              let settings = try? MakarraJSON.decode(PlateSettings.self, from: data)
        else { return .defaultSettings }
        return settings
    }

    static func save(_ settings: PlateSettings, defaults: UserDefaults = .standard) {
        guard let data = try? MakarraJSON.encode(settings) else { return }
        defaults.set(data, forKey: key)
    }
}
