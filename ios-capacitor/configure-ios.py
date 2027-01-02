"""Patch generated Capacitor iOS Xcode project for App Store / TestFlight cloud signing."""
import argparse
import json
import plistlib
import re
import shutil
import struct
import tempfile
from pathlib import Path


def verify_app_store_icon(icon_path: Path) -> None:
    data = icon_path.read_bytes()
    assert data[:8] == b"\x89PNG\r\n\x1a\n", f"Not a PNG: {icon_path}"
    w, h, bit_depth, color_type = struct.unpack(">IIBB", data[16:26])
    assert (w, h) == (1024, 1024), f"App Store icon must be 1024x1024, got {w}x{h}"
    assert bit_depth == 8 and color_type == 2, (
        f"App Store icon must be 8-bit opaque RGB (color_type=2), got bit_depth={bit_depth}, color_type={color_type}"
    )


def patch_icon(icon_src: Path, app_dir: Path) -> None:
    verify_app_store_icon(icon_src)
    iconset = app_dir / "Assets.xcassets" / "AppIcon.appiconset"
    iconset.mkdir(parents=True, exist_ok=True)
    for old in iconset.glob("*.png"):
        old.unlink()
    dst = iconset / "AppIcon-512@2x.png"
    shutil.copy2(icon_src, dst)
    contents = {
        "images": [
            {
                "filename": "AppIcon-512@2x.png",
                "idiom": "universal",
                "platform": "ios",
                "size": "1024x1024",
            }
        ],
        "info": {"author": "xcode", "version": 1},
    }
    (iconset / "Contents.json").write_text(json.dumps(contents, indent=2) + "\n", encoding="utf8")


IOS_BUNDLE_LOCALIZATIONS = ("en", "ru", "de", "es", "hr", "bs", "sr", "sr-Latn", "cnr-Latn", "cnr-Cyrl")

INFO_PLIST_STRINGS = {
    "en": (
        "SkyObs uses the camera locally on your iPhone to scan boarding pass barcodes and passport MRZ lines. Images are never uploaded.",
        "SkyObs reads screenshots or booking files you choose to attach to your trips locally on your iPhone.",
    ),
    "ru": (
        "SkyObs использует камеру локально на iPhone для сканирования штрихкодов посадочных талонов и строк MRZ. Изображения никуда не отправляются.",
        "SkyObs открывает выбранные вами скриншоты и файлы броней локально на iPhone для прикрепления к поездкам.",
    ),
    "de": (
        "SkyObs nutzt die Kamera lokal auf deinem iPhone zum Scannen von Bordkarten-Barcodes und Pass-MRZ-Zeilen. Bilder werden niemals hochgeladen.",
        "SkyObs liest ausgewählte Screenshots oder Buchungsdateien lokal auf deinem iPhone für deine Reisen.",
    ),
    "es": (
        "SkyObs usa la cámara de forma local en tu iPhone para escanear códigos de tarjetas de embarque y líneas MRZ. Las imágenes nunca se suben.",
        "SkyObs lee capturas o archivos de reserva que elijas adjuntar a tus viajes de forma local en tu iPhone.",
    ),
    "hr": (
        "SkyObs lokalno koristi kameru na vašem iPhoneu za skeniranje crtičnih kodova ukrcajnih propusnica i MRZ redaka. Slike se nikad ne šalju.",
        "SkyObs lokalno čita snimke zaslona ili datoteke rezervacija koje priložite putovanjima na svom iPhoneu.",
    ),
    "bs": (
        "SkyObs lokalno koristi kameru na vašem iPhoneu za skeniranje barkodova ukrcajnih propusnica i MRZ redova. Slike se nikad ne šalju.",
        "SkyObs lokalno čita snimke ekrana ili fajlove rezervacija koje priložite putovanjima na svom iPhoneu.",
    ),
    "sr": (
        "SkyObs локално користи камеру на вашем iPhone-у за скенирање бар-кодова карата за укрцавање и MRZ редова. Слике се никад не шаљу.",
        "SkyObs локално чита снимке екрана или фајлове резервација које приложите путовањима на свом iPhone-у.",
    ),
    "sr-Latn": (
        "SkyObs lokalno koristi kameru na vašem iPhone-u za skeniranje bar-kodova karata za ukrcavanje i MRZ redova. Slike se nikad ne šalju.",
        "SkyObs lokalno čita snimke ekrana ili fajlove rezervacija koje priložite putovanjima na svom iPhone-u.",
    ),
    "cnr-Latn": (
        "SkyObs lokalno koristi kameru na vašem iPhone-u za skeniranje bar-kodova karata za ukrcavanje i MRZ redova. Slike se nikad ne šalju.",
        "SkyObs lokalno čita snimke ekrana ili fajlove rezervacija koje priložite putovanjima na svom iPhone-u.",
    ),
    "cnr-Cyrl": (
        "SkyObs локално користи камеру на вашем iPhone-у за скенирање бар-кодова карата за укрцавање и MRZ редова. Слике се никад не шаљу.",
        "SkyObs локално чита снимке екрана или фајлове резервација које приложите путовањима на свом iPhone-у.",
    ),
}


