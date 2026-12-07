import importlib


def load_server(monkeypatch):
    monkeypatch.setenv("MCP_ACCESS_TOKEN", "primary-token")
    monkeypatch.setenv("MCP_ACCESS_TOKENS", "claude-token, gemini-token, cursor-token")
    import mesh_cdz_mcp.server as server
    return importlib.reload(server)


def test_accepts_primary_and_multiple_client_tokens(monkeypatch):
    server = load_server(monkeypatch)
    assert server.is_authorized("Bearer primary-token")
    assert server.is_authorized("Bearer claude-token")
    assert server.is_authorized("Bearer gemini-token")
    assert server.is_authorized("Bearer cursor-token")


def test_rejects_unknown_or_malformed_tokens(monkeypatch):
    server = load_server(monkeypatch)
    assert not server.is_authorized("Bearer wrong-token")
    assert not server.is_authorized("Basic primary-token")
    assert not server.is_authorized("")


def test_supports_legacy_single_token(monkeypatch):
    monkeypatch.setenv("MCP_ACCESS_TOKEN", "legacy-token")
    monkeypatch.delenv("MCP_ACCESS_TOKENS", raising=False)
    import mesh_cdz_mcp.server as server
    server = importlib.reload(server)
    assert server.is_authorized("Bearer legacy-token")
    assert not server.is_authorized("Bearer another-token")


def test_deduplicates_and_ignores_empty_tokens(monkeypatch):
    monkeypatch.setenv("MCP_ACCESS_TOKEN", "")
    monkeypatch.setenv("MCP_ACCESS_TOKENS", "one-token, ,one-token,two-token")
    import mesh_cdz_mcp.server as server
    server = importlib.reload(server)
    assert server.configured_access_tokens() == {"one-token", "two-token"}
