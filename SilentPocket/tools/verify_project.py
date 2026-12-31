#!/usr/bin/env python3
"""Check source resources and app privacy declarations, optionally using a merged manifest."""

import argparse
from pathlib import Path
import re
import tomllib
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "app" / "src" / "main"
ANDROID = "{http://schemas.android.com/apk/res/android}"
TOOLS = "{http://schemas.android.com/tools}"


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def verify_manifest(path, merged=False):
    manifest = ET.parse(path).getroot()
    package = "com.silentpocket.app"
    permissions = {
        android("USE_BIOMETRIC"),
        android("USE_FINGERPRINT"),
        android("CAMERA"),
        android("POST_NOTIFICATIONS"),
        android("RECEIVE_BOOT_COMPLETED"),
        f"{package}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
    }
    declarations = {
        element.get(ANDROID + "name")
        for element in manifest
        if element.tag.startswith("uses-permission")
        and element.get(TOOLS + "node") != "remove"
    }
    require(declarations <= permissions, f"Unexpected app permissions: {declarations - permissions}")

    require(android("CAMERA") in declarations, "Scanner permission missing")
    camera = manifest.find(f"uses-feature[@{ANDROID}name='android.hardware.camera.any']")
    require(camera is not None and camera.get(ANDROID + "required") == "false", "Camera must be optional")

    app = manifest.find("application")
    require(app is not None, "Application declaration missing")
    require(app.get(ANDROID + "allowBackup") == "false", "App backup enabled")
    require(app.get(ANDROID + "usesCleartextTraffic") == "false", "Cleartext traffic enabled")
    require(app.get(ANDROID + "dataExtractionRules") == "@xml/data_extraction_rules", "Extraction rules missing")
    require(app.get(ANDROID + "fullBackupContent") == "@xml/backup_rules", "Backup rules missing")
    exported = [
        item for item in app if item.get(ANDROID + "exported") == "true"
        and item.get(TOOLS + "node") != "remove"
    ]
    require(len(exported) == 1, "Expected exactly one exported app component")
    launcher = exported[0]
    require(launcher.tag == "activity" and launcher.get(ANDROID + "name") in {
        ".MainActivity", f"{package}.MainActivity",
    }, "Unexpected exported entry point")
    if merged:
        require(not any(e.get(ANDROID + "name") == "androidx.profileinstaller.ProfileInstallReceiver" for e in app), "Profile receiver must be removed")
        for kind, suffix in (("service", ".vault.PdfService"), ("receiver", ".reminders.ReminderReceiver")):
            matches = [e for e in app.findall(kind) if e.get(ANDROID + "name") in (suffix, package + suffix)]
            require(len(matches) == 1 and matches[0].get(ANDROID + "exported") == "false",
                    f"Missing or exposed component: {suffix}")
            if kind == "service":
                require(matches[0].get(ANDROID + "isolatedProcess") == "true", "PDF process not isolated")
        require(manifest.get("package") == package, "Wrong merged application ID")
        require(manifest.find("uses-sdk").get(ANDROID + "minSdkVersion") == "33", "Wrong merged min SDK")
    print(f"Manifest {'merged' if merged else 'source'}: PASS")


def android(name):
    return "android.permission." + name


