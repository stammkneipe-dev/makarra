import Foundation
import Security

/// Where `APIClient` gets the bearer token. The app uses `KeychainTokenStore`; tests pass a fixed one.
protocol TokenSource: Sendable {
    func token() throws(TokenStoreError) -> String?
}

enum TokenStoreError: Error, Sendable, Equatable {
    case keychain(OSStatus)
    case notUTF8
}

/// The API token in the app's own keychain, per docs/ios/plan.md section 2: generic password,
/// this device only, not synchronized, no shared access group. Widgets never see it.
struct KeychainTokenStore: TokenSource {
    private let service = AppIdentifiers.tokenKeychainService
    private let account = "default"

    func token() throws(TokenStoreError) -> String? {
        var query = baseQuery
        query[kSecReturnData as String] = true
        query[kSecMatchLimit as String] = kSecMatchLimitOne

        var result: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess else { throw .keychain(status) }
        guard let data = result as? Data, let token = String(data: data, encoding: .utf8) else {
            throw .notUTF8
        }
        return token
    }

    func save(_ token: String) throws(TokenStoreError) {
        let data = Data(token.utf8)
        let update = [kSecValueData as String: data] as CFDictionary
        let status = SecItemUpdate(baseQuery as CFDictionary, update)
        if status == errSecSuccess { return }
        guard status == errSecItemNotFound else { throw .keychain(status) }

        var item = baseQuery
        item[kSecValueData as String] = data
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        let added = SecItemAdd(item as CFDictionary, nil)
        guard added == errSecSuccess else { throw .keychain(added) }
    }

    func delete() throws(TokenStoreError) {
        let status = SecItemDelete(baseQuery as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw .keychain(status) }
    }

    private var baseQuery: [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecAttrSynchronizable as String: false,
        ]
    }
}
