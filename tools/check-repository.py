"""Check the public tree using only Python's standard library; no hardware access."""
import hashlib
import json
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
from urllib.parse import unquote, urlsplit

ROOT = Path(__file__).resolve().parents[1]


def public_files():
    result = subprocess.run(
        ["git", "ls-files", "--cached", "--others", "--exclude-standard", "-z"],
        cwd=ROOT, check=True, stdout=subprocess.PIPE,
    )
    return sorted({ROOT / p.decode("utf-8") for p in result.stdout.split(b"\0") if p})


def check_hex(path):
    ended = False
    for number, line in enumerate(path.read_text("ascii").splitlines(), 1):
        if not line:
            continue
        if ended or not line.startswith(":"):
            raise ValueError(f"invalid HEX record at line {number}")
        data = bytes.fromhex(line[1:])
        if len(data) < 5 or len(data) != data[0] + 5 or sum(data) % 256:
            raise ValueError(f"invalid HEX checksum/length at line {number}")
        ended = data[3] == 1
    if not ended:
        raise ValueError("HEX has no end record")


def check():
    files = [p for p in public_files() if p.is_file()]
    errors, links, manifests, hexes, projects, csharp_projects = [], 0, 0, 0, 0, 0
    forbidden = {".jks", ".keystore", ".p12", ".pfx", ".pass", ".pem", ".key", ".axf", ".o", ".log"}
    secret = re.compile(r"gh[pousr]_[A-Za-z0-9_]{30,}|github_pat_[A-Za-z0-9_]{40,}|-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----")
    personal_path = re.compile(r"[A-Za-z]:[/\\]+Users[/\\]+(?!Public\b|Default\b)[^/\\\s\"<>]+", re.IGNORECASE)
    for path in files:
        rel = path.relative_to(ROOT)
        try:
            if path.suffix.lower() in forbidden or {"keil-out", "DebugConfig", ".git"}.intersection(rel.parts):
                raise ValueError("local secret/cache/intermediate must not be committed")
            if path.name.startswith(".env") and path.name != ".env.example":
                raise ValueError("local environment file must not be committed")
            if path.suffix.lower() not in {".apk", ".hex", ".exe"}:
                text = path.read_text("utf-8-sig")
                if secret.search(text):
                    raise ValueError("possible credential/private key")
                if personal_path.search(text):
                    raise ValueError("personal Windows user path must not be committed")
            if path.suffix.lower() == ".exe":
                if not str(rel).replace("\\", "/").startswith("desktop/release/") or path.read_bytes()[:2] != b"MZ":
                    raise ValueError("unexpected/non-PE executable in public source")
            if path.suffix == ".md" and not str(rel).replace("\\", "/").startswith(("docs/archive/", "archive/releases/", "archive/chassis-5.2/")):
                text = re.sub(r"```[\s\S]*?```", "", text)
                for target in re.findall(r"\[[^\]]*\]\(([^\s)]+)\)", text):
                    target = target.strip("<>")
                    parts = urlsplit(target)
                    if parts.scheme or target.startswith("#"):
                        continue
                    destination = (path.parent / unquote(parts.path)).resolve()
                    if not destination.is_relative_to(ROOT) or not destination.exists():
                        raise ValueError(f"broken/outside document link: {target}")
                    links += 1
            if path.name == "manifest.json" and "release" in str(rel).replace("\\", "/"):
                manifest = json.loads(path.read_text("utf-8-sig"))
                for item in manifest["files"]:
                    artifact = (path.parent / item["name"]).resolve()
                    if not artifact.is_relative_to(path.parent.resolve()):
                        raise ValueError("manifest artifact escapes release directory")
                    data = artifact.read_bytes()
                    if len(data) != item["bytes"] or hashlib.sha256(data).hexdigest().upper() != item["sha256"].upper():
                        raise ValueError(f"release hash/size mismatch: {item['name']}")
                manifests += 1
            if path.suffix == ".hex":
                check_hex(path)
                hexes += 1
            if path.suffix == ".uvprojx":
                xml = ET.parse(path)
                for element in xml.findall(".//FilePath"):
                    source = path.parent / element.text.replace("\\", "/")
                    if not source.is_file():
                        raise ValueError(f"Keil source missing: {element.text}")
                projects += 1
            if path.suffix == ".csproj":
                xml = ET.parse(path)
                ns = {"msb": "http://schemas.microsoft.com/developer/msbuild/2003"}
                for element in xml.findall(".//msb:Compile", ns):
                    source = path.parent / element.attrib["Include"].replace("\\", "/")
                    if not source.is_file():
                        raise ValueError(f"C# project source missing: {element.attrib['Include']}")
                csharp_projects += 1
        except (ValueError, OSError, UnicodeError, KeyError, ET.ParseError) as exc:
            errors.append(f"{rel}: {exc}")
    app = ET.parse(ROOT / "android/AndroidManifest.xml").getroot()
    ns = "{http://schemas.android.com/apk/res/android}"
    version = app.get(ns + "versionName")
    latest = json.loads((ROOT / "release" / version / "manifest.json").read_text("utf-8-sig"))
    if latest["versionCode"] != int(app.get(ns + "versionCode")) or latest["package"] != app.get("package"):
        errors.append("Android manifest does not match current release metadata")
    if latest.get("label") != app.find("application").get(ns + "label"):
        errors.append("Android application name does not match release metadata")
    if errors:
        for error in errors:
            print("ERROR:", error)
        return 1
    print(f"PASS: {len(files)} public files; {links} links; {projects} Keil projects; {csharp_projects} C# projects; {hexes} HEX files; {manifests} release manifests")
    return 0


if __name__ == "__main__":
    sys.exit(check())
