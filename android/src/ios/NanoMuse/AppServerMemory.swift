import Foundation
import Security

// MARK: - Pairing credentials

/// The Python app-server pairing is deliberately separate from NanoMuseCloud's relay account.
struct AppServerCredentials: Codable, Equatable {
    let baseURL: String
    let token: String
}

enum AppServerCredentialStore {
    private static let service = "io.github.nanomuse.app.personal-agent-server"
    private static let account = "pairing-v1"

    static func load() -> AppServerCredentials? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecAttrSynchronizable as String: false,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var result: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess,
              let data = result as? Data else { return nil }
        return try? JSONDecoder().decode(AppServerCredentials.self, from: data)
    }

    @discardableResult
    static func save(_ credentials: AppServerCredentials) -> Bool {
        guard let data = try? JSONEncoder().encode(credentials) else { return false }
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecAttrSynchronizable as String: false
        ]
        let attributes: [String: Any] = [
            kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        ]
        let status = SecItemUpdate(query as CFDictionary, attributes as CFDictionary)
        if status == errSecItemNotFound {
            var insert = query
            attributes.forEach { insert[$0.key] = $0.value }
            return SecItemAdd(insert as CFDictionary, nil) == errSecSuccess
        }
        return status == errSecSuccess
    }

    @discardableResult
    static func clear() -> Bool {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecAttrSynchronizable as String: false
        ]
        let status = SecItemDelete(query as CFDictionary)
        return status == errSecSuccess || status == errSecItemNotFound
    }
}

// MARK: - Connection verification

enum AppServerConnectionError: Error {
    case invalidURL
    case insecureRemoteURL
    case unreachable
    case notPersonalAgentServer
    case authenticationDisabled
    case invalidToken
    case serverError
}

private final class AppServerNoRedirectDelegate: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask,
                    willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest,
                    completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

enum AppServerConnectionClient {
    static func normalizedBaseURL(_ raw: String) throws -> String {
        let value = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !value.isEmpty, var components = URLComponents(string: value),
              let scheme = components.scheme?.lowercased(),
              let host = components.host, !host.isEmpty,
              components.user == nil, components.password == nil,
              components.query == nil, components.fragment == nil,
              components.path.isEmpty || components.path == "/",
              scheme == "https" || scheme == "http" else {
            throw AppServerConnectionError.invalidURL
        }
        if scheme == "http" && !NanoMuseCloud.isPrivateHost(host) {
            throw AppServerConnectionError.insecureRemoteURL
        }
        components.path = ""
        components.query = nil
        components.fragment = nil
        guard let normalized = components.string else { throw AppServerConnectionError.invalidURL }
        return normalized.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
    }

    static func check(baseURL: String, token: String) async throws -> String {
        let base = try normalizedBaseURL(baseURL)
        guard !token.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            throw AppServerConnectionError.invalidToken
        }
        let delegate = AppServerNoRedirectDelegate()
        let session = URLSession(configuration: .ephemeral, delegate: delegate, delegateQueue: nil)
        defer { session.invalidateAndCancel() }

        var healthRequest = URLRequest(url: URL(string: base + "/api/health")!)
        healthRequest.httpMethod = "GET"
        healthRequest.timeoutInterval = 8
        let healthData: Data
        let healthResponse: URLResponse
        do {
            (healthData, healthResponse) = try await session.data(for: healthRequest)
        } catch {
            throw AppServerConnectionError.unreachable
        }
        guard let healthHTTP = healthResponse as? HTTPURLResponse,
              (200..<300).contains(healthHTTP.statusCode),
              let health = try? JSONSerialization.jsonObject(with: healthData) as? [String: Any],
              (health["ok"] as? Bool) == true else {
            throw AppServerConnectionError.notPersonalAgentServer
        }
        guard (health["auth"] as? Bool) == true else {
            throw AppServerConnectionError.authenticationDisabled
        }

        var stateRequest = URLRequest(url: URL(string: base + "/api/state")!)
        stateRequest.httpMethod = "GET"
        stateRequest.timeoutInterval = 8
        stateRequest.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        let stateResponse: URLResponse
        do {
            (_, stateResponse) = try await session.data(for: stateRequest)
        } catch {
            throw AppServerConnectionError.unreachable
        }
        guard let stateHTTP = stateResponse as? HTTPURLResponse else {
            throw AppServerConnectionError.serverError
        }
        if stateHTTP.statusCode == 401 || stateHTTP.statusCode == 403 {
            throw AppServerConnectionError.invalidToken
        }
        guard (200..<300).contains(stateHTTP.statusCode) else {
            throw AppServerConnectionError.serverError
        }
        return health["version"] as? String ?? ""
    }
}

// MARK: - Structured memory API

struct AppServerMemoryItem: Decodable, Identifiable, Hashable {
    let id: String
    let content: String
    let category: String
    let createdAt: String
    let source: String
    let updatedAt: String

    enum CodingKeys: String, CodingKey {
        case id, content, category, source
        case createdAt = "created_at"
        case updatedAt = "updated_at"
    }
}

struct AppServerMemoryChange: Decodable, Identifiable, Hashable {
    let id: String
    let at: String
    let action: String
    let reason: String
    let restored: Bool

    enum CodingKeys: String, CodingKey {
        case id, at, action, reason, restored
    }
}

struct AppServerMemoryPlannedChange: Decodable {
    let op: String
    let before: [String]
    let content: String?
    let reason: String?
}

