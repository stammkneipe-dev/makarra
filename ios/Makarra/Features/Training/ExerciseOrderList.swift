import SwiftUI

/// "Reihenfolge": the exercises of the live workout or a logged one as rows to drag (issue #92).
/// A superset moves as a block and a drop inside a foreign group lands after it; the caller's
/// `ExerciseOrder` rules decide, this list only reports the drag.
struct ExerciseOrderList: View {
    struct Row: Identifiable, Equatable {
        let id: String
        let name: String
        /// "A" in a superset (ADR-012).
        let letter: String?
        /// The moves allowed from here, also offered to VoiceOver.
        let moves: [ExerciseOrder.Move]
    }

    let rows: [Row]
    let disabled: Bool
    let drop: (IndexSet, Int) -> Void
    let move: (Row, ExerciseOrder.Move) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ForEach(rows) { row in
                        RowLabel(row: row)
                            .accessibilityActions {
                                ForEach(row.moves, id: \.self) { choice in
                                    Button(choice.title) { move(row, choice) }
                                }
                            }
                    }
                    .onMove { drop($0, $1) }
                } footer: {
                    Text("Ein Supersatz bewegt sich als Ganzes.")
                }
                .listRowBackground(Color.surface)
            }
            .scrollContentBackground(.hidden)
            .background(Color.paper)
            .environment(\.editMode, .constant(.active))
            .disabled(disabled)
            .navigationTitle("Reihenfolge")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Fertig", systemImage: "checkmark", role: .confirm) { dismiss() }
                }
            }
        }
    }
}

private struct RowLabel: View {
    let row: ExerciseOrderList.Row

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: Theme.Space.row) {
            if let letter = row.letter {
                Label(letter, systemImage: "link")
                    .typeRole(.footnote)
                    .foregroundStyle(Color.kraftInk)
                    .accessibilityLabel(Text("Supersatz \(letter)"))
            }
            Text(row.name)
                .typeRole(.body)
                .foregroundStyle(Color.ink)
        }
    }
}

/// "An den Anfang", "Nach oben", "Nach unten" where the exercise can go, for a menu or VoiceOver.
struct ExerciseMoveButtons: View {
    let moves: [ExerciseOrder.Move]
    let perform: (ExerciseOrder.Move) -> Void

    var body: some View {
        ForEach(moves, id: \.self) { move in
            Button(move.title, systemImage: move.systemImage) { perform(move) }
        }
    }
}
