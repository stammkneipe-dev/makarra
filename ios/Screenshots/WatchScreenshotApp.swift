import SwiftUI

@MainActor
private final class ScreenshotChannel: WatchChannel {
    var onReceive: (@MainActor (Data) -> Void)?
    var onConnect: (@MainActor () -> Void)?
    func deliver(_ data: Data) {}
}

private enum ScreenshotScreen: String {
    case set
    case rest
    case done
}

private enum ScreenshotLocale: String {
    case german = "de-DE"
    case english = "en-US"
    case spanish = "es-ES"
    case mexican = "es-MX"

    var bench: String {
        switch self {
        case .german: "Bankdrücken mit Langhantel"
        case .english: "Barbell bench press"
        case .spanish, .mexican: "Press de banca con barra"
        }
    }

    var row: String {
        switch self {
        case .german: "Rudern"
        case .english: "Barbell row"
        case .spanish, .mexican: "Remo con barra"
        }
    }

    func setLabel(_ number: Int) -> String {
        switch self {
        case .german: "Satz \(number)"
        case .english: "Set \(number)"
        case .spanish, .mexican: "Serie \(number)"
        }
    }
}

@main
struct WatchScreenshotApp: App {
    @State private var model: WatchWorkoutModel

    init() {
        let environment = ProcessInfo.processInfo.environment
        let locale = ScreenshotLocale(rawValue: environment["MAKARRA_SHOT_LOCALE"] ?? "de-DE")
        let screen = ScreenshotScreen(rawValue: environment["MAKARRA_SHOT_SCREEN"] ?? "set")
        guard let locale, let screen else { preconditionFailure("Invalid screenshot locale or screen") }
        let next = WatchSnapshot.NextSet(
            target: SetTarget(exercise: UUID(), set: UUID()),
            heading: screen == .rest ? locale.row : locale.bench,
            label: locale.setLabel(screen == .rest ? 2 : 1),
            reps: 8, weightKg: 80, warmup: false, cardio: false
        )
        let snapshot = WatchSnapshot(
            title: "Screenshot demo",
            next: screen == .done ? nil : next,
            restEndsAt: screen == .rest ? Date().addingTimeInterval(75) : nil,
            setsDone: screen == .done ? 3 : screen == .rest ? 1 : 0,
            setsTotal: 3, clientRequestID: "screenshot-demo", recorder: .off,
            workSetsDone: screen == .done ? 3 : screen == .rest ? 1 : 0
        )
        let workout = WatchWorkoutModel(channel: ScreenshotChannel())
        workout.apply(.workout(snapshot))
        _model = State(initialValue: workout)
    }

    var body: some Scene {
        WindowGroup { WorkoutRoot(model: model) }
    }
}
