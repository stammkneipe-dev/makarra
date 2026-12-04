import Foundation

/// Supersets of a logged workout (ADR-012): one `PATCH /api/session-exercises/:id` per entry whose
/// number changes, each followed by a reload like every other edit.
extension WorkoutEditor {
    private var entries: [WorkoutExercise] {
        if case .strength(let session) = workout { session.exercises } else { [] }
    }

    private var numbers: [Int?] { entries.map(\.superset) }

    private var strength: [Bool] { entries.map { $0.isTimed || $0.allSets.allSatisfy { $0.cardio == nil } } }

    /// "A", "B" for a superset member, nil for a plain entry.
    func letter(of entry: WorkoutExercise) -> String? {
        let flow = entries.indices.map { FlowExercise(superset: numbers[$0], strength: strength[$0], sets: []) }
        return entries.firstIndex { $0.id == entry.id }.flatMap { WorkoutFlow.letter(of: $0, in: flow) }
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
