"""Standalone task REST contract shared by phone clients and Web."""

from __future__ import annotations

from fastapi.testclient import TestClient

from nanomuse.config import Settings
from nanomuse.llm import MockLLM
from nanomuse.server import create_app
from nanomuse.server.service import MuseService


def test_standalone_task_api_contract(settings: Settings) -> None:
    settings.server.token = "task-contract-token"
    service = MuseService(settings, llm=MockLLM([]))
    app = create_app(settings, service)
    with TestClient(app) as client:
        client.headers["Authorization"] = "Bearer task-contract-token"

        created = client.post("/api/tasks", json={
            "title": "Book dentist", "description": "Call the clinic", "priority": "high",
            "due_at": "2027-01-10T09:30:00+08:00",
        })
        assert created.status_code == 200
        task = created.json()
        assert task["title"] == "Book dentist"
        assert task["status"] == "open"
        assert task["priority"] == "high"
        assert task["source"] == "user"
        assert task["completed_at"] is None

        listed = client.get("/api/tasks")
        assert listed.status_code == 200
        assert [item["id"] for item in listed.json()] == [task["id"]]

        scheduled = client.patch(f"/api/tasks/{task['id']}", json={
            "due_at": "2027-01-11T10:15:00+08:00", "priority": "low",
        })
        assert scheduled.status_code == 200
        assert scheduled.json()["due_at"] == "2027-01-11T10:15:00+08:00"
        assert scheduled.json()["priority"] == "low"
        cleared = client.patch(f"/api/tasks/{task['id']}", json={"due_at": ""})
        assert cleared.status_code == 200
        assert cleared.json()["due_at"] is None

        edited = client.patch(f"/api/tasks/{task['id']}", json={"title": "Book dentist appointment"})
        assert edited.status_code == 200
        assert edited.json()["title"] == "Book dentist appointment"

        completed = client.patch(f"/api/tasks/{task['id']}", json={"status": "done"})
        assert completed.status_code == 200
        assert completed.json()["completed_at"]
        assert client.get("/api/tasks").json() == []
        assert client.get("/api/tasks?all=1").json()[0]["status"] == "done"

        reopened = client.patch(f"/api/tasks/{task['id']}", json={"status": "open"})
        assert reopened.status_code == 200
        assert reopened.json()["completed_at"] is None

        assert client.delete(f"/api/tasks/{task['id']}").json() == {"ok": True}
        assert client.delete(f"/api/tasks/{task['id']}").status_code == 404
        assert client.patch("/api/tasks/missing", json={"status": "done"}).status_code == 404
        assert client.patch(f"/api/tasks/{task['id']}", json={}).status_code == 400

        assert client.post("/api/tasks", json={"title": "Bad priority", "priority": "urgent"}).status_code == 400
        assert client.post("/api/tasks", json={"title": "Bad date", "due_at": "tomorrow"}).status_code == 400
