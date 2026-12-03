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


def open_fixture(record=False):
    tap("Open PDF", "Open document", "Browse storage")
    try:
        located = find((FIXTURE,), retries=1)
    except RuntimeError:
        try:
            tap("Show roots", "Show navigation drawer", "Open navigation drawer", retries=1)
        except RuntimeError:
            pass
        tap("Downloads", "Download", "~Downloads", retries=2)
        try:
            located = find((FIXTURE,), retries=2)
        except RuntimeError:
            tap("Show roots", "Show navigation drawer", "Open navigation drawer")
            tap("Internal storage", "~sdk_gphone", "~sdk_phone", "~Pixel")
            tap("Download")
            located = find((FIXTURE,))
    _, (x1,y1,x2,y2), _ = located
    recording = None
    try:
        if record:
            recording = subprocess.Popen(["adb", "shell", "screenrecord", "--bit-rate", "5500000",
                "--time-limit", "7", "/sdcard/swiffle-pdf-open.mp4"],
                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            time.sleep(0.7)
        adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
        find(("~Go to page, current page",))
        if recording and recording.wait(timeout=12) == 0:
            try:
                adb("pull", "/sdcard/swiffle-pdf-open.mp4", str(OUT / "swiffle-pdf-open.mp4"))
            except subprocess.SubprocessError:
                print("Opening recording could not be copied.", flush=True)
    finally:
        if recording and recording.poll() is None:
            recording.kill()


def capture_cold_launch():
    adb("shell", "am", "force-stop", PACKAGE)
    recording = subprocess.Popen(["adb", "shell", "screenrecord", "--bit-rate", "4000000",
                                  "--time-limit", "5", "/sdcard/swiffle-cold.mp4"],
                                 stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    try:
        time.sleep(0.7)
        open_app()
        if recording.wait(timeout=10) != 0:
            raise RuntimeError("Android screen recording failed")
    finally:
        if recording.poll() is None:
            recording.kill()
    adb("pull", "/sdcard/swiffle-cold.mp4", str(OUT / "swiffle-cold.mp4"))


def verify_bookmarks(prefix):
    tap("More Options")
    capture(prefix + "-overflow", "Bookmarks & Outline")
    tap("Bookmarks & Outline")
    capture(prefix + "-empty-bookmarks", "No bookmarks yet")
    tap("Pages")
    find(("~Page 1, current page",))
    tap("Bookmarks")
    find(("No bookmarks yet",))
    tap("Close Page navigator")
    # First visible bookmark cap in the fixed fixture/device geometry.
    adb("shell", "input", "tap", "674", "239")
    time.sleep(0.35)
    tap("Pages, show thumbnails")
    tap("Bookmarks")
    capture(prefix + "-saved-bookmark", "~Page 1, current page")
    tap("~Page 1, current page")
    find(("~Go to page, current page",))


def review(prefix):
    capture(prefix + "-dock", "~Go to page, current page")
    tap("Pages, show thumbnails")
    capture(prefix + "-pages", "Page navigator")
    find(("~Page 1, current page",))
    tap("Close Page navigator")
    tap("~Go to page, current page")
    capture(prefix + "-jump", "Page number")
    find(("Go",))
    tap("Close Go to page")
    tap("More Options")
    tap("Document details")
    capture(prefix + "-details", "Page dimensions")
    tap("Close Document details")



adb("shell", "cmd", "uimode", "night", "yes")
fixture_pdf(OUT / FIXTURE)
adb("shell", "mkdir", "-p", "/sdcard/Download")
adb("push", str(OUT / FIXTURE), DEVICE_PDF)
adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d", f"file://{DEVICE_PDF}")
adb("shell", "am", "start", "-W", "-a", "android.intent.action.VIEW_DOWNLOADS")
try:
    located = find((FIXTURE,), retries=2)
except RuntimeError:
    try:
        tap("Show roots", "Show navigation drawer", "Open navigation drawer", retries=2)
    except RuntimeError:
        adb("shell", "am", "start", "-W", "-n", "com.android.documentsui/.files.FilesActivity")
        tap("Show roots", "Show navigation drawer", "Open navigation drawer", retries=3)
    tap("Downloads", "Download", "~Downloads", retries=3)
    located = find((FIXTURE,), retries=5)
_, (x1,y1,x2,y2), _ = located
rec = subprocess.Popen(["adb","shell","screenrecord","--time-limit","9","/sdcard/swiffle-external-open.mp4"])
try:
    time.sleep(.6)
    adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))
    try:
        find(("~Go to page, current page",), retries=1)
    except RuntimeError:
        try:
            tap("Swiffle", "~Swiffle", retries=2)
        except RuntimeError:
            pass
        try:
            tap("Just once", retries=1)
        except RuntimeError:
            pass
    capture("external-open-reader", "~Go to page, current page")
    activities=adb("shell","dumpsys","activity","activities").decode(errors="replace")
    assert any("PdfViewerActivity" in line for line in activities.splitlines() if "ResumedActivity" in line), "External activity not resumed"
    print("Verified an external DocumentsUI PDF open reached PdfViewerActivity", flush=True)
finally:
    try:
        rec.wait(timeout=12)
        adb("pull","/sdcard/swiffle-external-open.mp4", str(OUT / "swiffle-external-open.mp4"))
    except (subprocess.SubprocessError,OSError):
        rec.kill()
