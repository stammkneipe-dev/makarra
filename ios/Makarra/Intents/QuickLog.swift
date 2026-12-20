import Foundation

/// The logic behind the Siri and Shortcuts intents, apart from the AppIntents runtime so tests can
/// drive it. Every answer is a sentence Siri can speak.
@MainActor
struct QuickLog {
    enum WeighInOutcome: Equatable {
        case saved(kg: Double, on: CalendarDate)
        case dateTaken(on: CalendarDate)
        case outOfRange
        case signedOut
        case failed(String)
    }

    let app: LoginState
    let now: @Sendable () -> Date
    /// Success side effects shared with the Wiegen sheet: Health export and widget refresh.
    /// Tests can replace it to observe the call without touching Health or WidgetKit.
    let onSaved: (@MainActor (_ kg: Double, _ measuredAt: Date) async -> Void)?

    init(
        app: LoginState,
        now: @escaping @Sendable () -> Date = { Date() },
        onSaved: (@MainActor (_ kg: Double, _ measuredAt: Date) async -> Void)? = nil
    ) {
        self.app = app
        self.now = now
        self.onSaved = onSaved
    }

    /// The same body as the Wiegen sheet: 30–300 kg, rounded to 0.1 kg, today in Berlin by default.
    func logWeight(_ kg: Double, on date: Date?) async -> WeighInOutcome {
        guard app.hasToken else { return .signedOut }
        let rounded = (kg * 10).rounded() / 10
        guard (30...300).contains(rounded) else { return .outOfRange }
        guard let day = CalendarDate.today(now: date ?? now()) else { return .failed(String(localized: "Kein gültiges Datum")) }
        let endpoint: Endpoint<Bodyweight>
        do {
            endpoint = try .createBodyweight(NewBodyweight(measuredOn: day, weightKg: rounded, notes: nil))
        } catch {
            return .failed(error.detail)
        }
        let started = app.sessionGeneration
        do {
            _ = try await app.send(endpoint)
            guard started == app.sessionGeneration else { return .signedOut }
            let measuredAt = date ?? now()
            if let onSaved {
                await onSaved(rounded, measuredAt)
            } else {
                await HealthSync(app: app).exportWeight(kg: rounded, at: measuredAt)
                await WidgetSync(app: app).refresh()
            }
            return .saved(kg: rounded, on: day)
        } catch {
            switch error {
            case .conflict: return .dateTaken(on: day)
            case .unauthorized, .missingToken: return .signedOut
            default: return .failed(error.userMessage)
            }
        }
    }

    /// Strength exercises from the catalog, filtered by name. Empty when signed out or offline.
    func exercises(matching text: String? = nil) async -> [Exercise] {
        guard app.hasToken else { return [] }
        await app.gymStore.load(using: app)
        guard let list = try? await app.send(.exercises(gymActive: app.gymStore.filtersExercises)) else { return [] }
        let strength = list.exercises.filter { $0.kind == .strength }
        guard let text, !text.isEmpty else { return strength }
        return ExerciseSearch.filter(strength, query: text)
    }
}

extension QuickLog.WeighInOutcome {
    func spoken(now: Date = Date()) -> String {
        switch self {
        case .saved(let kg, let day): String(localized: "\(LogFormat.kg(kg)) für \(day.name(.spoken, now: now)) gespeichert.")
        case .dateTaken(let day): String(localized: "Es gibt schon eine Wiegung für \(day.name(.spoken, now: now)). Ändere sie in der App.")
        case .outOfRange: String(localized: "Das Gewicht muss zwischen 30 und 300 kg liegen.")
        case .signedOut: SignInPrompt.spoken
        case .failed(let message): String(localized: "Nicht gespeichert: \(message)")
        }
    }
}

enum SignInPrompt {
    static let spoken = String(localized: "Bitte melde dich zuerst in Makarra mit deinem Token an.")
}


