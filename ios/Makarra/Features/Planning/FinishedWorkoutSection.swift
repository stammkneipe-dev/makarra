import SwiftUI

/// The row after "Training beenden": what was saved, "Als Vorlage speichern", "Foto teilen"
/// (ADR-007), and a close button. The share editor is presented by the screen around the list: a
/// cover attached to a list row closes the photo picker it opens at once.
struct FinishedWorkoutSection: View {
    let workout: StrengthWorkout
    let saveAsTemplate: (TemplateSaveRequest) -> Void
    let share: () -> Void
    let close: () -> Void

    var body: some View {
        Section {
            VStack(alignment: .leading, spacing: Theme.Space.row) {
                HStack(alignment: .firstTextBaseline) {
                    Label("Training gespeichert", systemImage: "checkmark.circle.fill")
                        .typeRole(.sectionHead)
                        .foregroundStyle(Color.kraftInk)
                    Spacer(minLength: Theme.Space.row)
                    Button("Schließen", systemImage: "xmark", action: close)
                        .labelStyle(.iconOnly)
                        .buttonStyle(.borderless)
                        .foregroundStyle(Color.inkTertiary)
                        .frame(minWidth: 44, minHeight: 44)
                }
                Text(LogFormat.strength(workout))
                    .typeRole(.subhead)
                    .foregroundStyle(Color.inkSecondary)
                    .lineLimit(2)
                // Both actions with their titles (#143); stacked once they no longer fit side by side.
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: Theme.Space.row) { actions }
                    VStack(alignment: .leading, spacing: Theme.Space.row) { actions }
                }
            }
            .padding(.vertical, Theme.Space.unit)
        }
        .listRowBackground(Color.surface)
    }

    @ViewBuilder
    private var actions: some View {
        Button("Foto teilen", systemImage: "camera", action: share)
            .labelStyle(.titleAndIcon)
            .buttonStyle(.glassProminent)
            .tint(Color.kraftFill)
        Button("Als Vorlage speichern", systemImage: "square.and.arrow.down") {
            saveAsTemplate(TemplateSaveRequest(sessionID: workout.id, suggestedTitle: workout.notes ?? ""))
        }
        .labelStyle(.titleAndIcon)
        .buttonStyle(.glass)
    }
}
