import SwiftUI

/// The row after "Training beenden": what was saved, "Als Vorlage speichern", "Foto teilen"
/// (ADR-007), and a close button.
struct FinishedWorkoutSection: View {
    let workout: StrengthWorkout
    let durationSeconds: Int?
    let app: LoginState
    let saveAsTemplate: (TemplateSaveRequest) -> Void
    let close: () -> Void
    @State private var sharing = false

    var body: some View {
        Section {
            VStack(alignment: .leading, spacing: Theme.Space.row) {
                Label("Training gespeichert", systemImage: "checkmark.circle.fill")
                    .typeRole(.sectionHead)
                    .foregroundStyle(Color.kraft)
                Text(LogFormat.strength(workout))
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkSecondary)
                    .lineLimit(2)
                HStack {
                    Button("Als Vorlage speichern", systemImage: "square.and.arrow.down") {
                        saveAsTemplate(TemplateSaveRequest(sessionID: workout.id, suggestedTitle: workout.notes ?? ""))
                    }
                    .buttonStyle(.glass)
                    Button("Foto teilen", systemImage: "camera") { sharing = true }
                        .labelStyle(.iconOnly)
                        .buttonStyle(.glass)
                        .buttonBorderShape(.circle)
                    Spacer()
                    Button("Schließen", systemImage: "xmark", action: close)
                        .labelStyle(.iconOnly)
                        .buttonStyle(.borderless)
                        .foregroundStyle(Color.inkTertiary)
                }
            }
            .padding(.vertical, Theme.Space.unit)
        }
        .listRowBackground(Color.surface)
        .fullScreenCover(isPresented: $sharing) {
            WorkoutShareEditor(workout: workout, durationSeconds: durationSeconds, app: app)
        }
    }
}
