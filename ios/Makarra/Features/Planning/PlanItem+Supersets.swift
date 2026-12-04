import Foundation

/// Supersets in the planning sheet (ADR-012), with the same rules as the live workout.
extension PlanItem {
    /// The item with its superset number, for building items from a template or workout.
    func grouped(_ number: Int?) -> PlanItem {
        var item = self
        item.superset = number
        return item
    }
}

extension PlanDraft {
    private var flow: [FlowExercise] {
        items.map { FlowExercise(superset: $0.superset, strength: !$0.isCardio, sets: []) }
    }

    /// "A", "B" for a superset member, nil for a plain item.
    func letter(of item: PlanItem) -> String? {
        items.firstIndex { $0.id == item.id }.flatMap { WorkoutFlow.letter(of: $0, in: flow) }
    }

    func canLink(_ item: PlanItem) -> Bool {
        items.firstIndex { $0.id == item.id }.map { linked(at: $0) != nil } ?? false
    }

    /// "Mit nächster Übung verbinden".
    mutating func link(_ item: PlanItem) {
        guard let index = items.firstIndex(where: { $0.id == item.id }), let numbers = linked(at: index) else { return }
        apply(numbers)
    }

    /// "Supersatz auflösen".
    mutating func unlink(_ item: PlanItem) {
        guard let index = items.firstIndex(where: { $0.id == item.id }) else { return }
        apply(SupersetLinks.unlinked(items.map(\.superset), at: index))
    }

    private func linked(at index: Int) -> [Int?]? {
        SupersetLinks.linked(items.map(\.superset), strength: items.map { !$0.isCardio }, at: index)
    }

    private mutating func apply(_ numbers: [Int?]) {
        for index in items.indices { items[index].superset = numbers[index] }
    }

    func canMove(_ item: PlanItem, _ move: ExerciseOrder.Move) -> Bool {
        items.firstIndex { $0.id == item.id }.map { ExerciseOrder.canMove(flow, at: $0, move) } ?? false
    }

    /// "An den Anfang", "Nach oben", "Nach unten" (issue #92); a superset moves as a block.
    mutating func move(_ item: PlanItem, _ move: ExerciseOrder.Move) {
        guard let index = items.firstIndex(where: { $0.id == item.id }) else { return }
        apply(ExerciseOrder.moved(flow, at: index, move))
    }

    /// A drag in the list, in `List.onMove` offsets; a drop inside a group lands after it.
    mutating func moveItems(from source: IndexSet, to destination: Int) {
        guard let index = source.first else { return }
        apply(ExerciseOrder.dropped(flow, from: index, to: destination))
    }

    private mutating func apply(_ reordered: ExerciseOrder.Reordered?) {
        guard let reordered else { return }
        items = reordered.apply(items, superset: \.superset)
    }
}
