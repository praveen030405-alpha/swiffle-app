"""ADB-only native Swiffle audit. No account, provider keys or external files."""
import json
import os
from pathlib import Path
import re
import struct
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from zipfile import ZipFile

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


WORKBOOK = "Swiffle-table.xlsx"


def sample_workbook(path):
    with ZipFile(path, 'w') as book:
        book.writestr('[Content_Types].xml',
            '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
            '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'
            '<Default Extension="xml" ContentType="application/xml"/>'
            '<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>'
            '<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>')
        book.writestr('_rels/.rels', '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
                      '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>')
        book.writestr('xl/workbook.xml', '<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" '
                      'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Inventory" sheetId="1" r:id="rId1"/></sheets></workbook>')
        book.writestr('xl/_rels/workbook.xml.rels', '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
                      '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>')
        book.writestr('xl/worksheets/sheet1.xml', '<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">'
                      '<sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>Item</t></is></c><c r="B1" t="inlineStr"><is><t>Quantity</t></is></c></row>'
                      '<row r="2"><c r="A2" t="inlineStr"><is><t>Notebook</t></is></c><c r="B2"><v>12</v></c></row></sheetData></worksheet>')


def install_fixture(filename):
    device_path = f"/sdcard/Download/{filename}"
    adb("shell", "mkdir", "-p", "/sdcard/Download")
    adb("push", str(OUT / filename), device_path)
    adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d", f"file://{device_path}")


def pick_file(filename):
    try:
        tap(filename, retries=1)
        return
    except RuntimeError:
        pass
    try:
        tap("Show roots", "Show navigation drawer", "Open navigation drawer", retries=1)
        tap("Downloads", "Download", "~Downloads", retries=2)
        tap(filename, retries=2)
    except RuntimeError:
        tap("Show roots", "Show navigation drawer", "Open navigation drawer")
        tap("Internal storage", "~sdk_gphone", "~sdk_phone", "~Pixel")
        tap("Download")
        tap(filename)


def reveal(*markers):
    for _ in range(7):
        try:
            return find(markers, retries=1)
        except RuntimeError:
            adb("shell", "input", "swipe", "360", "1125", "360", "420", "330")
    return find(markers, retries=1)


def return_toolkit():
    for _ in range(4):
        try:
            find(("Toolkit",), retries=1)
            return
        except RuntimeError:
            back()
    find(("Toolkit",))


def inspect_pdf():
    tap("PDF to Markdown")
    capture("02-pdf-markdown", "Choose PDF")
    tap("Choose PDF")
    pick_file(FIXTURE)
    find(("~Swiffle-audit.pdf",))
    reveal("Convert 3 pages")
    tap("Convert 3 pages")
    reveal("Download Markdown")
    capture("03-pdf-converted", "Download Markdown")
    return_toolkit()


def inspect_excel():
    tap("Excel to Markdown")
    capture("04-excel-markdown", "Choose Excel file")
    tap("Choose Excel file")
    pick_file(WORKBOOK)
    find(("~Swiffle-table.xlsx",))
    tap("Convert to Markdown")
    capture("05-excel-converted", "Save Markdown")
    reveal("~Notebook")
    capture("06-excel-table", "~Notebook", "Markdown preview")
    return_toolkit()


