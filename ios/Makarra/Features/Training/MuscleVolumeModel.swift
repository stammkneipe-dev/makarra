import Foundation
import Observation

/// Sets per muscle of the last eight weeks, shared by the card and its detail.
@MainActor
@Observable
final class MuscleVolumeModel {
    enum Content: Equatable {
        case loading
        case loaded(MuscleVolumeResponse)
        case failed(APIError)
    }

    static let weeks = 8

    private(set) var content: Content = .loading

    @ObservationIgnored let app: LoginState

    init(app: LoginState, content: Content = .loading) {
        self.app = app
        self.content = content
    }

    func load() async {
        do {
            content = .loaded(try await app.send(.muscleVolume(weeks: Self.weeks)))
        } catch {
            // A failed refresh keeps what is on screen.
            if case .loaded = content { return }
            content = .failed(error)
        }
    }
}

/// Navigation value for the detail of one muscle.
struct MuscleDetailRoute: Hashable {
    let muscle: Muscle
}
