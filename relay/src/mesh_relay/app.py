"""Small command relay. It stores command payloads/results, never МЭШ credentials."""
from __future__ import annotations

import os
import secrets
import sqlite3
import time
from pathlib import Path
from contextlib import contextmanager
from collections.abc import Iterator
from typing import Any

from fastapi import FastAPI, Header, HTTPException
from pydantic import BaseModel, Field

DB = Path(os.environ.get("MESH_RELAY_DB", "mesh-relay.sqlite3"))
PAIR_TOKEN = os.environ.get("MESH_PAIR_TOKEN", "")
app = FastAPI(title="МЭШ Expressive secure relay", version="0.1.0")


@contextmanager
def db() -> Iterator[sqlite3.Connection]:
    con = sqlite3.connect(DB, timeout=15)
    con.row_factory = sqlite3.Row
    try:
        con.execute("""CREATE TABLE IF NOT EXISTS commands (
            id TEXT PRIMARY KEY, payload TEXT NOT NULL, state TEXT NOT NULL,
            result TEXT, created REAL NOT NULL, updated REAL NOT NULL
        )""")
        yield con
        con.commit()
    except Exception:
        con.rollback()
        raise
    finally:
        con.close()


def authorize(value: str | None) -> None:
    if not PAIR_TOKEN or not value or not secrets.compare_digest(
        value.removeprefix("Bearer ").strip(), PAIR_TOKEN
    ):
        raise HTTPException(401, "Invalid pairing token")


class Command(BaseModel):
    operation: str
    payload: dict[str, Any] = Field(default_factory=dict)


class CommandResult(BaseModel):
    result: dict[str, Any] = Field(default_factory=dict)
    error: str | None = None


@app.get("/health")
def health():
    return {"ok": True, "service": "mesh-expressive-relay"}


@app.post("/v1/commands")
def create_command(command: Command, authorization: str | None = Header(default=None)):
    authorize(authorization)
    allowed = {"cdz_list", "cdz_get", "cdz_start", "cdz_save_answers", "cdz_complete", "cdz_result"}
    if command.operation not in allowed:
        raise HTTPException(400, "Unsupported operation")
    ident = secrets.token_urlsafe(18)
    now = time.time()
    import json
    with db() as con:
        con.execute("INSERT INTO commands VALUES (?, ?, 'queued', NULL, ?, ?)",
                    (ident, json.dumps(command.model_dump(), ensure_ascii=False), now, now))
    return {"id": ident, "state": "queued"}


@app.get("/v1/device/next")
def next_command(authorization: str | None = Header(default=None)):
    authorize(authorization)
    import json
    with db() as con:
        row = con.execute("SELECT id,payload FROM commands WHERE state='queued' ORDER BY created LIMIT 1").fetchone()
        if row is None:
            return {"command": None}
        changed = con.execute("UPDATE commands SET state='running',updated=? WHERE id=? AND state='queued'",
                              (time.time(), row["id"])).rowcount
        if not changed:
            return {"command": None}
    return {"command": {"id": row["id"], **json.loads(row["payload"])}}


@app.post("/v1/device/{command_id}/result")
def finish_command(command_id: str, body: CommandResult, authorization: str | None = Header(default=None)):
    authorize(authorization)
    import json
    with db() as con:
        changed = con.execute(
            "UPDATE commands SET state='done',result=?,updated=? WHERE id=? AND state='running'",
            (json.dumps(body.model_dump(), ensure_ascii=False), time.time(), command_id)
        ).rowcount
    if not changed:
        raise HTTPException(404, "Unknown or already completed command")
    return {"ok": True}


@app.get("/v1/commands/{command_id}")
def command_status(command_id: str, authorization: str | None = Header(default=None)):
    authorize(authorization)
    import json
    with db() as con:
        row = con.execute("SELECT state,result,created FROM commands WHERE id=?", (command_id,)).fetchone()
    if row is None:
        raise HTTPException(404, "Command not found")
    if row["state"] != "done" and time.time() - row["created"] > 120:
        with db() as con:
            con.execute("UPDATE commands SET state='expired',updated=? WHERE id=?", (time.time(), command_id))
        return {"state": "expired"}
    return {"state": row["state"], "response": json.loads(row["result"]) if row["result"] else None}


def main():
    import uvicorn
    uvicorn.run("mesh_relay.app:app", host="0.0.0.0", port=int(os.environ.get("PORT", "8080")))
