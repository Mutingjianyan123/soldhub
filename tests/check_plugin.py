"""Smoke test the installed desktop plugin without sending a chat or enabling sharing."""
import json
from pathlib import Path
import subprocess
import sys

market = Path(sys.argv[1]).resolve()
process = subprocess.Popen(
    ["codex.exe", "app-server"], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
    encoding="utf-8", stderr=subprocess.DEVNULL,
)

def send(message):
    process.stdin.write(json.dumps(message) + "\n")
    process.stdin.flush()

def call(number, method, **params):
    send(dict(id=number, method=method, params=params))
    for line in process.stdout:
        reply = json.loads(line)
        if reply.get("id") == number:
            if "error" in reply:
                raise RuntimeError(reply["error"])
            return reply["result"]
    raise RuntimeError("Desktop host disconnected")

try:
    call(1, "initialize", clientInfo=dict(name="jianlian_test", version="1.0.0"),
         capabilities=dict(experimentalApi=True))
    send(dict(method="initialized"))
    info = call(2, "plugin/read", pluginName="jianlian",
                marketplacePath=str(market / ".agents/plugins/marketplace.json"))["plugin"]
    assert info["summary"]["enabled"] and info["mcpServers"] == ["jianlian"]
    thread = call(3, "thread/start", ephemeral=True, cwd=str(Path.cwd()))["thread"]["id"]
    inventory = call(4, "mcpServerStatus/list", threadId=thread)["data"]
    server = next(s for s in inventory if s["pluginId"] == "jianlian@jianlian-local")
    assert server["runtimeStatus"] == "connected", server.get("toolsError")
    assert set(server["tools"]) == {"connect_phone", "phone_status", "pause_phone"}
    assert any(r["uri"] == "ui://jianlian/phone.html" for r in server["resources"])
    status = call(5, "mcpServer/tool/call", threadId=thread, server="jianlian",
                  tool="phone_status", arguments={})
    assert not status["isError"]
    assert set(status["structuredContent"]) == {"active","online","count","readOnly","crossNetwork"}
    print("PASS plugin, three tools, panel resource and status")
finally:
    process.stdin.close()
    try:
        process.wait(timeout=4)
    except subprocess.TimeoutExpired:
        process.terminate()
