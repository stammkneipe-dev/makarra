import SwiftUI

/// "Aufwärmen" in the plan item editor: the ramp as one line, suggest it from the weight, remove it.
struct PlanWarmupSection: View {
    @Binding var item: PlanItem

    var body: some View {
        Section {
            if !item.warmups.isEmpty {
                Text(item.warmupSummary)
                    .typeRole(.body)
                    .monospacedDigit()
            }
            Button("Vorschlagen", systemImage: "flame") { item.warmups = item.suggestedWarmups }
                .disabled(item.suggestedWarmups.isEmpty)
            if !item.warmups.isEmpty {
                Button("Entfernen", systemImage: "trash", role: .destructive) { item.warmups = [] }
            }
        } header: {
            Text("Aufwärmen")
        } footer: {
            Text("Leere Stange, dann 50, 70 und 85 % des Gewichts. Aufwärmsätze zählen nicht in Bestleistungen und Statistiken.")
        }
    }
}
