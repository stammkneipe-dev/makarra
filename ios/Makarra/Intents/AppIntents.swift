import AppIntents
import CoreSpotlight
import Foundation
import Observation

/// What an intent asks the visible app to do. `MainTabs` switches to the request's destination;
/// the tab (`KraftView`, `PlanTab`, `TrackingView`) clears it once handled, so a request survives
/// a cold launch until the views exist.
@MainActor
@Observable
final class IntentRouter {
    enum Request: Equatable {
        case startWorkout
        /// Opens the add sheet of one tracker.
        case addEntry(Tracker)
        /// Opens a program's detail in the Plan tab, for example after a redeemed code.
        case showProgram(id: String)
        /// An old tab name from a link or saved state, mapped to its new home.
        case legacy(LegacyTab)

        var destination: AppDestination {
            switch self {
            case .startWorkout: .heute
            case .addEntry: .progress(.body)
            case .showProgram: .plan
            case .legacy(let tab): tab.destination
            }
        }
    }

    static let shared = IntentRouter()

    var pending: Request?
    /// Bumped when the program list changed outside the Plan tab (a redeemed code); it reloads.
    var programsChanged = 0
    /// Bumped when a confirmed coach change touched plans; Heute and Plan reload on it.
    var plansChanged = 0

    /// The app side of `StartWorkoutIntent`: queues the request for the Kraft tab.
    func startWorkout(signedIn: Bool) -> Bool {
        guard signedIn else { return false }
        pending = .startWorkout
        return true
    }

    /// The app side of `AddEntryIntent`: queues the tracker's add sheet for the Tracking tab.
    func addEntry(_ tracker: Tracker, signedIn: Bool) -> Bool {
        guard signedIn else { return false }
        pending = .addEntry(tracker)
        return true
    }
}

/// "Fahrt eintragen", "Schwimmen eintragen": opens the Tracking tab with the tracker's add sheet. Logging a weight
/// without opening the app stays `LogWeightIntent`.
struct AddEntryIntent: AppIntent {
    static let title: LocalizedStringResource = "Eintrag hinzufügen"
    static let description = IntentDescription("Öffnet Makarra unter Fortschritt → Körper mit dem Formular für einen neuen Eintrag.")
    static let supportedModes: IntentModes = .foreground

    @Parameter(title: "Tracker")
    var tracker: Tracker

    init() {}

    init(tracker: Tracker) {
        self.tracker = tracker
    }

    static var parameterSummary: some ParameterSummary {
        Summary("\(\.$tracker) eintragen")
    }

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        let opened = IntentRouter.shared.addEntry(tracker, signedIn: SessionCoordinator.shared.session.hasToken)
        return .result(dialog: IntentDialog(stringLiteral: opened ? tracker.addLabel : SignInPrompt.spoken))
    }
}

extension Tracker: AppEnum {
    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Tracker"
    static let caseDisplayRepresentations: [Tracker: DisplayRepresentation] = [
        .weight: DisplayRepresentation(title: "Gewicht", image: .init(systemName: "scalemass")),
        .measurements: DisplayRepresentation(title: "Maße", image: .init(systemName: "ruler")),
        .bike: DisplayRepresentation(title: "Rad", image: .init(systemName: "bicycle")),
        .swim: DisplayRepresentation(title: "Schwimmen", image: .init(systemName: "figure.pool.swim")),
    ]
}

/// "Wiegen 78,4": posts the same body as the Wiegen sheet without opening the app.
struct LogWeightIntent: AppIntent {
    static let title: LocalizedStringResource = "Gewicht eintragen"
    static let description = IntentDescription("Trägt eine Wiegung in Makarra ein.")

    @Parameter(title: "Gewicht (kg)", inclusiveRange: (30, 300))
    var kg: Double

    @Parameter(title: "Datum")
    var date: Date?

    init() {}

    init(kg: Double, date: Date? = nil) {
        self.kg = kg
        self.date = date
    }

    static var parameterSummary: some ParameterSummary {
        Summary("\(\.$kg) kg eintragen") {
            \.$date
        }
    }

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        let outcome = await QuickLog(app: SessionCoordinator.shared.session).logWeight(kg, on: date)
        return .result(dialog: IntentDialog(stringLiteral: outcome.spoken()))
    }
}

/// A catalog exercise for Spotlight and Shortcuts.
struct ExerciseEntity: AppEntity, IndexedEntity {
    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Übung"
    static let defaultQuery = ExerciseQuery()

    let id: String
    let name: String
    let muscleGroup: String

    init(_ exercise: Exercise) {
        id = exercise.id
        name = exercise.displayName
        muscleGroup = exercise.muscleGroup
    }

    var displayRepresentation: DisplayRepresentation {
        DisplayRepresentation(title: "\(name)", subtitle: "\(muscleGroup)")
    }
}

struct ExerciseQuery: EntityStringQuery {
    init() {}

    @MainActor
    func entities(for identifiers: [String]) async throws -> [ExerciseEntity] {
        let wanted = Set(identifiers)
        return await QuickLog(app: SessionCoordinator.shared.session).exercises().filter { wanted.contains($0.id) }.map(ExerciseEntity.init)
    }

    @MainActor
    func entities(matching string: String) async throws -> [ExerciseEntity] {
        await QuickLog(app: SessionCoordinator.shared.session).exercises(matching: string).map(ExerciseEntity.init)
    }

    @MainActor
    func suggestedEntities() async throws -> [ExerciseEntity] {
        await QuickLog(app: SessionCoordinator.shared.session).exercises().prefix(20).map(ExerciseEntity.init)
    }
}

/// German phrases for Siri and the Shortcuts app. Each phrase must name the app.
struct MakarraShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: LogWeightIntent(),
            phrases: ["Wiegen in \(.applicationName)", "Gewicht in \(.applicationName) eintragen"],
            shortTitle: "Wiegen",
            systemImageName: "scalemass"
        )
        AppShortcut(
            intent: AddEntryIntent(tracker: .bike),
            phrases: ["Fahrt in \(.applicationName) eintragen", "Neue Fahrt in \(.applicationName)"],
            shortTitle: "Neue Fahrt",
            systemImageName: "bicycle"
        )
        AppShortcut(
            intent: AddEntryIntent(tracker: .swim),
            phrases: ["Schwimmen in \(.applicationName) eintragen", "Schwimmen eintragen in \(.applicationName)"],
            shortTitle: "Schwimmen eintragen",
            systemImageName: "figure.pool.swim"
        )
        AppShortcut(
            intent: StartWorkoutIntent(),
            phrases: ["Training starten in \(.applicationName)", "\(.applicationName) Training starten"],
            shortTitle: "Training starten",
            systemImageName: "dumbbell"
        )
        AppShortcut(
            intent: SkipRestIntent(),
            phrases: ["Pause überspringen in \(.applicationName)"],
            shortTitle: "Pause überspringen",
            systemImageName: "forward.end"
        )
    }
}

/// Puts the strength catalog into Spotlight. Runs after sign-in and on each launch; failures only
/// cost search results.
enum ExerciseIndex {
    @MainActor
    static func refresh(app: LoginState) async {
        let exercises = await QuickLog(app: app).exercises()
        guard !exercises.isEmpty else { return }
        try? await CSSearchableIndex.default().indexAppEntities(exercises.map(ExerciseEntity.init))
    }
}
