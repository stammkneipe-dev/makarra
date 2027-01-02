import Foundation

/// Supersets of a logged workout (ADR-012): one `PATCH /api/session-exercises/:id` per entry whose
/// number changes, each followed by a reload like every other edit. The order of the entries too.
extension WorkoutEditor {
    private var entries: [WorkoutExercise] {
        if case .strength(let session) = workout { session.exercises } else { [] }
    }

    private var numbers: [Int?] { entries.map(\.superset) }

    private var strength: [Bool] { entries.map { $0.isTimed || $0.allSets.allSatisfy { $0.cardio == nil } } }

    private var flow: [FlowExercise] {
        zip(numbers, strength).map { FlowExercise(superset: $0, strength: $1, sets: []) }
    }

    /// "A", "B" for a superset member, nil for a plain entry.
    func letter(of entry: WorkoutExercise) -> String? {
        entries.firstIndex { $0.id == entry.id }.flatMap { WorkoutFlow.letter(of: $0, in: flow) }
    }

    func partners(of entry: WorkoutExercise) -> [String] {
        guard let index = entries.firstIndex(where: { $0.id == entry.id }),
              let group = WorkoutFlow.group(of: index, in: flow)
        else { return [] }
        return group.filter { $0 != index }.map { entries[$0].displayName }
    }

    func canMove(_ entry: WorkoutExercise, _ move: ExerciseOrder.Move) -> Bool {
        entries.firstIndex { $0.id == entry.id }.map { ExerciseOrder.canMove(flow, at: $0, move) } ?? false
    }

    /// "An den Anfang", "Nach oben", "Nach unten" (issue #92): one `PATCH /api/sessions/:id` with
    /// the whole order, then a reload.
    func move(_ entry: WorkoutExercise, _ move: ExerciseOrder.Move) async {
        guard let index = entries.firstIndex(where: { $0.id == entry.id }) else { return }
        await send(ExerciseOrder.moved(flow, at: index, move))
    }

    /// A drag in edit mode, in `List.onMove` offsets of the entries.
    func moveEntries(from source: IndexSet, to destination: Int) async {
        guard let index = source.first else { return }
        await send(ExerciseOrder.dropped(flow, from: index, to: destination))
    }

    private func send(_ reordered: ExerciseOrder.Reordered?) async {
        guard let reordered else { return }
        let order = zip(reordered.order, reordered.supersets).map { EntryOrder(id: entries[$0].id, superset: $1) }
        do {
            await write(try .reorderSession(id: workout.id, order))
        } catch {
            fail(.invalidRequest(error.detail))
        }
    }

    func canLink(_ entry: WorkoutExercise) -> Bool {
        entries.firstIndex { $0.id == entry.id }.map { SupersetLinks.linked(numbers, strength: strength, at: $0) != nil } ?? false
    }

    /// "Mit nächster Übung verbinden".
    func link(_ entry: WorkoutExercise) async {
        guard let index = entries.firstIndex(where: { $0.id == entry.id }),
              let next = SupersetLinks.linked(numbers, strength: strength, at: index)
        else { return }
        await send(next)
    }

    /// "Supersatz auflösen".
    func unlink(_ entry: WorkoutExercise) async {
        guard let index = entries.firstIndex(where: { $0.id == entry.id }) else { return }
        await send(SupersetLinks.unlinked(numbers, at: index))
    }

    private func send(_ next: [Int?]) async {
        let changed = zip(entries, next).filter { $0.0.superset != $0.1 }
        for (entry, number) in changed {
            do {
                await write(try .setSuperset(entryID: entry.id, number))
            } catch {
                fail(.invalidRequest(error.detail))
                return
            }
        }
    }
}
