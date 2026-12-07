# Deployment

1. Generate a random pairing secret locally; do not commit it:
   `python -c "import secrets; print(secrets.token_urlsafe(32))"`
2. Put it in an untracked `.env` file as `MESH_PAIR_TOKEN=...`.
3. Run `docker compose -f deploy/docker-compose.yml up --build -d`.
4. Put a trusted HTTPS reverse proxy in front of both public endpoints:
   - relay API: public phone-facing URL, e.g. `https://relay.example`
   - MCP: public ChatGPT-facing URL, e.g. `https://mcp.example/mcp`
5. In the app's AI settings, enter the HTTPS relay URL and the same pairing token,
   save, then enable the bridge service.
6. Connect the remote MCP endpoint in ChatGPT using the MCP URL and complete
   the connection/authorization flow.

Do not expose the relay or MCP over plain public HTTP. The sample compose file is
for the private container network; TLS termination and access controls belong
on the reverse proxy. Do not put the secret in GitHub Actions or repository files.
