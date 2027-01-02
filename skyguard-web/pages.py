"""Package the site and same-origin, per-request Pages gateway. No environment files."""
import hashlib, json, re
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED

web = Path(__file__).resolve().parent
output = web.parent / "build" / "skyobs-pages.zip"
output.parent.mkdir(exist_ok=True)
assets = ("index.html","track.html","agent.mjs","liveries-205.mjs","track.mjs", "app.mjs", "storage-io.mjs", "ios-bridge.mjs", "style.css", "theme.js", "sw.js", "model.mjs", "sources.mjs","journal.mjs","stats.mjs","builder.mjs","normalize.mjs","personal-api.mjs","airport-zones.mjs","api-client.mjs","feed-settings.mjs","routes.mjs","ics.mjs","skyobs-backup.mjs","wallet-backup-flow.mjs","live-extras.mjs","favt.mjs","boarding-rules.mjs","baggage.mjs","i18n.mjs","i18n-texts.mjs","i18n-bcsm.mjs","i18n-de-es.mjs","bot-i18n.mjs","terms.mjs","wallet.mjs","trip-events.mjs","mrz.mjs","visa.mjs","visa-rules.json","pass-enrich.mjs","qr.mjs","pdf417.mjs","pass-code.mjs","barcode-scan.mjs","jsqr.js","zxing.js","country-info.mjs","airport-card.mjs","catalog.json","credits.txt","icon.svg", "manifest.webmanifest")
binary_assets = ('pdf.min.mjs', 'pdf.worker.min.mjs', 'ocr.mjs', 'ocr-worker.js', 'ocr-core.js', 'eng.traineddata.gz', 'rus.traineddata.gz', 'document-reader.mjs', "apple-touch-icon.png", "mulish_regular.ttf", "mulish_semibold.ttf", "mulish_bold.ttf", "source_serif_semibold.ttf")
assert (web / 'normalize.mjs').read_bytes() == (web.parent / 'backend/flight/normalize.mjs').read_bytes()
assert (web / 'visa-rules.json').read_bytes() == (web.parent / 'data/visa-rules.json').read_bytes()
assert '1.4.5' in (web / 'index.html').read_text('utf8')
# Pages Direct Upload accepts a single Worker module. Bundle only local pure source files.
def bundle(name):
    text = (web / name).read_text(encoding="utf8")
    text = re.sub(r"^import \{[^\n]+\} from '\./(?:normalize|airport-zones|personal-api|agent-api|favt|country-info|terms|bot-i18n)\.mjs'\s*$", "", text, flags=re.M)
    assert not re.search(r"^import ", text, re.M)
    return text.replace('export const ', 'const ').replace('export function ', 'function ').replace('export async function ', 'async function ')

worker = "\n".join(bundle(n) for n in ("normalize.mjs","airport-zones.mjs","personal-api.mjs","country-info.mjs","terms.mjs","bot-i18n.mjs","agent-api.mjs","favt.mjs","gateway.mjs"))
assert worker.count('export default') == 1
assert "siteVersion='1.4.5'" in worker
assert "personalVersion='0.7.5'" in worker
asset_ver = hashlib.sha256(b"".join((web / n).read_bytes() for n in ("style.css", "theme.js", "app.mjs", "wallet.mjs", "agent.mjs", "track.mjs"))).hexdigest()[:8]
with ZipFile(output, "w", ZIP_DEFLATED) as archive:
    archive.writestr("_worker.js",worker)
    archive.writestr("_routes.json",json.dumps({"version":1,"include":["/api/v1/*"],"exclude":[]}))
    for name in assets:
        data = (web / name).read_text(encoding="utf8")
        if name == "index.html":
            data = data.replace('<html lang="ru">', '<html lang="ru" data-mode="local">')
            assert 'data-mode="local"' in data
            data = data.replace("<footer>", "<footer>Рейсы хранятся только в этом браузере. ")
            assert "Рейсы хранятся" in data
            for ref in ('/style.css', '/theme.js', '/app.mjs'):
                data = data.replace(f'"{ref}"', f'"{ref}?v={asset_ver}"')
        elif name == "track.html":
            for ref in ('/style.css', '/theme.js', '/track.mjs'):
                data = data.replace(f'"{ref}"', f'"{ref}?v={asset_ver}"')
        elif name == "sw.js":
            data = re.sub(r"const CACHE = 'skyobs-shell-[^']+'", f"const CACHE = 'skyobs-shell-v1.4.5-{asset_ver}'", data, count=1)
        archive.writestr(name, data)
    for name in binary_assets:
        archive.write(web / name, name)
    archive.writestr("privacy.html", (web.parent / "docs/play/privacy.html").read_text(encoding="utf8"))
    archive.writestr("_headers", """/*
  Referrer-Policy: no-referrer
  X-Content-Type-Options: nosniff
  Content-Security-Policy: default-src 'self'; script-src 'self' 'wasm-unsafe-eval' https://telegram.org; worker-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: https://server.arcgisonline.com https://tile.openstreetmap.org https://airport-data.com https://cdn.planespotters.net https://t.planespotters.net https://thumb.wikimedia.org https://upload.wikimedia.org https://cdn.jsdelivr.net https://pics.avs.io; connect-src 'self' https://api.open-meteo.com https://air-quality-api.open-meteo.com https://services.swpc.noaa.gov https://api.oag.com https://data.skylinkapi.com https://api.rasp.yandex-net.ru https://opensky-network.org https://aerodatabox.p.rapidapi.com https://api.adsb.lol https://opendata.adsb.fi https://api.planespotters.net; frame-src https://yandex.st https://yastatic.net https://rasp.yandex.ru; object-src 'none'; base-uri 'none'; form-action 'self'
  Cache-Control: no-cache
""")
print(output)

# Portable BYOK site for users preferring a gateway on the same computer.
# Keep the file list explicit. Neither provider secrets nor bot configuration are included.
portable = output.with_name("SkyObs-Web-1.4.5-local.zip")
with ZipFile(output) as site, ZipFile(portable, "w", ZIP_DEFLATED) as archive:
    for name in assets + binary_assets:
        archive.writestr(name, site.read(name))
    for name in ("server.mjs", "gateway.mjs", "agent-api.mjs", "Start-SkyGuard.cmd", "Node.cmd", "setup.mjs"):
        archive.write(web / name, name)
    manual = (web / 'README.md').read_text('utf8').split('## Для разработки')[0]
    archive.writestr("README.md", manual.replace('../docs/WEB_PLAN.md','API.md'))
    info = (web.parent / 'docs/WEB_PLAN.md').read_text('utf8')
    api_doc = (
        "## Как подключить источник" + info.split("## Как подключить источник", 1)[1].split("## Что проверено", 1)[0]
        if "## Как подключить источник" in info and "## Что проверено" in info
        else info
    )
    archive.writestr("API.md", api_doc.replace('../skyguard-web/README.md','README.md'))
print(portable)
