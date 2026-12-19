import Foundation

/// Applies edits made after the first finish attempt to the session the replayed POST returned
/// (#25), so newer sets and changes survive instead of being cleared with the draft.
extension TrainingModel {
    func reconcile(newer: WorkoutDraft, submitted: WorkoutDraft.Submitted, saved: Workout) async throws(APIError) {
        guard case .strength(let session) = saved,
              let current = WorkoutDraft.Submitted(from: newer)
        else { return }
        let savedEntries = session.exercises
        var used = Set<String>()
        for exercise in current.exercises {
            let match = savedEntries.firstIndex { entry in
                !used.contains(entry.id) && entry.exerciseID == exercise.exerciseID
            }
            guard let index = match else {
                // A newly added exercise (or a swapped-in catalog id): append it to the saved session.
                let body = exercise.body
                _ = try await app.send(try encoded { () throws(UnencodableBody) in
                    try .addSessionExercise(sessionID: session.id, body)
                })
                continue
            }
            let entry = savedEntries[index]
            used.insert(entry.id)
            if exercise.superset != entry.superset {
                _ = try await app.send(try encoded { () throws(UnencodableBody) in
                    try .setSuperset(entryID: entry.id, exercise.superset)
                })
            }
            try await reconcileSets(
                entryID: entry.id, warmup: true, current: exercise.warmupSets,
                existing: entry.warmupSets, timed: entry.isTimed
            )
            try await reconcileSets(
                entryID: entry.id, warmup: false, current: exercise.sets,
                existing: entry.sets, timed: entry.isTimed
            )
        }
        // Entries that no longer have any logged set are removed from the saved session.
        for entry in savedEntries where !used.contains(entry.id) {
            _ = try await app.send(.deleteSessionExercise(id: entry.id))
        }
    }

    private func reconcileSets(
        entryID: String,
        warmup: Bool,
        current: [WorkoutDraft.Submitted.Set],
        existing: [SetEntry],
        timed: Bool
    ) async throws(APIError) {
        for (offset, set) in current.enumerated() {
            if offset < existing.count {
                let old = WorkoutDraft.Submitted.Set(existing[offset], timed: timed)
                guard old != set else { continue }
                _ = try await app.send(try encoded { () throws(UnencodableBody) in
                    try .updateSet(id: existing[offset].id, set.rated.set, warmup: warmup)
                })
            } else {
                _ = try await app.send(try encoded { () throws(UnencodableBody) in
                    try .appendSet(entryID: entryID, set.rated.set, warmup: warmup)
                })
            }
        }
        if current.count < existing.count {
            for extra in existing[current.count...] {
                _ = try await app.send(.deleteSet(id: extra.id))
            }
        }
    }
}
