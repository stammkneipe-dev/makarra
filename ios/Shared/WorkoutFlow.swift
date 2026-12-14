import Foundation

/// One set as the training flow sees it, free of app types so the watch can share the rules.
struct FlowSet: Equatable, Sendable {
    let done: Bool
    let warmup: Bool
    let cardio: Bool
    let restSeconds: Int
}

struct FlowExercise: Equatable, Sendable {
    let superset: Int?
    let strength: Bool
    let sets: [FlowSet]
    /// Work sets that left this entry in an earlier swap (issue #276); rounds count from it.
    var roundOffset: Int = 0
}

struct SetPath: Equatable, Sendable {
    let exercise: Int
    let set: Int
}

/// What follows checking off a set: a rest, or straight on to the next exercise of the superset
/// round, with no countdown, gong, or notification (ADR-012). A cardio set rests like any other;
/// its time runs on the stopwatch before it is checked off (issue #93).
enum AfterSet: Codable, Equatable, Sendable {
    case rest(seconds: Int)
    /// The cardio countdown of a phone before issue #93. Never produced any more; it stays so a
    /// watch still decodes the steps of such a phone.
    case interval(seconds: Int)
    case next
}

/// The order of a live workout: which set comes next and what follows a checked set.
enum WorkoutFlow {
    /// Superset members are lettered A–D, so a group has at most four (ADR-012).
    static let maxMembers = 4
    private static let letters = ["A", "B", "C", "D"]

    /// Exercise indexes in workout order, one block per plain exercise and one per superset: a run
    /// of adjacent strength exercises with the same number. A lone number is a plain exercise.
    static func blocks(_ exercises: [FlowExercise]) -> [[Int]] {
        var blocks: [[Int]] = []
        for (index, exercise) in exercises.enumerated() {
            if let number = exercise.superset, exercise.strength,
               let last = blocks.last, let previous = last.last, last.count < maxMembers,
               exercises[previous].strength, exercises[previous].superset == number {
                blocks[blocks.count - 1].append(index)
            } else {
                blocks.append([index])
            }
        }
        return blocks
    }

    /// Plain exercise: its first open set, warm-ups in front. Superset: the members' open warm-ups
    /// in order, then round by round each member that still has an open r-th work set.
    static func nextOpenSet(_ exercises: [FlowExercise]) -> SetPath? {
        for block in blocks(exercises) {
            if let path = nextOpenSet(in: block, of: exercises) { return path }
        }
        return nil
    }

    /// `path` is already marked done. In a superset a round rests only once no member has its
    /// round's work set open; the rest is that of the set that closed the round.
    static func after(_ path: SetPath, in exercises: [FlowExercise]) -> AfterSet {
        let set = exercises[path.exercise].sets[path.set]
        guard !set.cardio, !set.warmup, let block = group(of: path.exercise, in: exercises),
              let round = roundOf(path, in: exercises)
        else { return .rest(seconds: set.restSeconds) }
        let open = block.contains { member in
            let work = workSets(exercises[member])
            let index = round - exercises[member].roundOffset
            return index >= 0 && index < work.count && !exercises[member].sets[work[index]].done
        }
        return open ? .next : .rest(seconds: set.restSeconds)
    }

    /// The superset round of a work set, counted from the entry's offset so a split stays aligned.
    private static func roundOf(_ path: SetPath, in exercises: [FlowExercise]) -> Int? {
        workSets(exercises[path.exercise]).firstIndex(of: path.set).map { $0 + exercises[path.exercise].roundOffset }
    }

    /// "A1", "B2" for work sets of superset members, nil for plain exercises and warm-ups.
    static func label(_ path: SetPath, in exercises: [FlowExercise]) -> String? {
        guard let letter = letter(of: path.exercise, in: exercises),
              let round = roundOf(path, in: exercises)
        else { return nil }
        return letter + String(round + 1)
    }

    /// The member letter of a superset exercise, nil for a plain one.
    static func letter(of exercise: Int, in exercises: [FlowExercise]) -> String? {
        guard let block = group(of: exercise, in: exercises), let position = block.firstIndex(of: exercise) else { return nil }
        return letters[position]
    }

    /// The superset holding the exercise, nil when it is plain.
    static func group(of exercise: Int, in exercises: [FlowExercise]) -> [Int]? {
        blocks(exercises).first { $0.count > 1 && $0.contains(exercise) }
    }

    private static func workSets(_ exercise: FlowExercise) -> [Int] {
        exercise.sets.indices.filter { !exercise.sets[$0].warmup }
    }

    private static func nextOpenSet(in block: [Int], of exercises: [FlowExercise]) -> SetPath? {
        if block.count == 1, let only = block.first {
            return exercises[only].sets.firstIndex { !$0.done }.map { SetPath(exercise: only, set: $0) }
        }
        for member in block {
            if let set = exercises[member].sets.firstIndex(where: { $0.warmup && !$0.done }) {
                return SetPath(exercise: member, set: set)
            }
        }
        let rounds = block.map { workSets(exercises[$0]).count + exercises[$0].roundOffset }.max() ?? 0
        for round in 0..<rounds {
            for member in block {
                let work = workSets(exercises[member])
                let index = round - exercises[member].roundOffset
                if index >= 0, index < work.count, !exercises[member].sets[work[index]].done {
                    return SetPath(exercise: member, set: work[index])
                }
            }
        }
        return nil
    }
}

