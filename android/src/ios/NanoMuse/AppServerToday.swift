import Foundation

struct AppServerTodayEvent: Decodable, Identifiable, Hashable {
    let uid: String
    let summary: String
    let start: String
    let end: String
    let allDay: Bool
    let location: String
    let calendar: String
    var id: String { uid + start }

    enum CodingKeys: String, CodingKey {
        case uid, summary, start, end, location, calendar
        case allDay = "all_day"
    }
}

struct AppServerTodayReminder: Decodable, Identifiable, Hashable {
    let id: String
    let text: String
    let kind: String
    let status: String
    let nextAt: String?
    let repeatRule: String
    let timezone: String?
    let fired: Int

    enum CodingKeys: String, CodingKey {
        case id, text, kind, status, fired
        case nextAt = "next_at"
        case repeatRule = "repeat"
        case timezone
    }
}

struct AppServerTodayTask: Decodable, Identifiable, Hashable {
    let id: String
    let title: String
    let description: String
    let status: String
    let priority: String
    let dueAt: String?

    enum CodingKeys: String, CodingKey {
        case id, title, description, status, priority
        case dueAt = "due_at"
    }
}

struct AppServerTodayGoal: Decodable, Identifiable, Hashable {
    struct Progress: Decodable, Hashable { let done: Int; let total: Int }
    let goalId: String
    let title: String
    let category: String
    let due: String?
    let overdue: Bool
    let nextStep: String?
    let progress: Progress
    var id: String { goalId }

    enum CodingKeys: String, CodingKey {
        case title, category, due, overdue, progress
        case goalId = "goal_id"
        case nextStep = "next_step"
    }
}

struct AppServerTodayCheckIn: Decodable, Identifiable, Hashable {
    let goalId: String
    let title: String
    let at: String
    let cadence: String
    let timezone: String?
    var id: String { goalId + at }
    enum CodingKeys: String, CodingKey { case title, at, cadence, timezone; case goalId = "goal_id" }
}

struct AppServerTodayFollowup: Decodable, Identifiable, Hashable {
    let id: String
    let kind: String
    let title: String
    let detail: String
    let due: String?
}

struct AppServerTodaySnapshot: Decodable {
    let date: String
    let calendarConfigured: Bool
    let calendarErrors: [String]
    let events: [AppServerTodayEvent]
    let reminders: [AppServerTodayReminder]
    let tasks: [AppServerTodayTask]
    let goals: [AppServerTodayGoal]
    let checkIns: [AppServerTodayCheckIn]
    let followups: [AppServerTodayFollowup]

    enum CodingKeys: String, CodingKey {
        case date, events, reminders, goals
        case calendarConfigured = "calendar_configured"
        case calendarErrors = "calendar_errors"
        case checkIns = "check_ins"
        case followups
    }
}

enum AppServerTodayClientError: Error {
    case invalidResponse
    case unauthorized
    case server
    case connection
}

private final class AppServerTodayNoRedirectDelegate: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask,
                    willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest,
                    completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

struct AppServerTodayClient {
    private func request(_ path: String, method: String = "GET", body: Data? = nil,
                         credentials: AppServerCredentials) async throws -> Data {
        _ = try await AppServerConnectionClient.check(baseURL: credentials.baseURL, token: credentials.token)
        let base = try AppServerConnectionClient.normalizedBaseURL(credentials.baseURL)
        guard let url = URL(string: base + path) else { throw AppServerTodayClientError.invalidResponse }
        let session = URLSession(configuration: .ephemeral,
                                 delegate: AppServerTodayNoRedirectDelegate(),
                                 delegateQueue: nil)
        defer { session.invalidateAndCancel() }
        var request = URLRequest(url: url)
        request.httpMethod = method
        request.timeoutInterval = 15
        request.setValue("Bearer \(credentials.token)", forHTTPHeaderField: "Authorization")
        if method == "POST" { request.httpBody = body ?? Data() }
        if method == "PATCH" { request.httpBody = body ?? Data() }
        if method == "POST" || method == "PATCH" { request.setValue("application/json", forHTTPHeaderField: "Content-Type") }
        do {
            let (data, response) = try await session.data(for: request)
            guard let http = response as? HTTPURLResponse else { throw AppServerTodayClientError.invalidResponse }
            if http.statusCode == 401 || http.statusCode == 403 { throw AppServerTodayClientError.unauthorized }
            guard (200..<300).contains(http.statusCode) else { throw AppServerTodayClientError.server }
            return data
        } catch let error as AppServerTodayClientError {
            throw error
        } catch let error as AppServerConnectionError {
            throw error
        } catch {
            throw AppServerTodayClientError.connection
        }
    }

