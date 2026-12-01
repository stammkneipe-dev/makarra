import AppIntents
import SwiftUI
import WidgetKit

/// "Training starten" in Control Center, on the lock screen, and on the Action Button.
struct StartWorkoutControl: ControlWidget {
    static let kind = "dev.stammkneipe.makarra.control.start-workout"

    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: Self.kind) {
            ControlWidgetButton(action: StartWorkoutIntent()) {
                Label("Training starten", systemImage: "dumbbell.fill")
            }
        }
        .displayName("Training starten")
        .description("Öffnet Makarra und startet ein freies Krafttraining.")
    }
}