struct AppServerMemoryTidyReport: Decodable {
    let considered: Int
    let changed: Int
    let merged: [AppServerMemoryChange]
    let dropped: [AppServerMemoryChange]
    let planned: [AppServerMemoryPlannedChange]
    let lines: [String]

    var plannedMergeCount: Int { planned.filter { $0.op == "merge" }.count }
    var plannedDropCount: Int { planned.filter { $0.op == "drop" }.count }
}

private struct AppServerMemoryMutation: Encodable {
    let content: String
    let category: String
}

enum AppServerMemoryClientError: Error {
    case invalidResponse
    case unauthorized
    case server
    case connection
}

struct AppServerMemoryClient {
    private func request(_ path: String, method: String = "GET",
                         body: Data? = nil,
                         credentials: AppServerCredentials) async throws -> Data {
        // Recheck the pairing before each operation. The token is never placed in a URL or log.
        _ = try await AppServerConnectionClient.check(baseURL: credentials.baseURL, token: credentials.token)
        let base = try AppServerConnectionClient.normalizedBaseURL(credentials.baseURL)
        guard let url = URL(string: base + path) else { throw AppServerMemoryClientError.invalidResponse }
        let delegate = AppServerNoRedirectDelegate()
        let session = URLSession(configuration: .ephemeral, delegate: delegate, delegateQueue: nil)
        defer { session.invalidateAndCancel() }
        var request = URLRequest(url: url)
        request.httpMethod = method
        request.timeoutInterval = 12
        request.setValue("Bearer \(credentials.token)", forHTTPHeaderField: "Authorization")
        if method == "POST" || method == "PATCH" {
            request.httpBody = body ?? Data()
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        do {
            let (data, response) = try await session.data(for: request)
            guard let http = response as? HTTPURLResponse else { throw AppServerMemoryClientError.invalidResponse }
            if http.statusCode == 401 || http.statusCode == 403 { throw AppServerMemoryClientError.unauthorized }
            guard (200..<300).contains(http.statusCode) else { throw AppServerMemoryClientError.server }
            return data
        } catch let error as AppServerMemoryClientError {
            throw error
        } catch {
            throw AppServerMemoryClientError.connection
        }
    }

    func list(credentials: AppServerCredentials) async throws -> [AppServerMemoryItem] {
        let data = try await request("/api/memory", credentials: credentials)
        do { return try JSONDecoder().decode([AppServerMemoryItem].self, from: data) }
        catch { throw AppServerMemoryClientError.invalidResponse }
    }

    func changes(credentials: AppServerCredentials, limit: Int = 30) async throws -> [AppServerMemoryChange] {
        let safeLimit = min(max(limit, 1), 200)
        let data = try await request("/api/memory/changes?limit=\(safeLimit)", credentials: credentials)
        do { return try JSONDecoder().decode([AppServerMemoryChange].self, from: data) }
        catch { throw AppServerMemoryClientError.invalidResponse }
    }

    func add(content: String, category: String, credentials: AppServerCredentials) async throws -> AppServerMemoryItem {
        let body = try JSONEncoder().encode(AppServerMemoryMutation(content: content, category: category))
        let data = try await request("/api/memory", method: "POST", body: body, credentials: credentials)
        do { return try JSONDecoder().decode(AppServerMemoryItem.self, from: data) }
        catch { throw AppServerMemoryClientError.invalidResponse }
    }

    func update(id: String, content: String, category: String, credentials: AppServerCredentials) async throws -> AppServerMemoryItem {
        let allowed = CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "-._~"))
        let encoded = id.addingPercentEncoding(withAllowedCharacters: allowed) ?? id
        let body = try JSONEncoder().encode(AppServerMemoryMutation(content: content, category: category))
        let data = try await request("/api/memory/\(encoded)", method: "PATCH", body: body, credentials: credentials)
        do { return try JSONDecoder().decode(AppServerMemoryItem.self, from: data) }
        catch { throw AppServerMemoryClientError.invalidResponse }
    }

    func previewTidy(credentials: AppServerCredentials) async throws -> AppServerMemoryTidyReport {
        let data = try await request("/api/memory/tidy?dry_run=1", method: "POST", credentials: credentials)
        do { return try JSONDecoder().decode(AppServerMemoryTidyReport.self, from: data) }
        catch { throw AppServerMemoryClientError.invalidResponse }
    }

    func tidy(credentials: AppServerCredentials) async throws -> AppServerMemoryTidyReport {
        let data = try await request("/api/memory/tidy", method: "POST", credentials: credentials)
        do { return try JSONDecoder().decode(AppServerMemoryTidyReport.self, from: data) }
        catch { throw AppServerMemoryClientError.invalidResponse }
    }

    func forget(id: String, credentials: AppServerCredentials) async throws {
        let allowed = CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "-._~"))
        let encoded = id.addingPercentEncoding(withAllowedCharacters: allowed) ?? id
        let path = "/api/memory/" + encoded
        _ = try await request(path, method: "DELETE", credentials: credentials)
    }

    func restore(id: String, credentials: AppServerCredentials) async throws {
        let allowed = CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "-._~"))
        let encoded = id.addingPercentEncoding(withAllowedCharacters: allowed) ?? id
        _ = try await request("/api/memory/changes/\(encoded)/restore", method: "POST", credentials: credentials)
    }
}
