import Foundation
import Observation

/// The Einstellungen tab: profile, tokens, account (docs/ios/plan.md, "Einstellungen").
/// Every request goes through `LoginState.send`, so a `401` here also ends the session.
@MainActor
@Observable
final class SettingsModel {
    struct Account: Sendable, Equatable {
        var profile: Profile
        /// From `GET /api/export`: `Profile` carries no email, and the delete must be confirmed with it.
        var email: String
        var tokens: [ApiTokenInfo]
    }

    enum Phase: Sendable, Equatable {
        case loading
        case loaded(Account)
        case failed(APIError)
    }

    private(set) var phase: Phase = .loading
    /// Field errors from the last profile save, keyed by `issues[].path`.
    private(set) var profileIssues: [String: String] = [:]
    private(set) var profileSaved = false
    /// A failed revoke or save without field issues; shown as an alert.
    var actionError: APIError?
    /// A failed account delete, shown under the email field. A wrong email is `.validation`.
    private(set) var deleteError: APIError?

    @ObservationIgnored private let app: LoginState

    init(app: LoginState) {
        self.app = app
    }

    var account: Account? {
        if case .loaded(let account) = phase { account } else { nil }
    }

    func load() async {
        let started = app.sessionGeneration
        async let profile = result(.profile)
        async let export = result(.export)
        async let tokens = result(.tokens)
        let loaded = await (profile, export, tokens)
        guard started == app.sessionGeneration else { return }
        do {
            let profile = try loaded.0.get()
            PlateSettingsStore.save(profile.plateSettings)
            phase = .loaded(Account(profile: profile, email: try loaded.1.get().user.email, tokens: try loaded.2.get().tokens))
        } catch {
            if account == nil { phase = .failed(error) } else { actionError = error }
        }
    }

    func saveProfile(_ draft: ProfileDraft) async {
        profileSaved = false
        let update: ProfileUpdate
        switch draft.parsed() {
        case .invalid(let issues):
            profileIssues = issues
            return
        case .valid(let parsed):
            update = parsed
        }
        let endpoint: Endpoint<Profile>
        do {
            endpoint = try .updateProfile(update)
        } catch {
            actionError = .invalidRequest(error.detail)
            return
        }
        let started = app.sessionGeneration
        do {
            let profile = try await app.send(endpoint)
            guard started == app.sessionGeneration else { return }
            PlateSettingsStore.save(profile.plateSettings)
            app.profileChanged(profile, from: started)
            profileIssues = [:]
            profileSaved = true
            if var account { account.profile = profile; phase = .loaded(account) }
        } catch {
            if case .validation(_, let issues) = error, !issues.isEmpty {
                profileIssues = Dictionary(issues.map { ($0.path, $0.message) }, uniquingKeysWith: { first, _ in first })
            } else {
                actionError = error
            }
        }
    }

    /// Fetches the account export for the share sheet. A failure (401, offline, 429) shows as the
    /// usual alert; a 401 still ends the session through `LoginState`.
    func export(now: Date = Date()) async -> SharedExport? {
        guard let date = CalendarDate.today(now: now) else { return nil }
        do {
            return SharedExport(data: try await app.sendData(.export), name: SharedExport.name(on: date))
        } catch {
            actionError = error
            return nil
        }
    }

    func revoke(_ token: ApiTokenInfo) async {
        do {
            _ = try await app.send(.revokeToken(id: token.id))
            let list = try await app.send(.tokens)
            if var account { account.tokens = list.tokens; phase = .loaded(account) }
        } catch {
            actionError = error
        }
    }

    func deleteAccount(email: String) async {
        deleteError = nil
        do {
            try await app.deleteAccount(email: email)
        } catch {
            deleteError = error
        }
    }

    func clearDeleteError() {
        deleteError = nil
    }

    func signOut() {
        app.signOut()
    }

    private func result<Response>(_ endpoint: Endpoint<Response>) async -> Result<Response, APIError> {
        do {
            return .success(try await app.send(endpoint))
        } catch {
            return .failure(error)
        }
    }
}

