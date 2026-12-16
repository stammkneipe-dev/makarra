import Foundation

extension LoginState {
    /// `PATCH /api/profile` with only the weekly strength target changed. Shared by the plan start
    /// sheet and the Einführung, so the ring follows what the person chose.
    func setWeeklyStrengthTarget(_ target: Int) async throws(APIError) {
        guard case .signedIn(let profile) = state else { return }
        let update = ProfileUpdate(displayName: profile.displayName, heightCm: profile.heightCm, weeklyStrengthTarget: target)
        profileChanged(try await send(try encoded { () throws(UnencodableBody) in try .updateProfile(update) }))
    }
}
