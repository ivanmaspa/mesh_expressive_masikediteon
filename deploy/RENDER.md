# Deploy to Render

This is the quickest hosted test path. It creates a public HTTPS relay and a
public Streamable HTTP MCP service. The relay and MCP share a generated random
pairing secret; the secret is never committed to Git.

## Deploy

1. Open Render and choose **New → Blueprint**.
2. Select this repository and branch `feature/chatgpt-cdz-mcp-bridge`.
3. Render reads `render.yaml` and creates `mesh-cdz-relay` and
   `mesh-cdz-mcp`. The relay uses a persistent disk for its SQLite queue.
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
