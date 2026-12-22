import Foundation

/// Which Worker the client talks to. Loopback exists only in Debug builds, matching the
/// Debug-only ATS exception for `127.0.0.1` in Makarra/Support/Info.plist.
enum APIServer: Sendable, Equatable {
    case production
    #if DEBUG
    /// `wrangler dev` on this Mac, reachable from the simulator.
    case loopback
    #endif

    /// Production, unless a Debug build is launched with `MAKARRA_SERVER=loopback` in its environment,
    /// as the simulator run against `wrangler dev` does. A Debug build on the phone stays on production.
    static var configured: APIServer {
        #if DEBUG
        if ProcessInfo.processInfo.environment["MAKARRA_SERVER"] == "loopback" { return .loopback }
        #endif
        return .production
    }

    /// A browser page on the same Worker. The app only opens these in Safari, where the
    /// `ft_session` cookie lives; the app itself never holds a session.
    func pageURL(_ page: WebPage) -> URL? {
        var components = originComponents
        components.path = page.path
        components.fragment = page.fragment
        return components.url
    }

    fileprivate var originComponents: URLComponents {
        let origin: (scheme: String, host: String, port: Int?) = switch self {
        case .production: ("https", "makarra.stammkneipe.dev", nil)
        #if DEBUG
        case .loopback: ("http", "127.0.0.1", 8787)
        #endif
        }
        var components = URLComponents()
        components.scheme = origin.scheme
        components.host = origin.host
        components.port = origin.port
        return components
    }
}

/// Browser pages the app links to (PLAN.md, "Pages").
enum WebPage: Equatable, Sendable {
    case login
    case dashboard
    case apiTokens
    case mcpSetup
    /// Starts the OIDC flow; the app opens it in `ASWebAuthenticationSession`, not Safari.
    case oidcStart(String)
    /// Starts the Strava connection in the browser sheet; the callback returns to the app scheme.
    case stravaConnect

    var path: String {
        switch self {
        case .login: "/login"
        case .dashboard, .apiTokens: "/dashboard"
        case .mcpSetup: "/mcp-setup"
        case .oidcStart(let provider): "/auth/oidc/\(provider)/start"
        case .stravaConnect: "/strava/connect"
        }
    }

    var fragment: String? {
        if case .apiTokens = self { "api-tokens" } else { nil }
    }
}

/// Sends one request. `URLSession` in the app, a recorded stub in tests.
protocol HTTPTransport: Sendable {
    func send(_ request: URLRequest) async throws -> (Data, URLResponse)
    /// The body as it arrives, one line at a time without its `\n`, blank lines included.
    func lines(_ request: URLRequest) async throws -> (AsyncThrowingStream<String, any Error>, URLResponse)
}

extension HTTPTransport {
    /// A transport without streaming answers with the whole body, split into lines.
    func lines(_ request: URLRequest) async throws -> (AsyncThrowingStream<String, any Error>, URLResponse) {
        let (data, response) = try await send(request)
        let text = String(decoding: data, as: UTF8.self)
        return (AsyncThrowingStream { continuation in
            // By scalar, not Character: "\r\n" is one Character and would not split.
            for line in text.components(separatedBy: "\n") { continuation.yield(line) }
            continuation.finish()
        }, response)
    }
}

extension URLSession: HTTPTransport {
    func send(_ request: URLRequest) async throws -> (Data, URLResponse) {
        try await data(for: request)
    }

    /// `AsyncBytes.lines` drops blank lines, which end a server-sent event, so this splits itself.
    func lines(_ request: URLRequest) async throws -> (AsyncThrowingStream<String, any Error>, URLResponse) {
        let (bytes, response) = try await bytes(for: request)
        return (AsyncThrowingStream { continuation in
            let task = Task {
                var line: [UInt8] = []
                do {
                    for try await byte in bytes {
                        if byte == UInt8(ascii: "\n") {
                            continuation.yield(String(decoding: line, as: UTF8.self))
                            line.removeAll(keepingCapacity: true)
                        } else {
                            line.append(byte)
                        }
                    }
                    if !line.isEmpty { continuation.yield(String(decoding: line, as: UTF8.self)) }
                    continuation.finish()
                } catch {
                    continuation.finish(throwing: error)
                }
            }
            continuation.onTermination = { _ in task.cancel() }
        }, response)
    }
}

/// A response read as it arrives. `status` and `contentType` come first, the body follows in `lines`.
struct StreamedResponse: Sendable {
    let status: Int
    let contentType: String
    let lines: AsyncThrowingStream<String, any Error>

    var isEventStream: Bool { contentType.lowercased().hasPrefix("text/event-stream") }

    /// The rest of the body as bytes, for a JSON answer or an error body.
    func body() async throws -> Data {
        var parts: [String] = []
        for try await line in lines { parts.append(line) }
        return Data(parts.joined(separator: "\n").utf8)
    }

    /// The body of a non-2xx answer; a broken read leaves it empty, which `check` maps by status.
    func errorBody() async -> Data {
        (try? await body()) ?? Data()
    }
}

