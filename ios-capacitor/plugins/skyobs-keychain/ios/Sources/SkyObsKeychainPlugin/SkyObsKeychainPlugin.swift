import Foundation
import Security
import Capacitor

/// First-party Apple Keychain Services bridge for SkyObs iOS BYOK API keys.
/// Uses standard iOS Security.framework (no custom cryptography, no secret logging).
@objc(SkyObsKeychainPlugin)
public class SkyObsKeychainPlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "SkyObsKeychainPlugin"
    public let jsName = "SkyObsKeychain"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "get", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "set", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "remove", returnType: CAPPluginReturnPromise)
    ]

    private let serviceName = "com.skyobs.flight.keys"
    private let lock = NSLock()

    private func validatedAccount(_ raw: String?) -> String? {
        guard let key = raw?.trimmingCharacters(in: .whitespacesAndNewlines),
              !key.isEmpty, key.count <= 64 else {
            return nil
        }
        let allowed = CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789._-")
        guard key.unicodeScalars.allSatisfy({ allowed.contains($0) }) else {
            return nil
        }
        return key
    }

    private func baseQuery(account: String) -> [String: Any] {
        return [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: serviceName,
            kSecAttrAccount as String: account
        ]
    }

    @objc func get(_ call: CAPPluginCall) {
        guard let account = validatedAccount(call.getString("key")) else {
            call.reject("Invalid key identifier", "INVALID_KEY")
            return
        }
        lock.lock()
        defer { lock.unlock() }

        var query = baseQuery(account: account)
        query[kSecReturnData as String] = kCFBooleanTrue
        query[kSecMatchLimit as String] = kSecMatchLimitOne

        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        if status == errSecItemNotFound {
            call.resolve(["value": NSNull()])
            return
        }
        guard status == errSecSuccess, let data = item as? Data, let value = String(data: data, encoding: .utf8) else {
            call.reject("Keychain read failed (status \(status))", "KEYCHAIN_READ_ERROR")
            return
        }
        call.resolve(["value": value])
    }

    @objc func set(_ call: CAPPluginCall) {
        guard let account = validatedAccount(call.getString("key")) else {
            call.reject("Invalid key identifier", "INVALID_KEY")
            return
        }
        guard let value = call.getString("value"), let data = value.data(using: .utf8) else {
            call.reject("Invalid value payload", "INVALID_VALUE")
            return
        }
        lock.lock()
        defer { lock.unlock() }

        let base = baseQuery(account: account)
        var addQuery = base
        addQuery[kSecValueData as String] = data
        addQuery[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly

        let addStatus = SecItemAdd(addQuery as CFDictionary, nil)
        if addStatus == errSecSuccess {
            call.resolve(["ok": true])
            return
        }
        if addStatus == errSecDuplicateItem {
            let attrs: [String: Any] = [
                kSecValueData as String: data,
                kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            ]
            let updateStatus = SecItemUpdate(base as CFDictionary, attrs as CFDictionary)
            if updateStatus == errSecSuccess {
                call.resolve(["ok": true])
                return
            }
            call.reject("Keychain update failed (status \(updateStatus))", "KEYCHAIN_WRITE_ERROR")
            return
        }
        call.reject("Keychain write failed (status \(addStatus))", "KEYCHAIN_WRITE_ERROR")
    }

    @objc func remove(_ call: CAPPluginCall) {
        guard let account = validatedAccount(call.getString("key")) else {
            call.reject("Invalid key identifier", "INVALID_KEY")
            return
        }
        lock.lock()
        defer { lock.unlock() }

        let status = SecItemDelete(baseQuery(account: account) as CFDictionary)
        if status == errSecSuccess || status == errSecItemNotFound {
            call.resolve(["ok": true])
            return
        }
        call.reject("Keychain delete failed (status \(status))", "KEYCHAIN_DELETE_ERROR")
    }
}
