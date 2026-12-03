"""ADB-only native Swiffle audit. No account, provider keys or external documents."""
import json
import os
from pathlib import Path
import re
import struct
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PACKAGE = "com.swiffle.app"
FIXTURE = "Swiffle-audit.pdf"
DEVICE_PDF = f"/sdcard/Download/{FIXTURE}"
OUT = Path(sys.argv[1])
OUT.mkdir(exist_ok=True, parents=True)
MANIFEST = {"ref": os.environ.get("AUDIT_REVISION", "local"), "screens": {}}


def adb(*args, timeout=12):
    return subprocess.run(["adb", *args], check=True, capture_output=True, timeout=timeout).stdout


def save_manifest():
    (OUT / "manifest.json").write_text(json.dumps(MANIFEST, indent=2) + "\n")


def fixture_pdf(path):
    """Three pages with known visible strings and ASCII selectable text."""
    header = b"%PDF-1.4\n"
    objects = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Kids [4 0 R 6 0 R 8 0 R] /Count 3 >>",
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
    ]
    section = "Document overview", "Test table and definitions", "Source and follow-up"
    for i, title in enumerate(section, 1):
        evidence = "The source amount is 247139 units." if i == 3 else "See page three for the source amount."
        objects.append(
            f"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] "
            f"/Resources << /Font << /F1 3 0 R >> >> /Contents {3 + i * 2} 0 R >>".encode()
        )
        stream = (
            "0.10 0.13 0.18 rg 58 727 479 48 re f "
            "1 1 1 rg BT /F1 23 Tf 75 744 Td (Swiffle audit fixture) Tj ET "
            f"0.11 0.14 0.19 rg BT /F1 16 Tf 58 680 Td ({title}) Tj "
            f"/F1 11 Tf 0 -29 Td (Page {i} of 3 - Synthetic evidence only) Tj "
            f"0 -24 Td ({evidence}) Tj "
            "0 -24 Td (This mock report contains no personal data.) Tj ET "
            "0.80 0.83 0.88 RG 0.5 w 58 545 490 32 re S "
            "0.10 0.13 0.18 rg BT /F1 11 Tf 70 555 Td (Project status: ready for review) Tj ET\n"
        ).encode("ascii")
        objects.append(f"<< /Length {len(stream)} >>\nstream\n".encode() + stream + b"endstream")
    pdf = bytearray(header)
    offsets = []
    for i, obj in enumerate(objects, 1):
        offsets.append(len(pdf))
        pdf.extend(f"{i} 0 obj\n".encode() + obj + b"\nendobj\n")
    xref = len(pdf)
    pdf.extend(f"xref\n0 {len(objects)+1}\n0000000000 65535 f \n".encode())
    for offset in offsets:
        pdf.extend(f"{offset:010d} 00000 n \n".encode())
    pdf.extend(f"trailer\n<< /Size {len(objects)+1} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode())
    path.write_bytes(pdf)


def screen():
    adb("shell", "uiautomator", "dump", "/sdcard/swiffle-audit.xml", timeout=10)
    return adb("exec-out", "cat", "/sdcard/swiffle-audit.xml")


def nodes(xml):
    return [element.attrib for element in ET.fromstring(xml).iter("node")]


def match(target, attrs):
    values = [attrs.get(key, "").strip() for key in ("text", "content-desc", "resource-id")]
    if target.startswith("~"):
        return any(target[1:].casefold() in value.casefold() for value in values)
    return any(target.casefold() == value.casefold() for value in values)


def find(targets, retries=3):
    for _ in range(retries):
        try:
            xml = screen()
            for target in targets:
                for attrs in nodes(xml):
                    if attrs.get("enabled") == "false" or not match(target, attrs):
                        continue
                    bounds = [int(value) for value in re.findall(r"\d+", attrs.get("bounds", ""))]
                    if len(bounds) == 4 and bounds[0] < bounds[2] and bounds[1] < bounds[3]:
                        return target, bounds, xml
        except (ET.ParseError, subprocess.SubprocessError):
            continue
    raise RuntimeError(f"No visible evidence for {targets}")


def tap(*targets, retries=3):
    target, (x1, y1, x2, y2), _ = find(targets, retries)
    print(f"Tap {target}", flush=True)
    adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
    time.sleep(0.8)


def back():
    adb("shell", "input", "keyevent", "4")
    time.sleep(0.9)


def capture(name, *markers):
    time.sleep(0.7)
    marker, _, xml = find(markers)
    png = adb("exec-out", "screencap", "-p")
    if png[:8] != b"\x89PNG\r\n\x1a\n" or struct.unpack(">II", png[16:24]) != (720, 1440):
        raise RuntimeError("Not a 720x1440 portrait Android screen")
    (OUT / f"{name}.png").write_bytes(png)
    (OUT / f"{name}.xml").write_bytes(xml)
    MANIFEST["screens"][name] = {"status": "captured", "matched_marker": marker}
    print(f"Captured {name} ({marker})", flush=True)
    save_manifest()


def try_capture(name, action):
    try:
        action()
        return True
    except (RuntimeError, OSError, subprocess.SubprocessError) as exc:
        MANIFEST["screens"][name] = {"status": "unverified", "reason": str(exc)}
        print(f"Unavailable {name}: {exc}", flush=True)
        try:
            (OUT / f"{name}.diagnostic.xml").write_bytes(screen())
            (OUT / f"{name}.diagnostic.png").write_bytes(adb("exec-out", "screencap", "-p"))
        except (OSError, subprocess.SubprocessError):
            pass
        save_manifest()
        return False


def open_app():
    adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity")
    time.sleep(2)


def tools():
    try:
        tap("View all tools", "All tools", "Tools", "Convert", retries=1)
    except RuntimeError:
        tap("Open navigation drawer", "Account menu", retries=1)
        tap("Convert & PDF Tools", "Tools", "All tools", "Convert")
    capture("03-tools", "Swiffle Tools", "Convert & PDF Tools", "PDF to Markdown", "PDF to Excel", "All tools")
    back()


def settings():
    try:
        tap("Settings", retries=1)
    except RuntimeError:
        tap("Open navigation drawer", "Account menu", retries=1)
        tap("Settings")
    capture("04-settings", "Appearance", "Edit profile", "Intelligence & services", "Theme", "Preferences")
    def appearance():
        tap("Appearance", retries=1)
        capture("04a-appearance", "System Default", "Light", "Dark", "Appearance")
        back()
    try_capture("04a-appearance", appearance)
    back()


def open_fixture():
    tap("Open PDF", "Open document", "Browse storage")
    try:
        tap(FIXTURE, retries=1)
    except RuntimeError:
        try:
            tap("Show roots", "Show navigation drawer", "Open navigation drawer", retries=1)
        except RuntimeError:
            pass
        tap("Downloads", "Download", "~Downloads", retries=2)
        try:
            tap(FIXTURE, retries=2)
        except RuntimeError:
            # The Downloads provider can omit files pushed outside MediaStore. The
            # internal-storage provider lists the actual directory instead.
            tap("Show roots", "Show navigation drawer", "Open navigation drawer")
            tap("Internal storage", "~sdk_gphone", "~sdk_phone", "~Pixel")
            tap("Download")
            tap(FIXTURE)
    capture("05-reader", "Search Document", "Jump to page", "~Go to page, current page", "More Options")


def reader_details():
    tap("More Options")
    tap("Document Details")
    capture("08-reader-details", "Close Document details", "File metadata, page geometry & layout specs", "Document Title")
    back()


def reader_pages():
    try:
        tap("Thumbnails", "Pages, show thumbnails", "Pages", retries=1)
    except RuntimeError:
        tap("More Options")
        tap("Bookmarks & Outline")
    capture("06-reader-pages", "Page navigator", "Close Page navigator", "~Pages (3)", "Bookmarks (0)", "Page 3")
    back()


def reader_bookmarks():
    tap("More Options")
    tap("Bookmarks & Outline")
    capture("06a-reader-bookmarks", "~No bookmarks yet", "~Bookmarks (0)", "Close Page navigator")
    back()


def reader_jump():
    tap("Jump to page", "~Go to page, current page", "~Go to page")
    capture("07-reader-jump", "Jump to Page", "Go to page", "Close Go to page", "Jump")
    def invalid_jump():
        tap("Page number", retries=1)
        adb("shell", "input", "keyevent", "123")
        adb("shell", "input", "keyevent", "67")
        adb("shell", "input", "text", "999")
        tap("Go", retries=1)
        capture("07a-invalid-jump", "~Enter a page from")
    try_capture("07a-invalid-jump", invalid_jump)
    try:
        tap("Close Go to page", retries=1)
    except RuntimeError:
        back()
        try:
            find(("Jump to Page", "Go to page"), retries=1)
        except RuntimeError:
            pass
        else:
            back()


def reader_ask():
    tap("More Options")
    tap("Swiffle Intelligence (AI)", "Ask Swiffle", "Swiffle AI")
    capture("09-reader-ask", "How can I help you today?", "New Session", "Voice Dictation", "Send", "Ask Swiffle")


def ask_failure():
    # Real, deterministic offline UI state; never use credentials or send a network request.
    adb("shell", "cmd", "connectivity", "airplane-mode", "enable")
    adb("shell", "svc", "wifi", "disable")
    adb("shell", "svc", "data", "disable")
    tap("Summarize this document", "Summary", "~summarize", "~key points", retries=2)
    capture("10-reader-ask-offline", "~offline", "~connect to", "~network", "~download the")


open_app()
try_capture("01-welcome", lambda: capture("01-welcome", "Open workspace", "Continue as guest", "Get started"))
tap("Open workspace", "Continue as guest", "Get started")
try_capture("02-home", lambda: capture("02-home", "Workspace", "Open PDF", "Search documents"))
try_capture("03-tools", tools)
open_app()
try_capture("04-settings", settings)
open_app()
fixture_pdf(OUT / FIXTURE)
adb("shell", "mkdir", "-p", "/sdcard/Download")
adb("push", str(OUT / FIXTURE), DEVICE_PDF)
try:
    adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d", f"file://{DEVICE_PDF}")
except subprocess.SubprocessError:
    pass
reader = try_capture("05-reader", open_fixture)
if reader:
    def recover_reader():
        for _ in range(3):
            try:
                find(("More Options",), retries=1)
                return
            except RuntimeError:
                back()

    for key, capture_flow in [
        ("06-reader-pages", reader_pages),
        ("06a-reader-bookmarks", reader_bookmarks),
        ("07-reader-jump", reader_jump),
        ("08-reader-details", reader_details),
    ]:
        try_capture(key, capture_flow)
        recover_reader()
    if try_capture("09-reader-ask", reader_ask):
        try_capture("10-reader-ask-offline", ask_failure)
save_manifest()
if not all(MANIFEST["screens"].get(key, {}).get("status") == "captured"
           for key in ("01-welcome", "02-home", "05-reader")):
    sys.exit("Core native routes incomplete; inspect manifest and hierarchy")
