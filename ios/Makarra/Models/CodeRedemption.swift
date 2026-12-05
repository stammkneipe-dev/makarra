import Foundation

/// `CodeRedemption` from openapi.json: what `POST /api/codes/redeem` unlocked. A `kind` this
/// build does not know decodes as `.unsupported`, so a newer server never breaks the sheet.
enum CodeRedemption: Decodable, Sendable, Equatable {
    /// An https link; the app shows the label and the host and opens it in the browser.
    case link(url: URL, label: String)
    /// A built-in program now in `GET /api/programs`; `title` is in the request's language.
    case program(id: String, title: String, label: String)
    case unsupported

    private enum CodingKeys: String, CodingKey {
        case kind
        case url
        case label
        case programID = "program_id"
        case title
    }

    init(from decoder: any Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        switch try container.decode(String.self, forKey: .kind) {
        case "link":
            let url = try container.decode(URL.self, forKey: .url)
            guard url.scheme == "https" else {
                throw DecodingError.dataCorruptedError(forKey: .url, in: container, debugDescription: "link codes open https only")
            }
            self = .link(url: url, label: try container.decode(String.self, forKey: .label))
        case "program":
            self = .program(
                id: try container.decode(String.self, forKey: .programID),
                title: try container.decode(String.self, forKey: .title),
                label: try container.decode(String.self, forKey: .label)
            )
        default:
            self = .unsupported
        }
    }
}

/// The body of `POST /api/codes/redeem`. Billing normalizes case and spaces.
private struct CodeRedeemRequest: Encodable {
    let code: String
}

extension Endpoint where Response == CodeRedemption {
    static func redeemCode(_ code: String) throws(UnencodableBody) -> Self {
        Endpoint(.post, ["api", "codes", "redeem"], body: try MakarraJSON.encode(CodeRedeemRequest(code: code)))
    }
}