def write_lproj_strings(out_dir: Path) -> None:
    if out_dir.exists():
        shutil.rmtree(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    for lang in IOS_BUNDLE_LOCALIZATIONS:
        cam, photo = INFO_PLIST_STRINGS[lang]
        lproj = out_dir / f"{lang}.lproj"
        lproj.mkdir(parents=True, exist_ok=True)
        escaped_cam = cam.replace('"', '\\"')
        escaped_photo = photo.replace('"', '\\"')
        content = (
            f'"NSCameraUsageDescription" = "{escaped_cam}";\n'
            f'"NSPhotoLibraryUsageDescription" = "{escaped_photo}";\n'
        )
        (lproj / "InfoPlist.strings").write_text(content, encoding="utf8")


def patch_info_plist(plist_path: Path, version: str, build_number: str) -> None:
    with plist_path.open("rb") as f:
        plist = plistlib.load(f)
    plist["CFBundleDisplayName"] = "SkyObs"
    plist["CFBundleDevelopmentRegion"] = "en"
    plist["CFBundleLocalizations"] = list(IOS_BUNDLE_LOCALIZATIONS)
    plist["CFBundleShortVersionString"] = version
    plist["CFBundleVersion"] = build_number
    plist["ITSAppUsesNonExemptEncryption"] = False
    plist["NSCameraUsageDescription"] = INFO_PLIST_STRINGS["en"][0]
    plist["NSPhotoLibraryUsageDescription"] = INFO_PLIST_STRINGS["en"][1]
    plist["UIStatusBarStyle"] = "UIStatusBarStyleLightContent"
    plist["UIViewControllerBasedStatusBarAppearance"] = True
    with plist_path.open("wb") as f:
        plistlib.dump(plist, f, sort_keys=True)


def patch_pbxproj(pbx_path: Path, team_id: str, bundle_id: str, version: str, build_number: str) -> None:
    text = pbx_path.read_text(encoding="utf8")
    text = re.sub(r"PRODUCT_BUNDLE_IDENTIFIER = [^;]+;", f"PRODUCT_BUNDLE_IDENTIFIER = {bundle_id};", text)
    text = re.sub(r"MARKETING_VERSION = [^;]+;", f"MARKETING_VERSION = {version};", text)
    text = re.sub(r"CURRENT_PROJECT_VERSION = [^;]+;", f"CURRENT_PROJECT_VERSION = {build_number};", text)
    text = re.sub(r"IPHONEOS_DEPLOYMENT_TARGET = [^;]+;", "IPHONEOS_DEPLOYMENT_TARGET = 15.0;", text)
    if re.search(r"DEVELOPMENT_TEAM = [^;]*;", text):
        text = re.sub(r"DEVELOPMENT_TEAM = [^;]*;", f"DEVELOPMENT_TEAM = {team_id};", text)
    else:
        text = re.sub(
            r"(PRODUCT_BUNDLE_IDENTIFIER = [^;]+;)",
            rf"\1\n\t\t\t\tDEVELOPMENT_TEAM = {team_id};",
            text,
        )
    if re.search(r"CODE_SIGN_STYLE = [^;]+;", text):
        text = re.sub(r"CODE_SIGN_STYLE = [^;]+;", "CODE_SIGN_STYLE = Automatic;", text)
    else:
        text = re.sub(
            r"(PRODUCT_BUNDLE_IDENTIFIER = [^;]+;)",
            r"\1\n\t\t\t\tCODE_SIGN_STYLE = Automatic;",
            text,
        )
    pbx_path.write_text(text, encoding="utf8")


def write_export_options(out_path: Path, team_id: str, upload: bool) -> None:
    opts = {
        "method": "app-store-connect",
        "destination": "upload" if upload else "export",
        "signingStyle": "automatic",
        "teamID": team_id,
        "stripSwiftSymbols": True,
        "uploadSymbols": True,
    }
    with out_path.open("wb") as f:
        plistlib.dump(opts, f, sort_keys=True)


def verify_and_stage_privacy_manifest(ios_cap_dir: Path, app_dir: Path) -> bool:
    src = ios_cap_dir / "PrivacyInfo.xcprivacy"
    if not src.exists():
        return False
    with src.open("rb") as f:
        manifest = plistlib.load(f)
    assert manifest.get("NSPrivacyTracking") is False, "PrivacyInfo.xcprivacy must declare NSPrivacyTracking=false"
    api_types = manifest.get("NSPrivacyAccessedAPITypes") or []
    declared = {entry.get("NSPrivacyAccessedAPIType") for entry in api_types if isinstance(entry, dict)}
    assert "NSPrivacyAccessedAPICategoryUserDefaults" in declared, "PrivacyInfo.xcprivacy missing UserDefaults reason"
    assert "NSPrivacyAccessedAPICategoryFileTimestamp" in declared, "PrivacyInfo.xcprivacy missing FileTimestamp reason"
    shutil.copy2(src, app_dir / "PrivacyInfo.xcprivacy")
    return True


def configure_ios(ios_cap_dir: Path, team_id: str, version: str, build_number: str, upload: bool) -> None:
    assert re.fullmatch(r"[A-Z0-9]{10}", team_id), "APPLE_TEAM_ID must be a 10-character alphanumeric Team ID"
    assert re.fullmatch(r"\d+\.\d+(\.\d+)?", version), f"Invalid marketing version: {version}"
    assert re.fullmatch(r"\d+", build_number), f"Invalid build number: {build_number}"

    app_dir = ios_cap_dir / "ios" / "App" / "App"
    plist_path = app_dir / "Info.plist"
    pbx_path = ios_cap_dir / "ios" / "App" / "App.xcodeproj" / "project.pbxproj"
    icon_src = ios_cap_dir / "icon-1024.png"

    assert plist_path.exists(), f"Missing {plist_path}"
    assert pbx_path.exists(), f"Missing {pbx_path}"
    assert icon_src.exists(), f"Missing {icon_src}"

    patch_icon(icon_src, app_dir)
    patch_info_plist(plist_path, version, build_number)
    write_lproj_strings(ios_cap_dir / "lproj")
    has_privacy = verify_and_stage_privacy_manifest(ios_cap_dir, app_dir)
    patch_pbxproj(pbx_path, team_id, "com.skyobs.flight", version, build_number)
    write_export_options(ios_cap_dir / "ExportOptions.plist", team_id, upload)
    print(f"Configured iOS Xcode project: com.skyobs.flight v{version} ({build_number}), upload={upload}, locales={len(IOS_BUNDLE_LOCALIZATIONS)}, privacy_manifest={has_privacy}")


def verify_lproj_and_assets(ios_cap_dir: Path) -> None:
    expected = sorted(IOS_BUNDLE_LOCALIZATIONS)
    assert len(expected) == 10, f"Expected 10 iOS permission locales, got {len(expected)}"
    cyrillic_locales = {"ru", "sr", "cnr-Cyrl"}
    with tempfile.TemporaryDirectory() as tmp:
        out_dir = Path(tmp) / "lproj"
        write_lproj_strings(out_dir)
        generated = sorted(p.parent.stem for p in out_dir.glob("*/InfoPlist.strings"))
        assert generated == expected, f"Mismatch in generated .lproj locales: {generated} != {expected}"
        for loc in expected:
            txt = (out_dir / f"{loc}.lproj" / "InfoPlist.strings").read_text(encoding="utf8")
            assert '"NSCameraUsageDescription" = "' in txt, f"Missing camera string in {loc}"
            assert '"NSPhotoLibraryUsageDescription" = "' in txt, f"Missing photo library string in {loc}"
            has_cyr = bool(re.search(r"[А-Яа-яЁё]", txt))
            if loc in cyrillic_locales:
                assert has_cyr, f"Expected Cyrillic permission text in {loc}"
            else:
                assert not has_cyr, f"Unexpected Cyrillic text in Latin locale {loc}"
        verify_app_store_icon(ios_cap_dir / "icon-1024.png")
        assert verify_and_stage_privacy_manifest(ios_cap_dir, Path(tmp)), "Missing or invalid PrivacyInfo.xcprivacy"
    print(f"iOS lproj & privacy assets OK: {len(expected)} locales ({', '.join(expected)})")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--ios-dir", default=str(Path(__file__).resolve().parent))
    parser.add_argument("--verify-lproj", action="store_true")
    parser.add_argument("--team-id")
    parser.add_argument("--version")
    parser.add_argument("--build")
    parser.add_argument("--upload", choices=("true", "false"), default="true")
    args = parser.parse_args()
    if args.verify_lproj:
        verify_lproj_and_assets(Path(args.ios_dir))
        return
    if not (args.team_id and args.version and args.build):
        parser.error("--team-id, --version, and --build are required unless --verify-lproj is set")
    configure_ios(Path(args.ios_dir), args.team_id.strip(), args.version.strip(), args.build.strip(), args.upload == "true")


if __name__ == "__main__":
    main()
