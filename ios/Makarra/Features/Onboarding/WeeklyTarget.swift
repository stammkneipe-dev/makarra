import Foundation

extension LoginState {
    /// `PATCH /api/profile` with only the weekly strength target changed. Shared by the plan start
    /// sheet and the Einführung, so the ring follows what the person chose and newer profile
    /// fields on the server stay untouched (finding #26).
    func setWeeklyStrengthTarget(_ target: Int) async throws(APIError) {
        guard case .signedIn = state else { return }
        let started = sessionGeneration
        let profile = try await send(try encoded { () throws(UnencodableBody) in try .updateWeeklyStrengthTarget(target) })
        profileChanged(profile, from: started)
    }
}
