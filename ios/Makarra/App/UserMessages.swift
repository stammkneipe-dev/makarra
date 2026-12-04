import Foundation

// German UI text for failures, per the error table in docs/ios/plan.md, section 4.

extension APIError {
    var userMessage: String {
        switch self {
        case .unauthorized: "Token ungültig oder widerrufen"
        case .forbidden: "Für dein Konto nicht freigeschaltet."
        case .validation(let message, let issues):
            issues.isEmpty ? message : issues.map(\.message).joined(separator: "\n")
        case .notFound: "Nicht gefunden."
        case .conflict(let message, _): message
        case .server: "Fehler auf dem Server. Bitte erneut versuchen."
        case .unexpectedStatus(let status, _): "Unerwartete Antwort vom Server (HTTP \(status))."
        case .malformedResponse: "Die Antwort des Servers passt nicht zur App."
        case .transport: "Keine Verbindung zum Server."
        case .missingToken: "Kein Token gespeichert."
        case .tokenStore: "Der Schlüsselbund ist nicht lesbar."
        case .invalidRequest: "Die Anfrage ließ sich nicht bauen."
        }
    }
}

extension LoginState.PasteFailure {
    var userMessage: String {
        switch self {
        case .notAToken: "Das ist kein Token. Er beginnt mit ft_ oder stk_v1_."
        case .rejected: "Der Server kennt diesen Token nicht. Leg auf der Website einen neuen an."
        case .unreachable: "Der Server ist nicht erreichbar. Prüfe die Verbindung."
        case .keychain: "Der Token ließ sich nicht im Schlüsselbund speichern."
        }
    }
}

extension LoginState.BrowserFailure {
    var userMessage: String? {
        switch self {
        case .cancelled: nil
        case .rejected: "Die Anmeldung wurde nicht angenommen. Versuch es noch einmal."
        case .unreachable: "Der Server ist nicht erreichbar. Prüfe die Verbindung."
        case .keychain: "Die Anmeldung ließ sich nicht im Schlüsselbund speichern."
        }
    }
}
