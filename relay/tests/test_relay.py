import importlib
import json


def load_app(monkeypatch, tmp_path):
    monkeypatch.setenv("MESH_PAIR_TOKEN", "test-pair-token")
    monkeypatch.setenv("MESH_RELAY_DB", str(tmp_path / "test.sqlite3"))
    import mesh_relay.app as module
    importlib.reload(module)
    from fastapi.testclient import TestClient
    return module, TestClient(module.app)


def test_health_is_public(monkeypatch, tmp_path):
    _, client = load_app(monkeypatch, tmp_path)
    response = client.get("/health")
    assert response.status_code == 200
    assert response.json()["ok"] is True


def test_command_requires_pair_token(monkeypatch, tmp_path):
    _, client = load_app(monkeypatch, tmp_path)
    response = client.post("/v1/commands", json={"operation": "cdz_list"})
    assert response.status_code == 401


def test_device_polls_and_returns_command(monkeypatch, tmp_path):
    _, client = load_app(monkeypatch, tmp_path)
    headers = {"Authorization": "Bearer test-pair-token"}
    created = client.post(
        "/v1/commands",
        headers=headers,
        json={"operation": "cdz_start", "payload": {"challenge_url": "https://uchebnik.mos.ru/exam/challenge/42"}},
    )
    assert created.status_code == 200
    command_id = created.json()["id"]

    polled = client.get("/v1/device/next", headers=headers)
    command = polled.json()["command"]
    assert command["id"] == command_id
    assert command["operation"] == "cdz_start"

    finished = client.post(
        f"/v1/device/{command_id}/result",
        headers=headers,
        json={"result": {"challenge_attempt_id": 123}},
    )
    assert finished.status_code == 200

    status = client.get(f"/v1/commands/{command_id}", headers=headers)
    assert status.json()["state"] == "done"
    assert status.json()["response"]["result"]["challenge_attempt_id"] == 123


def test_unknown_operation_is_rejected(monkeypatch, tmp_path):
    _, client = load_app(monkeypatch, tmp_path)
    response = client.post(
        "/v1/commands",
        headers={"Authorization": "Bearer test-pair-token"},
        json={"operation": "arbitrary_http"},
    )
    assert response.status_code == 400