/// The only HTTP layer against `/api/*`. Every 2xx body decodes to the endpoint's type, and every
/// non-2xx body maps `error.code` to an `APIError` case.
struct APIClient: Sendable {
    let server: APIServer
    private let transport: any HTTPTransport
    private let tokens: any TokenSource
    /// The running app, or a fixed value in tests (ADR-027).
    private let clientVersion: ClientVersion

    init(server: APIServer = .production, transport: any HTTPTransport = URLSession.shared, tokens: any TokenSource = KeychainTokenStore(), clientVersion: ClientVersion = .current) {
        self.server = server
        self.transport = transport
        self.tokens = tokens
        self.clientVersion = clientVersion
    }

    func send<Response>(_ endpoint: Endpoint<Response>) async throws(APIError) -> Response {
        try await sendWithData(endpoint).value
    }

    /// The decoded response and its bytes. `LoginState` keeps the bytes as the offline cache of a
    /// successful read; everything else uses `send`.
    func sendWithData<Response>(_ endpoint: Endpoint<Response>) async throws(APIError) -> (value: Response, data: Data) {
        let data = try await sendData(endpoint)
        if data.isEmpty, let type = Response.self as? any EmptyResponseDecodable.Type, let empty = type.empty as? Response {
            return (empty, data)
        }
        do {
            return (try MakarraJSON.decode(Response.self, from: data), data)
        } catch {
            throw .malformedResponse(error)
        }
    }

    /// The 2xx body exactly as sent, for a document the app hands on instead of decoding
    /// (`GET /api/export` can be a few MB). Status and error mapping match `send`.
    func sendData<Response>(_ endpoint: Endpoint<Response>) async throws(APIError) -> Data {
        let request = try makeRequest(endpoint)

        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await transport.send(request)
        } catch let error as URLError {
            throw .transport(error.code)
        } catch is CancellationError {
            // A cancelled task is not a network failure; keep its meaning for the offline cache.
            throw .transport(.cancelled)
        } catch {
            throw .transport(.unknown)
        }

        guard let http = response as? HTTPURLResponse else {
            throw .transport(.badServerResponse)
        }
        try Self.check(status: http.statusCode, body: data)
        return data
    }

    /// Opens `endpoint` with `accept` and hands back the body as it arrives. Unlike `send`, a
    /// non-2xx status is the caller's to read; only the transport failing throws.
    func stream<Response>(_ endpoint: Endpoint<Response>, accept: String) async throws(APIError) -> StreamedResponse {
        var request = try makeRequest(endpoint)
        request.setValue(accept, forHTTPHeaderField: "Accept")
        let lines: AsyncThrowingStream<String, any Error>
        let response: URLResponse
        do {
            (lines, response) = try await transport.lines(request)
        } catch let error as URLError {
            throw .transport(error.code)
        } catch is CancellationError {
            // A cancelled task is not a network failure; keep its meaning for the offline cache.
            throw .transport(.cancelled)
        } catch {
            throw .transport(.unknown)
        }
        guard let http = response as? HTTPURLResponse else {
            throw .transport(.badServerResponse)
        }
        return StreamedResponse(status: http.statusCode, contentType: http.value(forHTTPHeaderField: "Content-Type") ?? "", lines: lines)
    }

    /// Maps a non-2xx status and its body to an `APIError`; a 2xx passes.
    static func check(status: Int, body data: Data) throws(APIError) {
        guard (200..<300).contains(status) else {
            if status == 429 { throw .rateLimited }
            if status == 401 {
                // A 401 ends the session regardless of the body: proxies and intermediaries may
                // reply without our ErrorBody (finding #52).
                let message = (try? MakarraJSON.decode(ErrorBody.self, from: data))?.error.message ?? ""
                throw .unauthorized(message: message)
            }
            let body: ErrorBody
            do {
                body = try MakarraJSON.decode(ErrorBody.self, from: data)
            } catch {
                throw .unexpectedStatus(status, error)
            }
            throw APIError(body)
        }
    }

    /// The languages the app shows, best first: "es", then the source language German.
    static var acceptLanguage: String {
        let shown = ExerciseName.appLanguage
        return shown == "de" ? "de" : "\(shown), de;q=0.5"
    }

    func makeRequest<Response>(_ endpoint: Endpoint<Response>) throws(APIError) -> URLRequest {
        let components = server.originComponents
        guard var url = components.url else {
            throw .invalidRequest("no URL for \(components.host ?? "")")
        }
        for segment in endpoint.path {
            url.append(component: segment)
        }
        if !endpoint.query.isEmpty {
            url.append(queryItems: endpoint.query)
        }

        var request = URLRequest(url: url)
        request.httpMethod = endpoint.method.rawValue
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        // Which app and build called, so the Worker can refuse a version below its minimum (ADR-027).
        request.setValue(clientVersion.headerValue, forHTTPHeaderField: "X-Makarra-Client")
        // Exercise names come back in the app's language (ADR-019); other routes ignore it.
        request.setValue(Self.acceptLanguage, forHTTPHeaderField: "Accept-Language")
        if let body = endpoint.body {
            request.httpBody = body
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }

        if endpoint.requiresToken {
            let token: String?
            do {
                token = try tokens.token()
            } catch {
                throw .tokenStore(error)
            }
            guard let token, !token.isEmpty else { throw .missingToken }
            request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }
        return request
    }
}