def inspect_image_and_camera():
    tap("Image to PDF")
    capture("07-image-to-pdf", "Choose images")
    tap("Scan with camera")
    try:
        tap("While using the app", retries=1)
    except RuntimeError:
        pass
    # The in-app scanner defaults to Auto. This fixture tests the separate manual path.
    tap("Auto", "~Auto capture on", retries=12)
    find(("Edges detected", "Point the camera at a page"), retries=12)
    capture("08-camera", "Capture page")
    tap("Capture page")
    find(("Edited page preview",), retries=10)
    capture("09a-check-scan", "Check your scan")
    tap("Crop")
    find(("Captured page",), retries=10)
    tap("Preview")
    find(("Edited page preview",), retries=10)
    tap("Retake")
    if not any("Review · 0" in n.get("text", "") or "Review 0 captured" in n.get("content-desc", "") for n in nodes(screen())):
        raise RuntimeError("A retaken page must not enter the batch.")
    capture("09b-retake-cleared", "Capture page")
    tap("Capture page")
    find(("Edited page preview",), retries=10)
    tap("Filters")
    tap("Auto color")
    capture("09c-filter-preview", "Edited page preview")
    tap("Size")
    tap("Compact")
    capture("09d-compact-preview", "Edited page preview")
    tap("Add page")
    capture("09-camera-captured", "Review · 1", "~Review 1 captured")
    tap("~Review")
    capture("10-image-review", "Review pages", "Save as PDF")
    find(("Save as PDF",))
    pid_before = adb("shell", "pidof", PACKAGE).strip()
    adb("shell", "am", "force-stop", PACKAGE)
    open_app()
    tap("Tools", "~Workspace tools")
    tap("Image to PDF")
    capture("10a-scan-draft-restored", "~Resume draft")
    tap("~Resume draft")
    find(("Save as PDF", "1 page"))
    pid_after = adb("shell", "pidof", PACKAGE).strip()
    assert pid_before and pid_after and pid_before != pid_after, "Scan draft check must restart the process"
    tap("Page 1")
    tap("Retake this page")
    find(("Retake page",), retries=10)
    back()
    find(("1 page",), retries=8)
    tap("Page 1")
    tap("Retake this page")
    find(("Capture page",), retries=12)
    tap("Capture page")
    find(("Edited page preview",), retries=10)
    capture("10b-review-replacement", "Check the replacement")
    tap("Replace")
    # Replacement is an in-place draft edit, not a new page.
    capture("10c-replaced-in-place", "1 page")
    tap("Save as PDF")
    reveal("Create PDF")
    capture("11-image-pdf-options", "Create PDF")
    tap("Create PDF")
    capture("12-image-pdf-created", "PDF created")
    tap("Rename PDF")
    tap("File name")
    # Keep the existing stem; Android emulators use different cursor and Select All
    # behavior. Assert the exact new filename from the editor rather than guessing it.
    adb("shell", "input", "text", "Swiffle_Recovery_Test")
    _, _, editor = find(("~Swiffle_Recovery_Test",))
    names = [n.get("text", "") for n in nodes(editor)
             if n.get("class") == "android.widget.EditText"
             and "Swiffle_Recovery_Test" in n.get("text", "")]
    if len(names) != 1:
        raise RuntimeError("Could not verify the new name in the Android filename editor.")
    expected_filename = names[0] + ".pdf"
    tap("Rename")
    capture("13-image-pdf-renamed", expected_filename)
    tap("Ask about PDF")
    capture("14-ask-completed-pdf", "New Session")
    return_toolkit()


def inspect_light_camera():
    adb("shell", "cmd", "uimode", "night", "no")
    adb("shell", "am", "force-stop", PACKAGE)
    open_app()
    tap("Tools", "~Workspace tools")
    tap("Image to PDF")
    capture("15-light-image-to-pdf", "Choose images")
    tap("Scan with camera")
    # The in-app scanner defaults to Auto. This fixture tests the separate manual path.
    tap("Auto", "~Auto capture on", retries=12)
    find(("Edges detected", "Point the camera at a page"), retries=12)
    capture("16-light-camera", "Capture page")
    tap("Capture page")
    find(("Edited page preview",), retries=10)
    capture("17-light-check-scan", "Check your scan")
    tap("Add page")
    tap("~Review")
    capture("18-light-image-review", "Review pages", "Save as PDF")
    tap("Page 1")
    capture("19-light-page-inspector", "Crop")
    tap("Crop")
    capture("20-light-crop", "Crop document")
    tap("Apply")
    find(("Save as PDF",), retries=8)
    tap("Save as PDF")
    reveal("Create PDF")
    capture("21-light-image-pdf-options", "Create PDF")


adb("shell", "cmd", "uimode", "night", "yes")
open_app()
tap("Open workspace", "Continue as guest", "Get started")
tap("Tools", "~Workspace tools")
capture("01-toolkit", "Toolkit")
fixture_pdf(OUT / FIXTURE)
sample_workbook(OUT / WORKBOOK)
install_fixture(FIXTURE)
install_fixture(WORKBOOK)
for name, flow in [('pdf-flow', inspect_pdf), ('excel-flow', inspect_excel), ('image-camera-flow', inspect_image_and_camera)]:
    if not try_capture(name, flow):
        return_toolkit()
    else:
        MANIFEST['screens'][name] = {"status": "passed"}
        save_manifest()
if any(MANIFEST['screens'].get(name,{}).get('status') != 'passed' for name in ('pdf-flow', 'excel-flow', 'image-camera-flow')):
    sys.exit("One or more native converter checks did not pass.")

if not try_capture("light-camera-flow", inspect_light_camera):
    sys.exit("Light theme scan review, crop or export options did not pass.")
MANIFEST["screens"]["light-camera-flow"] = {"status": "passed"}
save_manifest()