/// Reordering exercises (issue #92), the same rules for the live workout, the plan editor, and a
/// logged workout. A superset moves as one block, and nothing lands inside a foreign group: a drop
/// between two members lands after the group.
enum ExerciseOrder {
    enum Move: CaseIterable, Sendable {
        case top
        case up
        case down

        var title: String {
            switch self {
            case .top: String(localized: "An den Anfang")
            case .up: String(localized: "Nach oben")
            case .down: String(localized: "Nach unten")
            }
        }

        var systemImage: String {
            switch self {
            case .top: "arrow.up.to.line"
            case .up: "arrow.up"
            case .down: "arrow.down"
            }
        }
    }

    /// The new order as old indexes, and the superset numbers in that new order. Numbers stay,
    /// except where a block would touch a neighbor with the same number: a plain entry then loses
    /// its stray number and a group gets a free one, so no two blocks merge by moving.
    struct Reordered: Equatable, Sendable {
        let order: [Int]
        let supersets: [Int?]

        /// `items` in the new order with the new numbers; `items` is what `order` indexes.
        func apply<Item>(_ items: [Item], superset: WritableKeyPath<Item, Int?>) -> [Item] {
            zip(order, supersets).map { index, number in
                var item = items[index]
                item[keyPath: superset] = number
                return item
            }
        }
    }

    static func moved(_ exercises: [FlowExercise], at index: Int, _ move: Move) -> Reordered? {
        let blocks = WorkoutFlow.blocks(exercises)
        guard let from = blocks.firstIndex(where: { $0.contains(index) }) else { return nil }
        let gap = switch move {
        case .top: 0
        case .up: from - 1
        case .down: from + 2
        }
        return placed(exercises, blocks: blocks, from: from, gap: gap)
    }

    /// A drag of the entry at `source` to before `destination`, in `List.onMove` offsets.
    static func dropped(_ exercises: [FlowExercise], from source: Int, to destination: Int) -> Reordered? {
        let blocks = WorkoutFlow.blocks(exercises)
        guard let from = blocks.firstIndex(where: { $0.contains(source) }) else { return nil }
        // Every block starting before the drop lies in front of it, a group the drop splits too.
        let gap = blocks.filter { ($0.first ?? 0) < destination }.count
        return placed(exercises, blocks: blocks, from: from, gap: gap)
    }

    static func canMove(_ exercises: [FlowExercise], at index: Int, _ move: Move) -> Bool {
        moved(exercises, at: index, move) != nil
    }

    /// Moves block `from` into the gap before block `gap`; nil when it would stay where it is.
    private static func placed(_ exercises: [FlowExercise], blocks: [[Int]], from: Int, gap: Int) -> Reordered? {
        guard gap >= 0, gap <= blocks.count, gap != from, gap != from + 1 else { return nil }
        var next = blocks
        let block = next.remove(at: from)
        next.insert(block, at: gap > from ? gap - 1 : gap)
        guard let supersets = numbers(next, of: exercises) else { return nil }
        return Reordered(order: next.flatMap { $0 }, supersets: supersets)
    }

    private static func numbers(_ blocks: [[Int]], of exercises: [FlowExercise]) -> [Int?]? {
        var used = Set(exercises.compactMap(\.superset))
        var out: [Int?] = []
        for block in blocks {
            var numbers = block.map { exercises[$0].superset }
            if let number = numbers.first ?? nil, let previous = out.last ?? nil, number == previous {
                if block.count == 1 {
                    numbers = [nil]
                } else {
                    guard let fresh = SupersetLinks.numbers.first(where: { !used.contains($0) }) else { return nil }
                    used.insert(fresh)
                    numbers = block.map { _ in fresh }
                }
            }
            out += numbers
        }
        return out
    }
}

/// "Mit nächster Übung verbinden" and "Supersatz auflösen" on a list of superset numbers, the
/// same rules for the live workout, the plan editor, and a logged workout (ADR-012).
enum SupersetLinks {
    static let numbers = 1...15

    /// The numbers after joining the entry with the next one, nil when that is not allowed: a
    /// cardio entry, already joined, or a group past four members.
    static func linked(_ current: [Int?], strength: [Bool], at index: Int) -> [Int?]? {
        let next = index + 1
        guard next < current.count, strength[index], strength[next] else { return nil }
        if let number = current[index], current[next] == number { return nil }
        let merged = run(current, at: index) + run(current, at: next)
        let fresh = numbers.first { !current.contains($0) }
        for candidate in [current[index], current[next], fresh] {
            guard let number = candidate else { continue }
            var out = current
            for member in merged { out[member] = number }
            if run(out, at: index) == merged { return merged.count <= WorkoutFlow.maxMembers ? out : nil }
        }
        return nil
    }

    /// Every member of the entry's group leaves it.
    static func unlinked(_ current: [Int?], at index: Int) -> [Int?] {
        var out = current
        for member in run(current, at: index) { out[member] = nil }
        return out
    }

    /// The adjacent entries with the same number as `index`, or just `index` without one.
    static func run(_ current: [Int?], at index: Int) -> [Int] {
        guard let number = current[index] else { return [index] }
        var low = index
        while low > 0, current[low - 1] == number { low -= 1 }
        var high = index
        while high + 1 < current.count, current[high + 1] == number { high += 1 }
        return Array(low...high)
    }
}
