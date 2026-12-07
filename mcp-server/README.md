# ChatGPT ↔ МЭШ Expressive

A separate MCP server for ChatGPT (not the app's in-app model provider).
Tools: `cdz_list`, `cdz_get`, `cdz_start`, `cdz_save_answers`,
`cdz_complete`, and `cdz_result`.

Architecture: ChatGPT MCP → HTTPS relay mailbox → Android app bridge →
existing `CdzSolveClient` + encrypted `SessionManager` → МЭШ.

МЭШ tokens/cookies remain on Android. Relay stores only queued task commands and
results. Set the same random `MESH_PAIR_TOKEN` on relay, phone and MCP. Never
commit secrets or put МЭШ credentials in environment variables/logs.

Deploy `../relay` behind HTTPS, then run with
`MESH_RELAY_URL=https://your-relay MESH_PAIR_TOKEN=... mesh-cdz-mcp`.
The Android polling bridge must be enabled and online. Remote MCP transport and
ChatGPT connector registration are deployment/account steps; this repository
does not auto-register a tool in an existing ChatGPT chat.
