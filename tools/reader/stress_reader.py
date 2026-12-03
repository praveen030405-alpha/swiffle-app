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
FIXTURE = "Swiffle-reliability.pdf"
DEVICE_PDF = f"/sdcard/Download/{FIXTURE}"
OUT = Path(sys.argv[1])
OUT.mkdir(exist_ok=True, parents=True)
MANIFEST = {"ref": os.environ.get("AUDIT_REVISION", "local"), "screens": {}}


def adb(*args, timeout=12):
    return subprocess.run(["adb", *args], check=True, capture_output=True, timeout=timeout).stdout


def save_manifest():
    (OUT / "manifest.json").write_text(json.dumps(MANIFEST, indent=2) + "\n")


def fixture_pdf(path):
    count=72
    kids=" ".join(f"{4+i*2} 0 R" for i in range(count))
    objects=[b"<< /Type /Catalog /Pages 2 0 R >>",
             f"<< /Type /Pages /Kids [{kids}] /Count {count} >>".encode(),
             b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>"]
    for i in range(count):
        w,h=((595,842),(842,595),(612,792),(500,950))[i % 4]
        objects.append(f"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 {w} {h}] /Resources << /Font << /F1 3 0 R >> >> /Contents {5+i*2} 0 R >>".encode())
        stream=(f"0.15 0.18 0.2 rg 40 {h-105} {w-80} 42 re f "
                f"1 1 1 rg BT /F1 20 Tf 56 {h-90} Td (Reader reliability page {i+1}) Tj ET "
                f"0 0 0 rg BT /F1 13 Tf 56 {h-144} Td (Fine text is used for inspection.) Tj ET "
                + "".join(f".08 .17 .25 rg 56 {h-190-n*15} {max(20,w-112)-n*2} 1 re f " for n in range(20))
                ).encode()
        objects.append(f"<< /Length {len(stream)} >>\nstream\n".encode()+stream+b"\nendstream")
    buf=bytearray(b"%PDF-1.4\n")
    offsets=[0]
    for i,obj in enumerate(objects,1):
        offsets.append(len(buf));buf.extend(f"{i} 0 obj\n".encode()+obj+b"\nendobj\n")
    xref=len(buf)
    buf.extend(f"xref\n0 {len(offsets)}\n0000000000 65535 f \n".encode())
    for off in offsets[1:]:buf.extend(f"{off:010d} 00000 n \n".encode())
    buf.extend(f"trailer\n<< /Size {len(offsets)} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode())
    path.write_bytes(buf)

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



def wait_orientation(landscape):
    for _ in range(18):
        png = adb("exec-out", "screencap", "-p")
        w,h = struct.unpack(">II", png[16:24])
        if (w > h) == landscape:
            return w,h
        time.sleep(.45)
    raise RuntimeError("Device did not rotate")


def exercise(name, rotate, landscape):
    adb("shell","settings","put","system","user_rotation",str(rotate))
    w,h=wait_orientation(landscape)
    # Real double-taps and pans in the existing reader surface, not direct state injection.
    x,y=round(w*.49),round(h*.42)
    for _ in range(4):
        adb("shell",f"input tap {x} {y}; input tap {x} {y}")
        adb("shell","input","swipe",str(round(w*.62)),str(round(h*.64)),
            str(round(w*.43)),str(round(h*.39)),"210")
        adb("shell",f"input tap {x} {y}; input tap {x} {y}")
        time.sleep(.28)
    try:
        find(("More Options", "~Go to page, current page"), retries=1)
    except RuntimeError:
        adb("shell", "input", "tap", str(round(w*.52)), str(round(h*.58)))
        find(("More Options", "~Go to page, current page"), retries=3)
    png=adb("exec-out","screencap","-p")
    (OUT / f"{name}.png").write_bytes(png)
    sh=adb("shell","dumpsys","activity","activities").decode(errors="replace")
    assert any(PACKAGE in ln for ln in sh.splitlines() if "ResumedActivity" in ln), "Swiffle left the foreground"
    assert "FATAL EXCEPTION" not in adb("logcat","-d","-s","AndroidRuntime").decode(errors="replace")
    MANIFEST["screens"][name]={"status":"passed","resolution":[w,h]}
    save_manifest()


adb("shell","cmd","uimode","night","yes")
open_app()
tap("Open workspace","Continue as guest","Get started")
fixture_pdf(OUT / FIXTURE)
adb("shell","mkdir","-p","/sdcard/Download")
adb("push",str(OUT/FIXTURE),DEVICE_PDF)
adb("shell","am","broadcast","-a","android.intent.action.MEDIA_SCANNER_SCAN_FILE","-d",f"file://{DEVICE_PDF}")
open_fixture()
pid=adb("shell","pidof",PACKAGE).strip()
assert pid
exercise("portrait-zoom-pan",0,False)
exercise("landscape-zoom-pan",1,True)
exercise("return-to-portrait",0,False)
assert adb("shell","pidof",PACKAGE).strip() == pid, "Reader process restarted during the exercise"
(OUT/"memory-after.txt").write_bytes(adb("shell","dumpsys","meminfo",PACKAGE))
print("72-page mixed-size reader remained in the same process after both orientations and repeated zoom/pan.")
