import Foundation

/// A row of a finished strength workout's detail (#228): an entry the session logged, or a plan
/// exercise with no entry. Display only; the server stores nothing for "nicht gemacht".
enum DetailEntry: Equatable, Identifiable {
    case done(WorkoutExercise)
    case notDone(PlanExercise)

    var id: String {
        switch self {
        case .done(let entry): "done:" + entry.id
        case .notDone(let planned): "planned:" + planned.id
        }
    }
}

/// Merges the plan a session finished into its logged entries (#228, option A).
enum PlannedEntries {
    /// The plan linked to this session by `session_id`, if any.
    static func plan(of sessionID: String, in plans: [Plan]) -> Plan? {
        plans.first { $0.sessionID == sessionID }
    }

    /// The logged entries in their own order, untouched. Each plan exercise without an entry sits
    /// right after the entry of the plan exercise before it, or first when none before it was done.
    /// An entry answers for one plan exercise of the same exercise, first come first served, so a
    /// plan holding an exercise twice needs two entries. Planned but undone sets of a done exercise
    /// are not shown. Without a plan: the entries alone.
    static func merge(_ entries: [WorkoutExercise], plan: Plan?) -> [DetailEntry] {
        guard let plan else { return entries.map(DetailEntry.done) }
        var used = Set<Int>()
        var leading: [PlanExercise] = []
        var after: [Int: [PlanExercise]] = [:]
        var anchor: Int?
        for planned in plan.exercises.sorted(by: { $0.position < $1.position }) {
            if let index = entries.indices.first(where: { !used.contains($0) && entries[$0].exerciseID == planned.exerciseID }) {
                used.insert(index)
                anchor = index
            } else if let anchor {
                after[anchor, default: []].append(planned)
            } else {
                leading.append(planned)
            }
        }
        return leading.map(DetailEntry.notDone) + entries.indices.flatMap { index in
            [DetailEntry.done(entries[index])] + (after[index] ?? []).map(DetailEntry.notDone)
        }
    }

    /// A planned set as logged when it is added afterwards; no planned weight logs bodyweight.
    static func newSet(_ planned: PlanSet, timed: Bool) -> NewSet {
        if timed { return .hold(seconds: planned.durationS ?? HoldFormat.starter, weightKg: planned.weightKg ?? 0) }
        if let interval = planned.cardio { return .cardio(interval) }
        return .strength(reps: planned.reps, weightKg: planned.weightKg ?? 0)
    }
}
