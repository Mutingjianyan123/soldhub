"""Validate the checked-in plugin JSON files without requiring the desktop host."""
import json
from pathlib import Path

root = Path(__file__).resolve().parents[1]
plugin = root / "plugin" / "plugins" / "jianlian"
marketplace = root / "plugin" / ".agents" / "plugins" / "marketplace.json"

manifest = json.loads((plugin / ".codex-plugin" / "plugin.json").read_text(encoding="utf-8-sig"))
mcp = json.loads((plugin / ".mcp.json").read_text(encoding="utf-8-sig"))
catalog = json.loads(marketplace.read_text(encoding="utf-8-sig"))

assert manifest["name"] == "jianlian"
assert manifest["version"]
assert set(mcp["mcpServers"]) == {"jianlian"}
assert mcp["mcpServers"]["jianlian"]["command"] == "./bin/Jianlian.exe"
assert catalog["plugins"][0]["name"] == "jianlian"
assert catalog["plugins"][0]["source"]["path"] == "./plugins/jianlian"
assert (plugin / "assets" / "card.html").is_file()
assert (plugin / "skills" / "connect-phone" / "SKILL.md").is_file()

print("PASS plugin and marketplace manifests")
