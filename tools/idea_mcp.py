#!/usr/bin/env python3
"""Minimal MCP-over-SSE client for the IDEA MCP server (stdlib only).

Usage:
  python idea_mcp.py list [--filter substr]
  python idea_mcp.py call <tool_name> [--args-file path] [--args '<json>']
  python idea_mcp.py --url http://127.0.0.1:64496/sse ...
"""
import json
import queue
import sys
import threading
import urllib.request
import urllib.error
import http.client

DEFAULT_URL = "http://127.0.0.1:64496/sse"


class SseMcp:
    def __init__(self, url):
        self.url = url
        self.events = queue.Queue()
        self.endpoint = None
        self.endpoint_ready = threading.Event()
        self.pending = {}
        self.pending_lock = threading.Lock()
        self.reader = threading.Thread(target=self._read_loop, daemon=True)
        self.reader.start()
        if not self.endpoint_ready.wait(10):
            raise RuntimeError("SSE endpoint not received within 10s")

    def _read_loop(self):
        try:
            req = urllib.request.Request(self.url, headers={"Accept": "text/event-stream"})
            resp = urllib.request.urlopen(req, timeout=600)
            event = None
            data_lines = []
            for raw in resp:
                line = raw.decode("utf-8", errors="replace").rstrip("\r\n")
                if line == "":
                    if data_lines:
                        data = "\n".join(data_lines)
                        self._handle_event(event, data)
                    event = None
                    data_lines = []
                    continue
                if line.startswith(":"):
                    continue
                if line.startswith("event:"):
                    event = line[6:].strip()
                elif line.startswith("data:"):
                    data_lines.append(line[5:].strip())
        except Exception as e:
            self.events.put({"type": "_error", "error": str(e)})
            self.endpoint_ready.set()

    def _handle_event(self, event, data):
        if event == "endpoint":
            self.endpoint = data
            self.endpoint_ready.set()
            return
        try:
            msg = json.loads(data)
        except Exception:
            self.events.put({"type": "_raw", "event": event, "data": data})
            return
        if isinstance(msg, dict) and "id" in msg and ("result" in msg or "error" in msg):
            with self.pending_lock:
                fut = self.pending.pop(msg["id"], None)
            if fut is not None:
                fut.put(msg)
            else:
                self.events.put(msg)
        else:
            self.events.put(msg)

    def _post(self, payload):
        base = self.url.rsplit("/sse", 1)[0]
        ep = self.endpoint
        if ep.startswith("http"):
            url = ep
        else:
            url = base + "/" + ep.lstrip("/")
        req = urllib.request.Request(
            url,
            data=json.dumps(payload).encode("utf-8"),
            headers={"Content-Type": "application/json", "Accept": "application/json, text/event-stream"},
            method="POST",
        )
        try:
            with urllib.request.urlopen(req, timeout=30) as r:
                body = r.read().decode("utf-8", errors="replace")
                return r.status, body
        except urllib.error.HTTPError as e:
            return e.code, e.read().decode("utf-8", errors="replace")

    def _next_id(self):
        return getattr(self, "_id", 0) + 1

    def request(self, method, params=None, timeout=300):
        with self.pending_lock:
            self._id = getattr(self, "_id", 0) + 1
            rid = self._id
            fut = queue.Queue()
            self.pending[rid] = fut
        payload = {"jsonrpc": "2.0", "id": rid, "method": method}
        if params is not None:
            payload["params"] = params
        status, body = self._post(payload)
        if status >= 400:
            raise RuntimeError(f"HTTP {status}: {body[:500]}")
        # some servers answer directly in POST body
        if body and body.strip().startswith("{"):
            try:
                msg = json.loads(body)
                if isinstance(msg, dict) and "id" in msg and ("result" in msg or "error" in msg):
                    with self.pending_lock:
                        self.pending.pop(rid, None)
                    return msg
            except Exception:
                pass
        try:
            msg = fut.get(timeout=timeout)
        except queue.Empty:
            raise RuntimeError(f"timeout waiting for {method}")
        return msg

    def notify(self, method, params=None):
        payload = {"jsonrpc": "2.0", "method": method}
        if params is not None:
            payload["params"] = params
        return self._post(payload)

    def initialize(self):
        msg = self.request(
            "initialize",
            {
                "protocolVersion": "2024-11-05",
                "capabilities": {},
                "clientInfo": {"name": "saoma-helper", "version": "0.1"},
            },
        )
        self.notify("notifications/initialized", {})
        return msg

    def list_tools(self):
        tools = []
        cursor = None
        while True:
            params = {}
            if cursor:
                params["cursor"] = cursor
            msg = self.request("tools/list", params)
            if "error" in msg:
                raise RuntimeError(f"tools/list error: {msg['error']}")
            result = msg.get("result", {})
            tools.extend(result.get("tools", []))
            cursor = result.get("nextCursor")
            if not cursor:
                break
        return tools

    def call_tool(self, name, arguments=None, timeout=300):
        return self.request("tools/call", {"name": name, "arguments": arguments or {}}, timeout=timeout)


def main():
    args = sys.argv[1:]
    url = DEFAULT_URL
    if "--url" in args:
        i = args.index("--url")
        url = args[i + 1]
        args = args[:i] + args[i + 2:]
    if not args:
        print(__doc__)
        return 2
    cmd = args[0]
    cli = SseMcp(url)
    init = cli.initialize()
    if "error" in init:
        print(json.dumps(init, ensure_ascii=False))
        return 1
    if cmd == "list":
        flt = None
        if "--filter" in args:
            flt = args[args.index("--filter") + 1]
        tools = cli.list_tools()
        for t in tools:
            if flt and flt.lower() not in t.get("name", "").lower() and flt.lower() not in t.get("description", "").lower():
                continue
            print(f"- {t.get('name')}: {(t.get('description') or '').strip().splitlines()[0][:160]}")
        print(f"TOTAL {len(tools)}")
        return 0
    if cmd == "call":
        if len(args) < 2:
            print("missing tool name")
            return 2
        name = args[1]
        arguments = {}
        if "--args-file" in args:
            p = args[args.index("--args-file") + 1]
            with open(p, "r", encoding="utf-8") as f:
                arguments = json.load(f)
        elif "--args" in args:
            arguments = json.loads(args[args.index("--args") + 1])
        if "--set" in args:
            i = args.index("--set")
            while i + 1 < len(args) and not args[i + 1].startswith("--"):
                kv = args[i + 1]
                if "=" not in kv:
                    raise SystemExit(f"bad --set item: {kv}")
                k, v = kv.split("=", 1)
                low = v.lower()
                if low in ("true", "false"):
                    arguments[k] = low == "true"
                elif v.lstrip("-").isdigit():
                    arguments[k] = int(v)
                else:
                    try:
                        arguments[k] = json.loads(v)
                    except Exception:
                        arguments[k] = v
                i += 1
        if "--project" in args:
            arguments.setdefault("projectPath", args[args.index("--project") + 1])
        msg = cli.call_tool(name, arguments, timeout=600)
        print(json.dumps(msg, ensure_ascii=False))
        return 0 if "error" not in msg else 1
    if cmd == "schema":
        name = args[1]
        tools = cli.list_tools()
        for t in tools:
            if t.get("name") == name:
                print(json.dumps(t, ensure_ascii=False, indent=2))
                return 0
        print("not found")
        return 1
    print("unknown command")
    return 2


if __name__ == "__main__":
    sys.exit(main())
