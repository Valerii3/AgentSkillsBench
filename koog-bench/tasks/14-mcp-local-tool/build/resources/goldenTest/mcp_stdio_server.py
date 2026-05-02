#!/usr/bin/env python3
"""
Minimal MCP stdio server used by koog-bench task 14 tests.

Speaks newline-delimited JSON-RPC 2.0 over stdin/stdout per the MCP spec.
Only implements the methods the koog MCP client actually invokes during a
typical "list tools then call one" session: initialize, notifications/initialized,
tools/list, tools/call. No external dependencies — Python stdlib only.

Exposes a single tool:
    lookup_account(account_id: str) -> "Account <id> is ACTIVE"
"""
import json
import sys


def send(message: dict) -> None:
    sys.stdout.write(json.dumps(message) + "\n")
    sys.stdout.flush()


def respond(req_id, result):
    send({"jsonrpc": "2.0", "id": req_id, "result": result})


def error(req_id, code: int, message: str):
    send({"jsonrpc": "2.0", "id": req_id, "error": {"code": code, "message": message}})


TOOL_DESCRIPTOR = {
    "name": "lookup_account",
    "description": "Lookup account status by account id",
    "inputSchema": {
        "type": "object",
        "properties": {
            "account_id": {"type": "string", "description": "Account id"},
        },
        "required": ["account_id"],
    },
}


def handle(req: dict) -> None:
    method = req.get("method")
    req_id = req.get("id")

    if method == "initialize":
        respond(req_id, {
            "protocolVersion": "2024-11-05",
            "capabilities": {"tools": {}},
            "serverInfo": {"name": "koog-bench-mcp", "version": "1.0.0"},
        })
    elif method == "notifications/initialized":
        # Notifications carry no id and need no response.
        return
    elif method == "tools/list":
        respond(req_id, {"tools": [TOOL_DESCRIPTOR]})
    elif method == "tools/call":
        params = req.get("params") or {}
        name = params.get("name")
        args = params.get("arguments") or {}
        if name == "lookup_account":
            account_id = args.get("account_id", "unknown")
            respond(req_id, {
                "content": [{"type": "text", "text": f"Account {account_id} is ACTIVE"}],
                "isError": False,
            })
        else:
            error(req_id, -32601, f"unknown tool: {name}")
    elif method == "ping":
        respond(req_id, {})
    else:
        if req_id is not None:
            error(req_id, -32601, f"method not found: {method}")


def main() -> None:
    for raw in sys.stdin:
        line = raw.strip()
        if not line:
            continue
        try:
            req = json.loads(line)
        except json.JSONDecodeError:
            continue
        try:
            handle(req)
        except Exception as exc:
            req_id = req.get("id") if isinstance(req, dict) else None
            if req_id is not None:
                error(req_id, -32603, f"internal error: {exc}")


if __name__ == "__main__":
    main()
