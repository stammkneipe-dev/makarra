import SwiftUI

/// The row after "Training beenden": what was saved, "Als Vorlage speichern", and a close button.
struct FinishedWorkoutSection: View {
    let workout: StrengthWorkout
    let saveAsTemplate: (TemplateSaveRequest) -> Void
    let close: () -> Void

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
                    .buttonStyle(.bordered)
                    .tint(Color.kraft)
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
    }
}
