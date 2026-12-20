import Foundation

// German UI text for failures, per the error table in docs/ios/plan.md, section 4.

extension APIError {
    var userMessage: String {
        switch self {
        case .unauthorized: String(localized: "Token ungültig oder widerrufen")
        case .forbidden: String(localized: "Für dein Konto nicht freigeschaltet.")
        case .validation(let message, let issues):
            issues.isEmpty ? message : issues.map(\.message).joined(separator: "\n")
        case .notFound: String(localized: "Nicht gefunden.")
        case .conflict(let message, _): message
        case .planConflict(let message, _, _): message
        case .server: String(localized: "Fehler auf dem Server. Bitte erneut versuchen.")
        case .clientOutdated: String(localized: "Bitte aktualisiere Makarra, um weiterzumachen.")
        case .rateLimited: String(localized: "Zu viele Versuche. Bitte später erneut versuchen.")
        case .unexpectedStatus(let status, _): String(localized: "Unerwartete Antwort vom Server (HTTP \(status)).")
        case .malformedResponse: String(localized: "Die Antwort des Servers passt nicht zur App.")
        case .transport: String(localized: "Keine Verbindung zum Server.")
        case .missingToken: String(localized: "Kein Token gespeichert.")
        case .tokenStore: String(localized: "Der Schlüsselbund ist nicht lesbar.")
        case .invalidRequest: String(localized: "Die Anfrage ließ sich nicht bauen.")
        }
    }
}

extension LoginState.PasteFailure {
    var userMessage: String {
        switch self {
        case .notAToken: String(localized: "Das ist kein Token. Er beginnt mit ft_ oder stk_v1_.")
        case .rejected: String(localized: "Der Server kennt diesen Token nicht. Leg auf der Website einen neuen an.")
        case .unreachable: String(localized: "Der Server ist nicht erreichbar. Prüfe die Verbindung.")
        case .keychain: String(localized: "Der Token ließ sich nicht im Schlüsselbund speichern.")
        }
    }
}

extension LoginState.BrowserFailure {
    var userMessage: String? {
        switch self {
        case .cancelled: nil
        case .rejected: String(localized: "Die Anmeldung wurde nicht angenommen. Versuch es noch einmal.")
        case .unreachable: String(localized: "Der Server ist nicht erreichbar. Prüfe die Verbindung.")
        case .keychain: String(localized: "Die Anmeldung ließ sich nicht im Schlüsselbund speichern.")
        }
    }
}
