# Secure command relay

This relay is a mailbox, not a МЭШ API proxy. It stores queued commands and their
responses. It never receives МЭШ cookies, OAuth tokens, passwords or access tokens.
Use HTTPS in production and set a long random `MESH_PAIR_TOKEN` secret. Do not
commit secrets or database files.

The same pairing token is configured in the Android bridge and MCP server.
The phone polls `GET /v1/device/next`; MCP submits work to `POST /v1/commands`
and polls `GET /v1/commands/{id}`. This is a single-device prototype; use a
separate token and device identity per installation before multi-user hosting.

Run: `pip install . && MESH_PAIR_TOKEN="$(python -c 'import secrets; print(secrets.token_urlsafe(32))')" mesh-relay`.