    func load(credentials: AppServerCredentials) async throws -> AppServerTodaySnapshot {
        let calendarData = try await request("/api/calendar?days=1", credentials: credentials)
        let upcomingData = try await request("/api/upcoming", credentials: credentials)
        let tasksData = try await request("/api/tasks?all=1", credentials: credentials)
        guard
            let calendar = try? JSONSerialization.jsonObject(with: calendarData) as? [String: Any],
            let upcoming = try? JSONSerialization.jsonObject(with: upcomingData) as? [String: Any],
            let tasks = try? JSONSerialization.jsonObject(with: tasksData) as? [[String: Any]]
        else { throw AppServerTodayClientError.invalidResponse }
        var rawFollowups = upcoming["followups"] as? [[String: Any]] ?? []
        if let waiting = upcoming["waiting_followup"] as? [String: Any] {
            rawFollowups.append([
                "id": waiting["id"] as? String ?? "waiting-followup",
                "kind": "waiting",
                "title": waiting["subject"] as? String ?? "",
                "detail": [waiting["quote"] as? String ?? "", waiting["correction"] as? String ?? "", waiting["sender"] as? String ?? ""]
                    .filter { !$0.isEmpty }.joined(separator: " · "),
                "due": waiting["due"] as? String ?? ""
            ])
        }
        let followups = rawFollowups.enumerated().map { index, item -> [String: Any] in
            let titles = item["titles"] as? [String] ?? []
            return [
                "id": item["id"] as? String ?? "followup-\(index)",
                "kind": item["kind"] as? String ?? "followup",
                "title": item["title"] as? String ?? titles.joined(separator: " · "),
                "detail": item["next_step"] as? String ?? item["detail"] as? String ?? item["note"] as? String ?? "",
                "due": item["due"] as? String ?? item["start"] as? String ?? ""
            ]
        }
        let feedErrors = (calendar["feeds"] as? [[String: Any]] ?? []).compactMap { feed -> String? in
            guard let error = feed["error"] as? String, !error.isEmpty else { return nil }
            let name = feed["name"] as? String ?? ""
            return name.isEmpty ? error : name + ": " + error
        }
        let combined: [String: Any] = [
            "date": calendar["today"] as? String ?? "",
            "calendar_configured": calendar["configured"] as? Bool ?? false,
            "calendar_errors": feedErrors,
            "events": calendar["events"] as? [[String: Any]] ?? [],
            "reminders": upcoming["reminders"] as? [[String: Any]] ?? [],
            "tasks": tasks,
            "goals": upcoming["queue"] as? [[String: Any]] ?? [],
            "check_ins": upcoming["check_ins"] as? [[String: Any]] ?? [],
            "followups": followups
        ]
        do { return try JSONDecoder().decode(AppServerTodaySnapshot.self, from: JSONSerialization.data(withJSONObject: combined)) }
        catch { throw AppServerTodayClientError.invalidResponse }
    }

    func createTask(title: String, credentials: AppServerCredentials) async throws {
        let body = try JSONSerialization.data(withJSONObject: ["title": title])
        _ = try await request("/api/tasks", method: "POST", body: body, credentials: credentials)
    }

    func updateTaskTitle(id: String, title: String, credentials: AppServerCredentials) async throws {
        let body = try JSONSerialization.data(withJSONObject: ["title": title])
        _ = try await request("/api/tasks/\(path(id))", method: "PATCH", body: body, credentials: credentials)
    }

    func updateTaskDetails(id: String, title: String, dueAt: String, priority: String, credentials: AppServerCredentials) async throws {
        let body = try JSONSerialization.data(withJSONObject: ["title": title, "due_at": dueAt, "priority": priority])
        _ = try await request("/api/tasks/\(path(id))", method: "PATCH", body: body, credentials: credentials)
    }