def verify_resources():
    res = MAIN / "res"
    files = sorted(res.rglob("*.xml"))
    for path in files:
        ET.parse(path)

    default_entries = ET.parse(res / "values" / "strings.xml").findall("string")
    default = {entry.get("name"): entry.text for entry in default_entries if entry.get("translatable") != "false"}
    polish = {
        entry.get("name"): entry.text
        for entry in ET.parse(res / "values-pl" / "strings.xml").findall("string")
    }
    require(default.keys() == polish.keys(), "Different English and Polish string keys")
    for name in default:
        placeholders = r"%\d+\$[ds]"
        require(sorted(re.findall(placeholders, default[name])) == sorted(re.findall(placeholders, polish[name])),
                f"Incompatible string placeholders: {name}")

    strings = default.keys() | {entry.get("name") for entry in default_entries}
    drawables = {path.stem for path in (res / "drawable").glob("*.xml")}
    app_code = "\n".join(path.read_text() for path in (MAIN / "java").rglob("*.kt"))
    for group, names in [("string", strings), ("drawable", drawables)]:
        referenced = set(re.findall(rf"\bR\.{group}\.(\w+)", app_code))
        require(referenced <= names, f"Missing {group} IDs: {referenced - names}")

    adaptive = ET.parse(res / "mipmap-anydpi" / "ic_launcher.xml")
    require(adaptive.find("monochrome") is not None, "Monochrome adaptive icon missing")
    extraction = ET.parse(res / "xml" / "data_extraction_rules.xml")
    backup = ET.parse(res / "xml" / "backup_rules.xml")
    domains = {"root", "file", "database", "sharedpref", "external", "device_root", "device_file",
               "device_database", "device_sharedpref"}
    for rules in [extraction.find("cloud-backup"), extraction.find("device-transfer"), backup.getroot()]:
        found = {rule.get("domain") for rule in rules.findall("exclude") if rule.get("path") == "."}
        require(found == domains, "A backup or transfer domain is not fully excluded")
    print(f"Resources: {len(files)} XML files, {len(default)} EN/PL pairs, adaptive icon and backup rules: PASS")


def verify_palette():
    code = (MAIN / "java" / "com" / "silentpocket" / "app" / "ui" / "Theme.kt").read_text()
    colors = {}
    for scheme in ("Light", "Dark", "Amoled"):
        block = re.search(rf"private val {scheme} = .*?\((.*?)\n\)", code, re.S).group(1)
        palette = colors["Dark"].copy() if scheme == "Amoled" else {}
        for role, rgb, black in re.findall(r"(\w+) = Color(?:\(0xFF([0-9A-F]{6})\)|(\.Black))", block):
            palette[role] = "000000" if black else rgb
        colors[scheme] = palette

    def luminance(rgb):
        srgb = [int(rgb[i:i + 2], 16) / 255 for i in (0, 2, 4)]
        linear = [(v / 12.92) if v <= .04045 else ((v + .055) / 1.055) ** 2.4 for v in srgb]
        return sum(weight * component for weight, component in zip((.2126, .7152, .0722), linear))

    pairs = [("primary", "onPrimary"), ("primaryContainer", "onPrimaryContainer"), ("surface", "onSurface"),
             ("background", "onBackground"), ("surfaceContainerLow", "onSurfaceVariant")]
    for scheme, palette in colors.items():
        for background, foreground in pairs:
            low, high = sorted((luminance(palette[background]), luminance(palette[foreground])))
            require((high + .05) / (low + .05) >= 4.5, f"Insufficient contrast: {scheme}, {foreground}")
    require(colors["Amoled"]["background"] == "000000", "AMOLED background is not pure black")
    print(f"Primary text contrast: {len(pairs) * len(colors)} theme pairs at 4.5:1 or above: PASS")


def verify_dependencies():
    path = ROOT / "gradle" / "libs.versions.toml"
    versions = tomllib.loads(path.read_text())
    modules = [artifact["module"] for artifact in versions["libraries"].values()]
    require(all(module == "org.robolectric:robolectric" or module.startswith(("androidx.", "org.jetbrains.kotlinx:", "junit:")) for module in modules),
            "An unexpected dependency group was added")
    require("androidx.room:room-runtime" in modules and "androidx.biometric:biometric" in modules,
            "Room or Biometric missing")
    print(f"Direct dependency definitions: {len(modules)} modules: PASS")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--merged", type=Path, help="AGP merged AndroidManifest.xml")
    arguments = parser.parse_args()
    verify_manifest(MAIN / "AndroidManifest.xml")
    verify_resources()
    verify_dependencies()
    verify_palette()
    if arguments.merged:
        verify_manifest(arguments.merged, merged=True)


if __name__ == "__main__":
    main()
