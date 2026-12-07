# ChatGPT ↔ МЭШ Expressive (MCP)

This package is the **ChatGPT-facing MCP server**, not the in-app OpenAI-compatible
AI feature. It exposes CDZ tools and forwards calls to a paired Android bridge.

## Tools

- `cdz_list` — list assignments from the signed-in app profile.
- `cdz_get` — read task content and materials.
- `cdz_start` — start an attempt.
- `cdz_save_answers` — save answers, without completing the attempt.
- `cdz_complete` — complete only after an explicit `confirm=true`.
- `cdz_result` — read the official result/score.

## Security model

МЭШ cookies, OAuth tokens and access tokens must remain inside Android's protected
`SessionManager`. They must never be copied into ChatGPT, MCP environment variables,
logs, GitHub Actions or a hosted relay. The MCP bearer token is a separate,
revocable pairing credential and grants only access to this app bridge.

The MCP server expects an authenticated Android bridge implementing these routes:

| Route | Method | Purpose |
|---|---|---|
| `/v1/cdz/list` | POST | List assignments |
| `/v1/cdz/get` | POST | Read task/materials |
| `/v1/cdz/start` | POST | Start attempt |
| `/v1/cdz/save-answers` | POST | Save answers only |
| `/v1/cdz/complete` | POST | Complete attempt |
| `/v1/cdz/result` | POST | Official result |

Every route must execute inside the Android app using its existing `CdzSolveClient`
and `SessionManager`; do not implement a second copy of МЭШ authentication in this
server. The phone bridge must reject requests without the pairing bearer token,
bind the pairing to one user/device, rate-limit requests, and redact credentials
from logs.

## Run locally

Python 3.11+:

```bash
cd mcp-server
python -m venv .venv
. .venv/bin/activate
pip install -e .
MESH_BRIDGE_URL=https://YOUR-PAIRED-BRIDGE MESH_BRIDGE_TOKEN=YOUR_RANDOM_PAIRING_TOKEN mesh-cdz-mcp
```

The command uses MCP stdio transport. For ChatGPT remote connection, deploy the
MCP process behind a supported HTTPS MCP transport/gateway and connect it through
ChatGPT's app/connector settings. A GitHub repository or this package alone does
not register a tool in a ChatGPT conversation.

## Current implementation boundary

This commit adds the MCP tool contract and secure forwarding client. The Android
bridge routes and pairing UI are the next required implementation step; until
those exist and a reachable MCP endpoint is deployed, these tools correctly report
that the phone is not paired. No fake connection or token export is used.
