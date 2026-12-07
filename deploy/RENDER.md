# Deploy to Render

This is a no-cost test deployment path. It creates a public HTTPS relay and a
public Streamable HTTP MCP service on Render's Free web-service tier. Both
services use generated secrets; no secret is committed to Git. Free instances
have an ephemeral filesystem and may restart or sleep. The relay queue is stored
under `/tmp`, so pending commands and results can be lost on restart or spin-down.
This is for testing, not reliable everyday use. Frequent phone polling may keep
the relay awake and consumes the workspace's monthly free instance hours.

## Deploy

1. Open Render and choose **New → Blueprint**.
2. Select this repository and branch `feature/chatgpt-cdz-mcp-bridge`.
3. Render reads `render.yaml` and creates `mesh-cdz-relay` and
   `mesh-cdz-mcp`. The relay stores its SQLite queue under `/tmp`, which is ephemeral on Render Free. Queue data can disappear when the instance restarts or spins down.
4. Wait until both services are healthy.

## Pair the Android app

1. In Render, open the `mesh-cdz-relay` service → Environment.
2. Reveal/copy the generated `MESH_PAIR_TOKEN`. Treat it like a password.
3. In the app's AI settings, set the relay URL to
   `https://mesh-cdz-relay.onrender.com` and paste the pairing token.
4. Save and enable the bridge. Keep the app online while testing.

## ChatGPT MCP endpoint

The Streamable HTTP endpoint is:

`https://mesh-cdz-mcp.onrender.com/mcp`

Configure the MCP endpoint with **Bearer token** authentication using the
`MCP_ACCESS_TOKEN` value copied above. The server rejects unauthenticated
requests. Add it as a remote MCP server in ChatGPT settings if your
plan/workspace supports custom connectors. The repository cannot register a
connector in a ChatGPT account automatically.

## Test

Call `cdz_list` first. If it returns an empty list, open the МЭШ Expressive app
and refresh homework so its local cache contains assignments. Then use a
challenge URL from the returned list with `cdz_get` and `cdz_start`.

Do not publish the pairing token or send it in chat. Do not expose the relay
with the token disabled. The phone must remain connected and the bridge service
must remain enabled to receive commands.
