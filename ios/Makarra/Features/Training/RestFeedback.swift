import CoreHaptics
import Foundation

/// What plays when a rest runs out. Both default on; Henry switches them in Einstellungen → Training.
struct RestCues: Equatable, Sendable {
    var gong: Bool
    var haptic: Bool

    var isEmpty: Bool { !gong && !haptic }
}

/// The two switches, stored on this device next to `RestPreference`.
enum RestCuePreference {
    static let gongKey = "restEndGong"
    static let hapticKey = "restEndHaptic"
    static let defaultOn = true

    static func cues(in defaults: UserDefaults = .standard) -> RestCues {
        RestCues(
            gong: defaults.object(forKey: gongKey) as? Bool ?? defaultOn,
            haptic: defaults.object(forKey: hapticKey) as? Bool ?? defaultOn
        )
    }
}

/// Plays the end-of-rest cues. The notification covers a suspended app; this covers an app that
/// still runs, in the foreground or kept alive by the Health workout session.
@MainActor
protocol RestFeedback {
    func play(_ cues: RestCues) async
}

@MainActor
final class SystemRestFeedback: RestFeedback {
    /// Shared, so models SwiftUI builds and drops do not each set up an audio engine.
    static let shared = SystemRestFeedback()

    private let gong = RestGong()
    private var engine: CHHapticEngine?

    private init() {}

    func play(_ cues: RestCues) async {
        if cues.haptic {
            playTaps()
        }
        if cues.gong {
            await gong.play()
        }
    }

    /// Three strong taps through Core Haptics. UIFeedbackGenerator stays silent when Settings →
    /// Sounds & Haptics → System Haptics is off, which is how Henry's phone is set; Core Haptics
    /// patterns are app haptics and still play there. iOS plays no haptics for a backgrounded app.
    private func playTaps() {
        guard CHHapticEngine.capabilitiesForHardware().supportsHaptics else { return }
        do {
            let engine = try self.engine ?? makeEngine()
            self.engine = engine
            try engine.start()
            let taps = (0..<3).map { index in
                CHHapticEvent(
                    eventType: .hapticTransient,
                    parameters: [
                        CHHapticEventParameter(parameterID: .hapticIntensity, value: 1),
                        CHHapticEventParameter(parameterID: .hapticSharpness, value: 0.8),
                    ],
                    relativeTime: Double(index) * 0.18
                )
            }
            try engine.makePlayer(with: CHHapticPattern(events: taps, parameters: [])).start(atTime: CHHapticTimeImmediate)
        } catch {
            engine = nil
        }
    }

    private func makeEngine() throws -> CHHapticEngine {
        let engine = try CHHapticEngine()
        engine.playsHapticsOnly = true
        engine.isAutoShutdownEnabled = true
        return engine
    }
}
