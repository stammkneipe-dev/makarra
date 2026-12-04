import Foundation

/// The three suggested templates for someone without any (ADR-006). They live only in the app and
/// are saved as a template once chosen. Every id is a global catalog id from data/exercises.de.json.
struct Starter: Identifiable, Equatable, Sendable {
    enum ID: String, Sendable, CaseIterable {
        case fullBodyA
        case upperBodyB
        case legs
    }

    struct Entry: Equatable, Sendable {
        let exerciseID: String
        let name: String
        let sets: Int
        let reps: Int
        /// Target seconds of a hold (ADR-016); nil on a rep exercise.
        var holdS: Int? = nil
    }

    let id: ID
    let title: String
    let entries: [Entry]

    var items: [PlanItem] {
        entries.map { entry in
            if let seconds = entry.holdS {
                let hold = PlanItem.Hold(seconds: seconds, weightKg: nil, restSeconds: PlanItem.defaultRest)
                return PlanItem(exerciseID: entry.exerciseID, name: entry.name, targets: .hold(Array(repeating: hold, count: entry.sets)))
            }
            let lift = PlanItem.Lift(reps: entry.reps, weightKg: nil, restSeconds: PlanItem.defaultRest)
            return PlanItem(exerciseID: entry.exerciseID, name: entry.name, targets: .strength(Array(repeating: lift, count: entry.sets)))
        }
    }

    /// The plank and side bridge are holds in seconds (ADR-016).
    static let all: [Starter] = [
        Starter(id: .fullBodyA, title: String(localized: "Ganzkörper A"), entries: [
            Entry(exerciseID: "barbell-bench-press-medium-grip", name: String(localized: "Bankdrücken mit Langhantel, mittlerer Griff"), sets: 3, reps: 8),
            Entry(exerciseID: "bent-over-barbell-row", name: String(localized: "Langhantelrudern vorgebeugt"), sets: 3, reps: 8),
            Entry(exerciseID: "wide-grip-lat-pulldown", name: String(localized: "Latziehen mit breitem Griff"), sets: 3, reps: 10),
            Entry(exerciseID: "barbell-squat", name: String(localized: "Kniebeuge mit Langhantel"), sets: 3, reps: 8),
            Entry(exerciseID: "side-lateral-raise", name: String(localized: "Seitheben mit Kurzhanteln"), sets: 3, reps: 12),
            Entry(exerciseID: "standing-military-press", name: String(localized: "Schulterdrücken mit Langhantel, stehend"), sets: 3, reps: 8),
            Entry(exerciseID: "plank", name: String(localized: "Unterarmstütz"), sets: 3, reps: 1, holdS: 30),
        ]),
        Starter(id: .upperBodyB, title: String(localized: "Oberkörper B"), entries: [
            Entry(exerciseID: "incline-dumbbell-press", name: String(localized: "Kurzhantel-Schrägbankdrücken"), sets: 3, reps: 10),
            Entry(exerciseID: "seated-cable-rows", name: String(localized: "Rudern sitzend am Kabelzug"), sets: 3, reps: 10),
            Entry(exerciseID: "reverse-machine-flyes", name: String(localized: "Reverse Flys an der Maschine"), sets: 3, reps: 12),
            Entry(exerciseID: "dumbbell-bicep-curl", name: String(localized: "Kurzhantel-Curl"), sets: 3, reps: 10),
            Entry(exerciseID: "seated-triceps-press", name: String(localized: "Trizepsdrücken sitzend mit Kurzhantel"), sets: 3, reps: 10),
            Entry(exerciseID: "side-bridge", name: String(localized: "Seitstütz"), sets: 2, reps: 1, holdS: 30),
        ]),
        Starter(id: .legs, title: String(localized: "Beine"), entries: [
            Entry(exerciseID: "barbell-squat", name: String(localized: "Kniebeuge mit Langhantel"), sets: 3, reps: 8),
            Entry(exerciseID: "romanian-deadlift", name: String(localized: "Rumänisches Kreuzheben"), sets: 3, reps: 8),
            Entry(exerciseID: "leg-press", name: String(localized: "Beinpresse"), sets: 3, reps: 10),
            Entry(exerciseID: "lying-leg-curls", name: String(localized: "Liegendes Beinbeugen"), sets: 3, reps: 10),
            Entry(exerciseID: "standing-calf-raises", name: String(localized: "Stehendes Wadenheben an der Maschine"), sets: 3, reps: 12),
        ]),
    ]

    static func with(_ id: ID) -> Starter? { all.first { $0.id == id } }
}
