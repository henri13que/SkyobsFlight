"""Stage static offline-first skyguard-web assets into build/ios-web for Capacitor iOS."""
import ast
import json
import re
import shutil
import sys
from pathlib import Path

root = Path(__file__).resolve().parents[1]
web = root / "skyguard-web"
out = root / "build" / "ios-web"

sys.path.insert(0, str(web))
# Reuse the exact allowlist from skyguard-web/pages.py (single source of truth).
pages_text = (web / "pages.py").read_text(encoding="utf8")
assets_match = re.search(r"^assets\s*=\s*(\([^)]+\))", pages_text, re.M)
binary_match = re.search(r"^binary_assets\s*=\s*(\([^)]+\))", pages_text, re.M)
assert assets_match and binary_match, "Could not parse asset tuples from skyguard-web/pages.py"

text_assets = ast.literal_eval(assets_match.group(1))
binary_assets = ast.literal_eval(binary_match.group(1))
all_assets = set(text_assets) | set(binary_assets)

if out.exists():
    shutil.rmtree(out)
out.mkdir(parents=True, exist_ok=True)

forbidden = {"provider.mjs", "bot.mjs", "server.mjs", "gateway.mjs", "agent-api.mjs", ".env"}
assert not forbidden.intersection(all_assets), "Forbidden server/secret files in iOS bundle"
assert "ios-bridge.mjs" in all_assets, "Missing ios-bridge.mjs in iOS bundle"

for name in text_assets:
    data = (web / name).read_text(encoding="utf8")
    if name == "index.html":
        data = data.replace('<html lang="ru">', '<html lang="ru" data-mode="local" data-platform="ios">')
        data = data.replace('<small id="host">WEB</small>', '<small id="host">iOS</small>')
        data = data.replace('<a href="/privacy">', '<a href="https://skyobs.fly/privacy" target="_blank" rel="noopener noreferrer">')
        assert 'data-platform="ios"' in data
        assert '<small id="host">iOS</small>' in data
        assert 'https://skyobs.fly/privacy' in data
    assert "staging-skyobs-backend-" not in data
    assert not re.search(r"\b[0-9]{8,12}:[a-zA-Z0-9_-]{30,}\b", data)
    for imported in re.findall(r"from ['\"]\./([^'\"]+)['\"]", data):
        assert imported in all_assets, f"Missing ES import in iOS bundle: {name} -> {imported}"
    (out / name).write_text(data, encoding="utf8")

for name in binary_assets:
    shutil.copy2(web / name, out / name)

# Verify manifest is valid JSON
manifest = json.loads((out / "manifest.webmanifest").read_text(encoding="utf8"))
assert manifest["short_name"] == "SkyObs"
print(f"iOS Capacitor web bundle OK: {len(all_assets)} files -> {out}")
