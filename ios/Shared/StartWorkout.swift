import AppIntents
import Foundation

/// "Training starten" from Siri, Shortcuts, Control Center, and the Action Button. The intent is
/// compiled into the app and the widget extension; because it opens the app, it always runs in the
/// app process, where the app installs `StartWorkout.handler` at launch.
struct StartWorkoutIntent: AppIntent {
    static let title: LocalizedStringResource = "Training starten"
    static let description = IntentDescription("Öffnet Makarra und startet ein freies Krafttraining.")
    static let supportedModes: IntentModes = .foreground

    init() {}

    func perform() async throws -> some IntentResult & ProvidesDialog {
        let started = await StartWorkout.run()
        return .result(dialog: started ? "Training gestartet." : "Bitte melde dich zuerst in Makarra mit deinem Token an.")
    }
}

@MainActor
enum StartWorkout {
    /// Returns false when nobody is signed in.
    static var handler: (@MainActor @Sendable () async -> Bool)?

    static func run() async -> Bool {
        await handler?() ?? false
    }
}
