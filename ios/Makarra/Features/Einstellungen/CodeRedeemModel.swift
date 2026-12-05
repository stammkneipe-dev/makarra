import Foundation
import Observation

/// "Code einlösen" in Einstellungen → Konto: sends one code and keeps what it unlocked or why not.
@MainActor
@Observable
final class CodeRedeemModel {
    enum Phase: Sendable, Equatable {
        case editing
        case redeeming
        case redeemed(CodeRedemption)
        case failed(String)
    }

    var code = ""
    private(set) var phase: Phase = .editing

    @ObservationIgnored private let app: LoginState

    init(app: LoginState) {
        self.app = app
    }

    /// Spaces and case do not matter; the server normalizes the same way.
    var trimmedCode: String { code.trimmingCharacters(in: .whitespacesAndNewlines) }

    var canRedeem: Bool { !trimmedCode.isEmpty && phase != .redeeming }

    func redeem() async {
        guard canRedeem else { return }
        phase = .redeeming
        let endpoint: Endpoint<CodeRedemption>
        do {
            endpoint = try .redeemCode(trimmedCode.uppercased())
        } catch {
            phase = .failed(APIError.invalidRequest(error.detail).userMessage)
            return
        }
        do {
            phase = .redeemed(try await app.send(endpoint))
        } catch {
            phase = .failed(Self.message(error))
        }
    }

    /// Back to the text field after an error, keeping the typed code.
    func edit() {
        if case .failed = phase { phase = .editing }
    }

    static func message(_ error: APIError) -> String {
        switch error {
        case .notFound: String(localized: "Diesen Code gibt es nicht, oder er ist abgelaufen.")
        case .conflict: String(localized: "Dieser Code wurde bereits zu oft eingelöst.")
        case .rateLimited: String(localized: "Zu viele Versuche. Bitte später erneut versuchen.")
        case .server: String(localized: "Codes lassen sich gerade nicht prüfen. Bitte später erneut versuchen.")
        default: error.userMessage
        }
    }
}
