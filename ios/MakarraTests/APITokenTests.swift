import Testing
@testable import Makarra

private let x16 = String(repeating: "x", count: 16)
private let x32 = String(repeating: "x", count: 32)

private let junk: [String] = [
    "",
    "hello",
    "ft_" + String(repeating: "a", count: 42),
    "ft_" + String(repeating: "a", count: 44),
    "stk_v1_",
    "stk_v1_" + String(repeating: "x", count: 15),
    "stk_v1_" + String(repeating: "x", count: 257),
    "stk_v2_" + x32,
    "stk_" + x32,
    "stk_v1_" + x32 + "=",
    "stk_v1_" + x16 + " " + x16,
    "Bearer stk_v1_" + x32,
]

struct APITokenTests {
    @Test func acceptsAWorkerToken() {
        let raw = "ft_" + String(repeating: "a", count: 43)
        #expect(APIToken(raw)?.value == raw)
    }

    @Test func acceptsATalosKeyAndTrimsWhitespace() {
        let raw = "stk_v1_" + "Ab9_-" + String(repeating: "k", count: 27)
        #expect(APIToken("  " + raw + "\n")?.value == raw)
        #expect(APIToken("stk_v1_" + String(repeating: "x", count: 16)) != nil)
        #expect(APIToken("stk_v1_" + String(repeating: "x", count: 256)) != nil)
    }

    @Test(arguments: junk)
    func rejectsJunk(_ raw: String) {
        #expect(APIToken(raw) == nil)
    }

    @Test func neverDescribesTheSecret() throws {
        let key = try #require(APIToken("stk_v1_" + String(repeating: "s", count: 32)))
        #expect(key.description == "stk_v1_…")
        #expect("\(key)" == "stk_v1_…")
        let token = try #require(APIToken("ft_" + String(repeating: "f", count: 43)))
        #expect(String(reflecting: token) == "ft_…")
    }
}
