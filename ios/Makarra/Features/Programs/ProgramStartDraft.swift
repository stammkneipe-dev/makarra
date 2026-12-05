import Foundation

/// The start sheet's state without SwiftUI, like `PlanDraft`. Days are none or exactly as many as
/// the plan has sessions per week; the API takes any count, the app keeps the week readable.
struct ProgramStartDraft: Equatable {
    /// One weight row: a main exercise, the suggestion from history, and what was typed.
    struct WeightRow: Equatable, Identifiable {
        let exerciseID: String
        let name: String
        var suggestionKg: Double?
        var text: String

        var id: String { exerciseID }
    }

    let source: NewProgramRunBody.Source
    let title: String
    let sessionsPerWeek: Int
    /// Dumbbell weights are per dumbbell; the sheet says so.
    let perDumbbell: Bool
    var fixedDays = false
    var weekdays: Set<Weekday> = []
    var progressive = true
    var weights: [WeightRow]
    /// Off unless the profile's weekly target differs from the plan's sessions per week.
    var setsWeeklyTarget: Bool
    var pausesRoutines = false
    let requestID: String

    init(program: Program, weeklyTarget: Int?, requestID: String = ProgramStartDraft.newRequestID()) {
        source = .program(id: program.id)
        title = program.shownTitle
        sessionsPerWeek = program.sessionsPerWeek
        perDumbbell = program.equipment == .dumbbells
        weights = program.mainExercises.filter { $0.durationS == nil }.map {
            WeightRow(exerciseID: $0.exerciseID, name: $0.displayName, suggestionKg: nil, text: "")
        }
        setsWeeklyTarget = weeklyTarget.map { $0 != program.sessionsPerWeek } ?? false
        self.requestID = requestID
    }

    /// "Wiederholen": the same copy, with the run's end weights filled in and editable.
    init(repeating run: ProgramRun, perDumbbell: Bool, weeklyTarget: Int?, requestID: String = ProgramStartDraft.newRequestID()) {
        source = .repeating(runID: run.id)
        title = run.title
        sessionsPerWeek = run.sessionsPerWeek
        self.perDumbbell = perDumbbell
        fixedDays = !run.weekdays.isEmpty
        weekdays = Set(run.weekdays)
        progressive = run.progressive
        weights = run.exercises.filter { $0.main && $0.durationS == nil }.map {
            WeightRow(exerciseID: $0.exerciseID, name: $0.displayName, suggestionKg: nil, text: WeightInput.text(for: $0.weightKg, locale: ProgramFormat.locale))
        }
        setsWeeklyTarget = weeklyTarget.map { $0 != run.sessionsPerWeek } ?? false
        self.requestID = requestID
    }

    var chosenDays: [Weekday] { fixedDays ? weekdays.sorted() : [] }

    var daysValid: Bool { !fixedDays || weekdays.count == sessionsPerWeek }

    var weightsValid: Bool { weights.allSatisfy { WeightInput.parse($0.text) != .invalid } }

    var canSave: Bool { daysValid && weightsValid }

    /// Active routines that plan on one of the chosen days.
    func overlapping(_ routines: [Template]) -> [(routine: Template, days: [Weekday])] {
        let chosen = Set(chosenDays)
        return routines.compactMap { routine in
            guard routine.isRoutine, !routine.paused else { return nil }
            let shared = chosen.intersection(routine.weekdays).sorted()
            return shared.isEmpty ? nil : (routine, shared)
        }
    }

    func body(replace: Bool) -> NewProgramRunBody? {
        guard canSave else { return nil }
        let start = weights.compactMap { row -> StartWeight? in
            guard case .value(let kg) = WeightInput.parse(row.text) else { return nil }
            return StartWeight(exerciseID: row.exerciseID, weightKg: kg)
        }
        return NewProgramRunBody(clientRequestID: requestID, source: source, weekdays: chosenDays, progressive: progressive, startWeights: start, replace: replace)
    }

    static func newRequestID() -> String {
        "app-" + UUID().uuidString.lowercased()
    }
}

extension Progression {
    /// The load the next session would use, as a start-weight hint.
    var suggestedWeightKg: Double? {
        switch self {
        case .noHistory: nil
        case .addWeight(let weight, _, _): weight
        case .addReps(let weight, _): weight
        case .repeat(let sets): sets.map(\.weightKg).max()
        }
    }
}