    func setTaskStatus(id: String, status: String, credentials: AppServerCredentials) async throws {
        let body = try JSONSerialization.data(withJSONObject: ["status": status])
        _ = try await request("/api/tasks/\(path(id))", method: "PATCH", body: body, credentials: credentials)
    }

    func deleteTask(id: String, credentials: AppServerCredentials) async throws {
        _ = try await request("/api/tasks/\(path(id))", method: "DELETE", credentials: credentials)
    }

    func fire(id: String, credentials: AppServerCredentials) async throws {
        _ = try await request("/api/reminders/\(path(id))/fire", method: "POST", credentials: credentials)
    }

    func cancel(id: String, credentials: AppServerCredentials) async throws {
        _ = try await request("/api/reminders/\(path(id))", method: "DELETE", credentials: credentials)
    }

    private func path(_ value: String) -> String {
        value.addingPercentEncoding(withAllowedCharacters: CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "-._~"))) ?? value
    }
}
/// Format a server ISO-8601 timestamp in the device's local time zone.
/// Date-only values (for example a goal due date) are intentionally left unchanged.
func todayClockLabel(
    _ value: String,
    timeZone: TimeZone = .current,
    locale: Locale = .current
) -> String {
    guard value.contains("T") else { return value }
    let fractional = ISO8601DateFormatter()
    fractional.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
    let standard = ISO8601DateFormatter()
    standard.formatOptions = [.withInternetDateTime]
    guard let date = fractional.date(from: value) ?? standard.date(from: value) else {
        return value
    }
    let formatter = DateFormatter()
    formatter.locale = locale
    formatter.timeZone = timeZone
    formatter.dateStyle = .none
    formatter.timeStyle = .short
    return formatter.string(from: date)
}

/// Parse an optional task deadline into a DatePicker-compatible local Date.
func todayTaskDueDate(_ value: String) -> Date? {
    if value.contains("T") {
        let fractional = ISO8601DateFormatter()
        fractional.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        let standard = ISO8601DateFormatter()
        standard.formatOptions = [.withInternetDateTime]
        return fractional.date(from: value) ?? standard.date(from: value)
    }
    let formatter = DateFormatter()
    formatter.locale = Locale(identifier: "en_US_POSIX")
    formatter.timeZone = .current
    formatter.dateFormat = "yyyy-MM-dd"
    guard let day = formatter.date(from: value) else { return nil }
    var calendar = Calendar(identifier: .gregorian)
    calendar.timeZone = .current
    return calendar.date(bySettingHour: 9, minute: 0, second: 0, of: day)
}

/// Serialize a DatePicker selection with its UTC offset so a remote server stores the
/// intended local wall-clock time rather than interpreting it in the server's time zone.
func todayTaskDueAtISO8601(
    _ date: Date,
    timeZone: TimeZone = .current
) -> String {
    let formatter = DateFormatter()
    formatter.locale = Locale(identifier: "en_US_POSIX")
    formatter.timeZone = timeZone
    formatter.dateFormat = "yyyy-MM-dd'T'HH:mm:ssXXXXX"
    return formatter.string(from: date)
}

/// Display a task deadline as a localized date and time; date-only values remain dates.
func todayTaskDueLabel(
    _ value: String,
    timeZone: TimeZone = .current,
    locale: Locale = .current
) -> String {
    let date: Date?
    if value.contains("T") {
        let fractional = ISO8601DateFormatter()
        fractional.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        let standard = ISO8601DateFormatter()
        standard.formatOptions = [.withInternetDateTime]
        date = fractional.date(from: value) ?? standard.date(from: value)
    } else {
        let dayFormatter = DateFormatter()
        dayFormatter.locale = Locale(identifier: "en_US_POSIX")
        dayFormatter.timeZone = timeZone
        dayFormatter.dateFormat = "yyyy-MM-dd"
        if let day = dayFormatter.date(from: value) {
            var calendar = Calendar(identifier: .gregorian)
            calendar.timeZone = timeZone
            date = calendar.date(bySettingHour: 9, minute: 0, second: 0, of: day)
        } else {
            date = nil
        }
    }
    guard let date else { return value }
    let formatter = DateFormatter()
    formatter.locale = locale
    formatter.timeZone = timeZone
    formatter.dateStyle = .medium
    formatter.timeStyle = .short
    return formatter.string(from: date)
}