/// The profile form's text, parsed into a `ProfileUpdate` only when every field is valid.
/// Bounds match `PATCH /api/profile` in openapi.json.
struct ProfileDraft: Sendable, Equatable {
    static let targetRange = 1...14
    static let heightRange = 100...250

    var displayName: String
    var heightText: String
    var weeklyStrengthTarget: Int
    var barKg: Double
    var enabledPlatesKg: [Double]
    var plateColors: [String: String]
    var limitedJoints: [String]
    /// Kept to send `limited_joints` only when the user changed it.
    private let originalLimitedJoints: [String]

    init(_ profile: Profile) {
        displayName = profile.displayName
        heightText = profile.heightCm.map(String.init) ?? ""
        weeklyStrengthTarget = profile.weeklyStrengthTarget
        barKg = profile.plateSettings.barKg
        enabledPlatesKg = profile.plateSettings.enabledPlatesKg
        plateColors = profile.plateSettings.plateColors
        limitedJoints = profile.limitedJoints ?? []
        originalLimitedJoints = profile.limitedJoints ?? []
    }

    func colorKey(for plate: Double) -> String {
        PlateSettings(barKg: barKg, enabledPlatesKg: enabledPlatesKg, plateColors: plateColors).colorKey(for: plate)
    }

    mutating func setColor(_ plate: Double, key: String?) {
        let denom = PlateSettings.denomKey(plate)
        if let key {
            plateColors[denom] = key
        } else {
            plateColors.removeValue(forKey: denom)
        }
    }

    mutating func resetColors() {
        plateColors = [:]
    }

    var settings: PlateSettings {
        PlateSettings(barKg: barKg, enabledPlatesKg: enabledPlatesKg, plateColors: plateColors)
    }

    func plateEnabled(_ plate: Double) -> Bool { enabledPlatesKg.contains(plate) }

    mutating func setPlate(_ plate: Double, enabled: Bool) {
        if enabled {
            if !enabledPlatesKg.contains(plate) {
                enabledPlatesKg.append(plate)
                enabledPlatesKg.sort(by: >)
            }
        } else {
            enabledPlatesKg.removeAll { $0 == plate }
        }
    }

    enum Parsed: Sendable, Equatable {
        case valid(ProfileUpdate)
        /// Messages keyed like the server's `issues[].path`.
        case invalid([String: String])
    }

    func parsed() -> Parsed {
        var issues: [String: String] = [:]
        let name = displayName.trimmingCharacters(in: .whitespacesAndNewlines)
        if name.isEmpty || name.count > 80 {
            issues["display_name"] = String(localized: "1 bis 80 Zeichen.")
        }
        let heightTrimmed = heightText.trimmingCharacters(in: .whitespaces)
        var height: Int?
        if !heightTrimmed.isEmpty {
            if let value = Int(heightTrimmed), Self.heightRange.contains(value) {
                height = value
            } else {
                issues["height_cm"] = String(localized: "Ganze Zahl von 100 bis 250 cm, oder leer.")
            }
        }
        if !Self.targetRange.contains(weeklyStrengthTarget) {
            issues["weekly_strength_target"] = String(localized: "1 bis 14.")
        }
        if !PlateSettings.barRange.contains(barKg) || abs(barKg * 2 - (barKg * 2).rounded()) > 0.000_001 {
            issues["bar_weight_kg"] = String(localized: "0 bis 50 kg in 0,5er-Schritten.")
        }
        guard issues.isEmpty else { return .invalid(issues) }
        let sortedJoints = limitedJoints.sorted()
        return .valid(ProfileUpdate(
            displayName: name, heightCm: height, weeklyStrengthTarget: weeklyStrengthTarget,
            barWeightKg: barKg, enabledPlatesKg: PlateSettings.allPlates.filter(enabledPlatesKg.contains),
            plateColors: plateColors.filter { PlateSettings.paletteKeys.contains($0.value) },
            limitedJoints: sortedJoints == originalLimitedJoints.sorted() ? nil : sortedJoints
        ))
    }
}
