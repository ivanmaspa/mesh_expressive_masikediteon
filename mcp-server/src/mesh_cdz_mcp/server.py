"""ChatGPT MCP facade. The relay carries commands; МЭШ credentials stay on Android."""
from __future__ import annotations
import asyncio, json, os
from typing import Any
import httpx
from mcp.server.fastmcp import FastMCP

mcp = FastMCP("mesh-expressive-cdz")
RELAY_URL = os.environ.get("MESH_RELAY_URL", "").rstrip("/")
PAIR_TOKEN = os.environ.get("MESH_PAIR_TOKEN", "")

async def call_phone(operation: str, payload: dict[str, Any] | None = None) -> Any:
    if not RELAY_URL or not PAIR_TOKEN:
        raise RuntimeError("Set MESH_RELAY_URL and MESH_PAIR_TOKEN, then pair the Android app.")
    headers = {"Authorization": f"Bearer {PAIR_TOKEN}"}
    async with httpx.AsyncClient(timeout=15.0) as client:
        created = await client.post(f"{RELAY_URL}/v1/commands",
            json={"operation": operation, "payload": payload or {}}, headers=headers)
        created.raise_for_status()
        command_id = created.json()["id"]
        for _ in range(60):
            await asyncio.sleep(2)
            status = await client.get(f"{RELAY_URL}/v1/commands/{command_id}", headers=headers)
            status.raise_for_status()
            body = status.json()
            if body["state"] == "done":
                result = body.get("response") or {}
                if result.get("error"): raise RuntimeError(result["error"])
                return result.get("result", {})
            if body["state"] in {"expired", "failed"}:
                raise TimeoutError("The phone did not process the command.")
    raise TimeoutError("Timed out. Is the Android bridge enabled and online?")

def validate_url(value: str) -> None:
    if not value.startswith("https://uchebnik.mos.ru/") or "/exam/challenge/" not in value:
        raise ValueError("Only uchebnik.mos.ru challenge URLs are accepted")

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
async def cdz_save_answers(challenge_url: str, attempt_id: str, answers: list[dict[str, Any]]) -> str:
    """Save task answers. This does not complete the attempt."""
    validate_url(challenge_url)
    if not attempt_id.strip() or not answers: raise ValueError("attempt_id and answers are required")
    return json.dumps(await call_phone("cdz_save_answers", {
        "challenge_url": challenge_url, "attempt_id": attempt_id, "answers": answers
    }), ensure_ascii=False)

@mcp.tool()
async def cdz_complete(challenge_url: str, attempt_id: str, confirm: bool = False) -> str:
    """Complete only after the user explicitly confirms with confirm=true."""
    validate_url(challenge_url)
    if not confirm: return "Not completed. Explicit user confirmation is required."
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
    mcp.settings.host = "0.0.0.0"
    mcp.settings.port = int(os.environ.get("PORT", "8000"))
    mcp.run(transport="streamable-http")

if __name__ == "__main__": main()
