"""The structured memory REST contract consumed by the Web client."""

from __future__ import annotations

from collections.abc import Iterator

import pytest
from fastapi.testclient import TestClient

from nanomuse.config import Settings
from nanomuse.llm import MockLLM
from nanomuse.server import create_app
from nanomuse.server.service import MuseService


@pytest.fixture()
def memory_api(settings: Settings) -> Iterator[TestClient]:
    settings.server.token = "memory-contract-token"
    service = MuseService(settings, llm=MockLLM([]))
    app = create_app(settings, service)
    with TestClient(app) as client:
        client.headers["Authorization"] = "Bearer memory-contract-token"
        yield client


def test_memory_item_and_change_history_contract(memory_api: TestClient) -> None:
    created = memory_api.post(
        "/api/memory",
        json={"content": "Prefers concise answers", "category": "preference"},
    )
    assert created.status_code == 200
    item = created.json()
    assert item["content"] == "Prefers concise answers"
    assert item["category"] == "preference"
    assert item["source"] == "user"
    assert item["id"]
    assert item["created_at"]
    assert "updated_at" in item

    listed = memory_api.get("/api/memory")
    assert listed.status_code == 200
    assert item in listed.json()

    forgotten = memory_api.delete(f"/api/memory/{item['id']}")
    assert forgotten.status_code == 200
    assert forgotten.json() == {"ok": True}
    assert all(row["id"] != item["id"] for row in memory_api.get("/api/memory").json())

    changes = memory_api.get("/api/memory/changes?limit=30")
    assert changes.status_code == 200
    forget_change = next(change for change in changes.json() if change["action"] == "forget")
    assert forget_change["before"][0]["id"] == item["id"]
    assert forget_change["after"] is None
    assert forget_change["restored"] is False

    restored = memory_api.post(f"/api/memory/changes/{forget_change['id']}/restore")
    assert restored.status_code == 200
    assert restored.json()["restored"] is True
    assert any(row["id"] == item["id"] for row in memory_api.get("/api/memory").json())


def test_memory_contract_rejects_missing_ids_and_accepts_unknown_categories(
    memory_api: TestClient,
) -> None:
    created = memory_api.post(
        "/api/memory",
        json={"content": "A future category is still valid", "category": "future_category"},
    )
    assert created.status_code == 200
    assert created.json()["category"] == "future_category"

    assert memory_api.delete("/api/memory/not-a-real-memory-id").status_code == 404


def test_health_probe_is_public_but_memory_api_requires_bearer_token(
    memory_api: TestClient,
) -> None:
    health = memory_api.get("/api/health")
    assert health.status_code == 200
    assert health.json()["ok"] is True
    assert health.json()["auth"] is True

    memory_api.headers.pop("Authorization")
    assert memory_api.get("/api/state").status_code == 401

    # A client can still distinguish a reachable server from failed authentication.
    health_without_credentials = memory_api.get("/api/health")
    assert health_without_credentials.status_code == 200
    assert health_without_credentials.json()["ok"] is True
