import Foundation
import Testing
@testable import Makarra

private final class CodeVault: TokenVault, @unchecked Sendable {
    var stored: String? = "ft_" + String(repeating: "c", count: 43)
    func token() throws(TokenStoreError) -> String? { stored }
    func save(_ token: String) throws(TokenStoreError) { stored = token }
    func delete() throws(TokenStoreError) { stored = nil }
}

/// One canned reply for `POST /api/codes/redeem`; records the request bodies.
private final class CodeTransport: HTTPTransport, @unchecked Sendable {
    private let lock = NSLock()
    private var sent: [Data] = []
    private let status: Int
    private let body: String

    init(status: Int, body: String) {
        self.status = status
        self.body = body
    }

    var bodies: [String] { lock.withLock { sent.map { String(decoding: $0, as: UTF8.self) } } }

    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        let url = request.url ?? URL(filePath: "/")
        lock.withLock { sent.append(request.httpBody ?? Data()) }
        #expect(url.path() == "/api/codes/redeem")
        #expect(request.httpMethod == "POST")
        let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)
        return (Data(body.utf8), response ?? URLResponse())
    }
}

@MainActor
@Suite("Code einlösen")
struct CodeRedeemTests {
    private func model(_ status: Int, _ body: String) -> (CodeRedeemModel, CodeTransport) {
        let transport = CodeTransport(status: status, body: body)
        let app = LoginState(vault: CodeVault()) { tokens in APIClient(transport: transport, tokens: tokens) }
        return (CodeRedeemModel(app: app), transport)
    }

    private func error(_ code: String) -> String {
        #"{"error":{"code":"\#(code)","message":"m","details":{"reason":"x"}}}"#
    }

    @Test func linkCodeShowsLabelAndURLAndSendsTheCodeUppercased() async throws {
        let (model, transport) = model(200, #"{"kind":"link","url":"https://makarra.stammkneipe.dev","label":"Makarra"}"#)
        model.code = "  makarra-review "
        await model.redeem()
        let url = try #require(URL(string: "https://makarra.stammkneipe.dev"))
        #expect(model.phase == .redeemed(.link(url: url, label: "Makarra")))
        #expect(transport.bodies == [#"{"code":"MAKARRA-REVIEW"}"#])
    }

    @Test func programCodeReturnsTheProgram() async {
        let (model, _) = model(200, #"{"kind":"program","program_id":"p1","title":"Iron","label":"Geschenk"}"#)
        model.code = "GIFT"
        await model.redeem()
        #expect(model.phase == .redeemed(.program(id: "p1", title: "Iron", label: "Geschenk")))
    }

    @Test func unknownKindIsUnsupportedNotAnError() async {
        let (model, _) = model(200, #"{"kind":"tier","label":"x"}"#)
        model.code = "NEW"
        await model.redeem()
        #expect(model.phase == .redeemed(.unsupported))
    }

    @Test func plainHTTPLinkIsRejected() async {
        let (model, _) = model(200, #"{"kind":"link","url":"http://example.com","label":"x"}"#)
        model.code = "HTTP"
        await model.redeem()
        #expect(model.phase == .failed(String(localized: "Die Antwort des Servers passt nicht zur App.")))
    }

    @Test(arguments: [
        (404, "not_found", "Diesen Code gibt es nicht, oder er ist abgelaufen."),
        (409, "conflict", "Dieser Code wurde bereits zu oft eingelöst."),
        (429, "conflict", "Zu viele Versuche. Bitte später erneut versuchen."),
        (503, "internal", "Codes lassen sich gerade nicht prüfen. Bitte später erneut versuchen."),
    ])
    func refusalsHaveTheirOwnMessage(status: Int, code: String, message: String) async {
        let (model, _) = model(status, error(code))
        model.code = "NOPE"
        await model.redeem()
        #expect(model.phase == .failed(String(localized: String.LocalizationValue(message))))
        model.edit()
        #expect(model.phase == .editing)
        #expect(model.code == "NOPE")
    }

    @Test func emptyCodeSendsNothing() async {
        let (model, transport) = model(200, "{}")
        model.code = "   "
        #expect(!model.canRedeem)
        await model.redeem()
        #expect(transport.bodies.isEmpty)
        #expect(model.phase == .editing)
    }
}
