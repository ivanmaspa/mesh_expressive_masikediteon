"""MCP facade for a paired Android МЭШ Expressive bridge.

The Android app remains the sole holder of МЭШ cookies and access tokens.
This process only forwards authenticated, narrowly-scoped commands.
"""
from __future__ import annotations

import json
import os
from typing import Any

import httpx
from mcp.server.fastmcp import FastMCP

mcp = FastMCP("mesh-expressive-cdz")
BRIDGE_URL = os.environ.get("MESH_BRIDGE_URL", "").rstrip("/")
BRIDGE_TOKEN = os.environ.get("MESH_BRIDGE_TOKEN", "")


class BridgeNotConfigured(RuntimeError):
    pass


async def call_phone(path: str, payload: dict[str, Any] | None = None) -> Any:
    if not BRIDGE_URL or not BRIDGE_TOKEN:
        raise BridgeNotConfigured(
            "Android bridge is not paired. Open МЭШ Expressive → Settings → "
            "ChatGPT bridge and pair this MCP server first."
        )
    async with httpx.AsyncClient(timeout=45.0) as client:
        response = await client.post(
            f"{BRIDGE_URL}/v1/{path.lstrip('/')}",
            json=payload or {},
            headers={"Authorization": f"Bearer {BRIDGE_TOKEN}"},
        )
        response.raise_for_status()
        return response.json()


@mcp.tool()
async def cdz_list() -> str:
    """List CDZ assignments available in the currently signed-in app profile."""
    return json.dumps(await call_phone("cdz/list"), ensure_ascii=False)


@mcp.tool()
async def cdz_get(challenge_url: str) -> str:
    """Fetch a CDZ task, including task text, choices and image/material URLs.

    challenge_url must be a task URL already obtained from cdz_list.
    """
    if "uchebnik.mos.ru" not in challenge_url or "/exam/challenge/" not in challenge_url:
        raise ValueError("Only a challenge URL returned by cdz_list is accepted.")
    return json.dumps(
        await call_phone("cdz/get", {"challenge_url": challenge_url}),
        ensure_ascii=False,
    )


@mcp.tool()
async def cdz_start(challenge_url: str) -> str:
    """Start a CDZ attempt in the signed-in app profile."""
    if "uchebnik.mos.ru" not in challenge_url or "/exam/challenge/" not in challenge_url:
        raise ValueError("Only a challenge URL returned by cdz_list is accepted.")
    return json.dumps(
        await call_phone("cdz/start", {"challenge_url": challenge_url}),
        ensure_ascii=False,
    )


@mcp.tool()
async def cdz_save_answers(attempt_id: str, answers: list[dict[str, Any]]) -> str:
    """Save answers to an active attempt. Does not complete/submit the attempt."""
    if not attempt_id.strip() or not answers:
        raise ValueError("attempt_id and at least one answer are required.")
    return json.dumps(
        await call_phone("cdz/save-answers", {
            "attempt_id": attempt_id,
            "answers": answers,
        }),
        ensure_ascii=False,
    )


@mcp.tool()
async def cdz_complete(attempt_id: str, confirm: bool = False) -> str:
    """Complete an attempt only when confirm=true is explicitly supplied."""
    if not confirm:
        return "Not completed. Ask the user for explicit confirmation, then call again with confirm=true."
    if not attempt_id.strip():
        raise ValueError("attempt_id is required.")
    return json.dumps(
        await call_phone("cdz/complete", {"attempt_id": attempt_id}),
        ensure_ascii=False,
    )


@mcp.tool()
async def cdz_result(challenge_url: str, attempt_id: str) -> str:
    """Fetch the official result and score for a completed CDZ attempt."""
    if "uchebnik.mos.ru" not in challenge_url or "/exam/challenge/" not in challenge_url:
        raise ValueError("Only a challenge URL returned by cdz_list is accepted.")
    return json.dumps(
        await call_phone("cdz/result", {
            "challenge_url": challenge_url,
            "attempt_id": attempt_id,
        }),
        ensure_ascii=False,
    )


def main() -> None:
    mcp.run()


if __name__ == "__main__":
    main()
