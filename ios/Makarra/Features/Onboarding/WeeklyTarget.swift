import Foundation

extension LoginState {
    /// `PATCH /api/profile` with only the weekly strength target changed. Shared by the plan start
    /// sheet and the Einführung, so the ring follows what the person chose. Fails instead of
    /// returning silently when there is no signed-in profile to update (#37).
    func setWeeklyStrengthTarget(_ target: Int) async throws(APIError) {
        guard let profile else { throw .missingToken }
        let update = ProfileUpdate(displayName: profile.displayName, heightCm: profile.heightCm, weeklyStrengthTarget: target)
        profileChanged(try await send(try encoded { () throws(UnencodableBody) in try .updateProfile(update) }))
    }
}
