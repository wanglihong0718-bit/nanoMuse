import Foundation
import XCTest
@testable import Minis

final class AppServerTodayTests: XCTestCase {
    func testTodayDecoderPreservesCalendarRemindersGoalsAndFollowups() throws {
        let json = """
        {
          "date": "2026-12-26",
          "calendar_configured": true,
          "calendar_errors": [],
          "events": [
            {
              "uid": "event-1",
              "summary": "Dentist",
              "start": "2026-12-26T10:00:00+08:00",
              "end": "2026-12-26T11:00:00+08:00",
              "all_day": false,
              "location": "Chaoyang",
              "calendar": "Personal"
            }
          ],
          "tasks": [
            {
              "id": "task-1", "title": "Buy groceries", "description": "",
              "status": "open", "priority": "normal", "due_at": null,
              "source": "user", "created_at": "2026-12-25T10:00:00Z",
              "updated_at": "2026-12-25T10:00:00Z", "completed_at": null
            }
          ],
          "reminders": [
            {
              "id": "r-1",
              "text": "Call mum",
              "kind": "remind",
              "status": "active",
              "next_at": "2026-12-26T12:00:00+08:00",
              "repeat": "",
              "timezone": "Asia/Shanghai",
              "fired": 0
            }
          ],
          "goals": [
            {
              "goal_id": "g-1",
              "title": "Learn English",
              "category": "learning",
              "due": "2026-12-31",
              "overdue": false,
              "next_step": "Practice speaking",
              "progress": { "done": 1, "total": 4 }
            }
          ],
          "check_ins": [
            {
              "goal_id": "g-1",
              "title": "Learn English",
              "at": "2026-12-26T18:00:00+08:00",
              "cadence": "daily 18:00",
              "timezone": "Asia/Shanghai"
            }
          ],
          "followups": [
            {
              "id": "followup-1",
              "kind": "goal",
              "title": "Learn English",
              "detail": "Practice speaking",
              "due": "2026-12-26"
            },
            {
              "id": "waiting-1",
              "kind": "waiting",
              "title": "Reply to Alex",
              "detail": "Need to reply",
              "due": "2026-12-26"
            }
          ]
        }
        """.data(using: .utf8)!

        let snapshot = try JSONDecoder().decode(AppServerTodaySnapshot.self, from: json)
        XCTAssertEqual(snapshot.date, "2026-12-26")
        XCTAssertTrue(snapshot.calendarConfigured)
        XCTAssertEqual(snapshot.events.first?.summary, "Dentist")
        XCTAssertEqual(snapshot.reminders.first?.text, "Call mum")
        XCTAssertEqual(snapshot.reminders.first?.timezone, "Asia/Shanghai")
        XCTAssertEqual(snapshot.tasks.first?.title, "Buy groceries")
        XCTAssertEqual(snapshot.tasks.first?.status, "open")
        XCTAssertEqual(snapshot.goals.first?.nextStep, "Practice speaking")
        XCTAssertEqual(snapshot.goals.first?.progress.done, 1)
        XCTAssertEqual(snapshot.checkIns.first?.cadence, "daily 18:00")
        XCTAssertEqual(snapshot.checkIns.first?.timezone, "Asia/Shanghai")
        XCTAssertEqual(snapshot.followups.first?.detail, "Practice speaking")
        XCTAssertEqual(snapshot.followups.last?.title, "Reply to Alex")
    }


    func testTaskDeadlineDatePickerRoundTripsAndKeepsDateOnlyValues() {
        let original = todayTaskDueDate("2026-12-26T10:00:00+08:00")!
        let shanghai = TimeZone(identifier: "Asia/Shanghai")!
        let serialized = todayTaskDueAtISO8601(original, timeZone: shanghai)
        XCTAssertTrue(serialized.hasSuffix("+08:00"))
        XCTAssertEqual(todayTaskDueDate(serialized), original)

        let dateOnly = todayTaskDueDate("2026-12-31")!
        let components = Calendar.current.dateComponents([.year, .month, .day, .hour], from: dateOnly)
        XCTAssertEqual(components.year, 2026)
        XCTAssertEqual(components.month, 12)
        XCTAssertEqual(components.day, 31)
        XCTAssertEqual(components.hour, 9)
        let expectedFormatter = DateFormatter()
        expectedFormatter.locale = .current
        expectedFormatter.timeZone = .current
        expectedFormatter.dateStyle = .medium
        expectedFormatter.timeStyle = .short
        XCTAssertEqual(todayTaskDueLabel("2026-12-31"), expectedFormatter.string(from: dateOnly))
    }

    func testTodayClockLabelUsesLocalTimeZone() {
        let utc = TimeZone(secondsFromGMT: 0)!
        let losAngeles = TimeZone(identifier: "America/Los_Angeles")!
        let locale = Locale(identifier: "en_GB")
        XCTAssertEqual(
            todayClockLabel("2026-12-26T10:00:00+08:00", timeZone: utc, locale: locale),
            "02:00"
        )
        XCTAssertEqual(
            todayClockLabel("2026-12-26T10:00:00+08:00", timeZone: losAngeles, locale: locale),
            "18:00"
        )
        XCTAssertEqual(todayClockLabel("2026-12-31", timeZone: utc, locale: locale), "2026-12-31")
    }
}
