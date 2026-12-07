# Deployment

1. Generate a random pairing secret locally; do not commit it:
   `python -c "import secrets; print(secrets.token_urlsafe(32))"`
2. Put secrets in an untracked `.env` file:
   - `MESH_PAIR_TOKEN=...`
   - `MCP_ACCESS_TOKEN=...` (one unique token for the first AI client)
   - `MCP_ACCESS_TOKENS=...` (optional comma-separated additional AI-client tokens)
3. Run `docker compose -f deploy/docker-compose.yml up --build -d`.
4. Put a trusted HTTPS reverse proxy in front of both public endpoints:
   - relay API: public phone-facing URL, e.g. `https://relay.example`
   - MCP: public ChatGPT-facing URL, e.g. `https://mcp.example/mcp`
5. In the app's AI settings, enter the HTTPS relay URL and the same pairing token,
   save, then enable the bridge service.
6. In each AI client that supports remote MCP over Streamable HTTP with Bearer
   authentication, add the same MCP URL and that client's own token from
   `MCP_ACCESS_TOKEN` or `MCP_ACCESS_TOKENS`. The endpoint is shared; tokens
   are not. See `../mcp-server/README.md` for token rotation.

Do not expose the relay or MCP over plain public HTTP. The sample compose file is
for the private container network; TLS termination and access controls belong
on the reverse proxy. Do not put the secret in GitHub Actions or repository files.
