"""Authenticated ChatGPT MCP facade; МЭШ credentials stay on Android."""
from __future__ import annotations

import asyncio
import hmac
import json
import os
from typing import Any
from urllib.parse import parse_qs, urlparse

import httpx
import uvicorn
from mcp.server.fastmcp import FastMCP

mcp = FastMCP("mesh-expressive-cdz")
RELAY_URL = os.environ.get("MESH_RELAY_URL", "").rstrip("/")
PAIR_TOKEN = os.environ.get("MESH_PAIR_TOKEN", "")
MCP_ACCESS_TOKEN = os.environ.get("MCP_ACCESS_TOKEN", "")


def configured_access_tokens() -> set[str]:
    """Load legacy and per-client bearer tokens from environment variables."""
    values = [MCP_ACCESS_TOKEN]
    values.extend(os.environ.get("MCP_ACCESS_TOKENS", "").split(","))
    return {value.strip() for value in values if value.strip()}


def is_authorized(authorization: str, allowed_tokens: set[str] | None = None) -> bool:
    """Compare a bearer credential against every configured client token."""
    if not authorization.startswith("Bearer "):
        return False
    supplied = authorization[7:]
    tokens = configured_access_tokens() if allowed_tokens is None else allowed_tokens
    return bool(supplied) and any(hmac.compare_digest(supplied, token) for token in tokens)


class BearerAuthMiddleware:
    """Require a separate bearer token before exposing any MCP HTTP endpoint."""

    def __init__(self, app):
        self.app = app

    async def __call__(self, scope, receive, send):
        if scope["type"] == "http":
            headers = dict(scope.get("headers", []))
            supplied = headers.get(b"authorization", b"").decode("latin-1")
            if not is_authorized(supplied):
                body = b'{"error":"unauthorized"}'
                await send({
                    "type": "http.response.start",
                    "status": 401,
                    "headers": [
                        (b"content-type", b"application/json"),
                        (b"www-authenticate", b"Bearer"),
                        (b"content-length", str(len(body)).encode("ascii")),
                    ],
                })
                await send({"type": "http.response.body", "body": body})
                return
        await self.app(scope, receive, send)


async def call_phone(operation: str, payload: dict[str, Any] | None = None) -> Any:
    if not RELAY_URL or not PAIR_TOKEN:
        raise RuntimeError("Set MESH_RELAY_URL and MESH_PAIR_TOKEN, then pair the Android app.")
    headers = {"Authorization": f"Bearer {PAIR_TOKEN}"}
    async with httpx.AsyncClient(timeout=15.0) as client:
        created = await client.post(
            f"{RELAY_URL}/v1/commands",
            json={"operation": operation, "payload": payload or {}},
            headers=headers,
        )
        created.raise_for_status()
        command_id = created.json()["id"]
        for _ in range(60):
            await asyncio.sleep(2)
            status = await client.get(
                f"{RELAY_URL}/v1/commands/{command_id}", headers=headers
            )
            status.raise_for_status()
            body = status.json()
            if body["state"] == "done":
                result = body.get("response") or {}
                if result.get("error"):
                    raise RuntimeError(result["error"])
                return result.get("result", {})
            if body["state"] in {"expired", "failed"}:
                raise TimeoutError("The phone did not process the command.")
    raise TimeoutError("Timed out. Is the Android bridge enabled and online?")


def validate_url(value: str) -> None:
    parsed = urlparse(value)
    if parsed.scheme != "https" or parsed.hostname != "uchebnik.mos.ru":
        raise ValueError("Only HTTPS links from uchebnik.mos.ru are accepted")

    # Homework often stores a launcher URL whose activity_url query parameter
    # contains the actual challenge page. Validate the decoded destination too.
    candidates = [parsed]
    activity_url = parse_qs(parsed.query).get("activity_url", [])
    if activity_url:
        candidates.append(urlparse(activity_url[0]))

    if not any(
        candidate.scheme == "https"
        and candidate.hostname == "uchebnik.mos.ru"
        and "/exam/challenge/" in candidate.path
        for candidate in candidates
    ):
        raise ValueError("The link does not contain an official CDZ challenge URL")


@mcp.tool()
async def cdz_list() -> str:
    """List CDZ assignments available in the signed-in МЭШ Expressive app."""
    return json.dumps(await call_phone("cdz_list"), ensure_ascii=False)


@mcp.tool()
async def cdz_get(challenge_url: str) -> str:
    """Read challenge metadata; use cdz_start to receive the actual task payload."""
    validate_url(challenge_url)
    return json.dumps(await call_phone("cdz_get", {"challenge_url": challenge_url}), ensure_ascii=False)


@mcp.tool()
async def cdz_start(challenge_url: str) -> str:
    """Start a CDZ attempt in the signed-in app profile."""
    validate_url(challenge_url)
    return json.dumps(await call_phone("cdz_start", {"challenge_url": challenge_url}), ensure_ascii=False)


@mcp.tool()
async def cdz_save_answers(
    challenge_url: str, attempt_id: str, answers: list[dict[str, Any]]
) -> str:
    """Save task answers. This does not complete the attempt."""
    validate_url(challenge_url)
    if not attempt_id.strip() or not answers:
        raise ValueError("attempt_id and answers are required")
    return json.dumps(await call_phone("cdz_save_answers", {
        "challenge_url": challenge_url, "attempt_id": attempt_id, "answers": answers
    }), ensure_ascii=False)


@mcp.tool()
async def cdz_complete(
    challenge_url: str, attempt_id: str, confirm: bool = False
) -> str:
    """Complete only after the user explicitly confirms with confirm=true."""
    validate_url(challenge_url)
    if not confirm:
        return "Not completed. Explicit user confirmation is required."
    return json.dumps(await call_phone("cdz_complete", {
        "challenge_url": challenge_url, "attempt_id": attempt_id
    }), ensure_ascii=False)


@mcp.tool()
async def cdz_result(challenge_url: str, attempt_id: str) -> str:
    """Fetch the official result and score."""
    validate_url(challenge_url)
    return json.dumps(await call_phone("cdz_result", {
        "challenge_url": challenge_url, "attempt_id": attempt_id
    }), ensure_ascii=False)


def main() -> None:
    if not configured_access_tokens():
        raise RuntimeError("Set MCP_ACCESS_TOKEN or MCP_ACCESS_TOKENS; refusing to start an unauthenticated MCP server.")
    app = BearerAuthMiddleware(mcp.streamable_http_app())
    uvicorn.run(app, host="0.0.0.0", port=int(os.environ.get("PORT", "8000")))


if __name__ == "__main__":
    main()
