import Foundation
import XCTest
@testable import Minis

final class AppServerMemoryTests: XCTestCase {
    func testServerURLAllowsHTTPSAndPrivateLANHTTPOnly() throws {
        XCTAssertEqual(
            try AppServerConnectionClient.normalizedBaseURL("https://agent.example.com/"),
            "https://agent.example.com"
        )
        XCTAssertEqual(
            try AppServerConnectionClient.normalizedBaseURL("http://192.168.1.20:8787"),
            "http://192.168.1.20:8787"
        )
        XCTAssertEqual(
            try AppServerConnectionClient.normalizedBaseURL("http://127.0.0.1:8787"),
            "http://127.0.0.1:8787"
        )
    }

    func testServerURLRejectsRemoteHTTPAndNonRootPaths() {
        XCTAssertThrowsError(try AppServerConnectionClient.normalizedBaseURL("http://8.8.8.8:8787"))
        XCTAssertThrowsError(try AppServerConnectionClient.normalizedBaseURL("https://agent.example.com/api"))
        XCTAssertThrowsError(try AppServerConnectionClient.normalizedBaseURL("https://user:pass@agent.example.com"))
        XCTAssertThrowsError(try AppServerConnectionClient.normalizedBaseURL("https://agent.example.com?token=secret"))
        XCTAssertThrowsError(try AppServerConnectionClient.normalizedBaseURL("file:///tmp/server"))
    }

    func testMemoryDecoderPreservesUnknownCategoriesAndOptionalUpdateTimestamp() throws {
        let json = """
        [
          {
            "id": "m-1",
            "content": "Prefers concise answers",
            "category": "future_category",
            "created_at": "2026-12-26T08:00:00Z",
            "source": "user",
            "updated_at": ""
          }
        ]
        """.data(using: .utf8)!

        let items = try JSONDecoder().decode([AppServerMemoryItem].self, from: json)
        XCTAssertEqual(items.count, 1)
        XCTAssertEqual(items[0].category, "future_category")
        XCTAssertEqual(items[0].updatedAt, "")
        XCTAssertEqual(items[0].source, "user")
    }

    func testChangeHistoryDecoderIgnoresAdditionalBeforeAndAfterPayloads() throws {
        let json = """
        [
          {
            "id": "change-1",
            "at": "2026-12-26T08:10:00Z",
            "action": "forget",
            "before": [{"id": "m-1", "content": "A fact"}],
            "after": null,
            "reason": "User request",
            "restored": false
          }
        ]
        """.data(using: .utf8)!

        let changes = try JSONDecoder().decode([AppServerMemoryChange].self, from: json)
        XCTAssertEqual(changes.count, 1)
        XCTAssertEqual(changes[0].action, "forget")
        XCTAssertEqual(changes[0].reason, "User request")
        XCTAssertFalse(changes[0].restored)
    }
}
