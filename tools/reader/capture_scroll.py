"""Record repeatable, credential-free Android reader swipe evidence on a synthetic PDF."""
from pathlib import Path
import json
import re
import statistics
import time

import capture_reader as rig


def frame_summary(raw):
    """Frame timing diagnostics, not a physical-device performance gate."""
    data = raw.decode(errors="replace")
    times = []
    for section in data.split("---PROFILEDATA---")[1::2]:
        lines = section.strip().splitlines()
        if not lines or "IntendedVsync" not in lines[0] or "FrameCompleted" not in lines[0]:
            continue
        header = lines[0].split(",")
        start, end = header.index("IntendedVsync"), header.index("FrameCompleted")
        for line in lines[1:]:
            try:
                row = line.split(",")
                left, right = int(row[start]), int(row[end])
                if row[0] == "0" and 0 < right - left < 1_000_000_000:
                    times.append((right - left) / 1_000_000)
            except (ValueError, IndexError):
                pass
    ordered = sorted(times)
    return {
        "frames": len(times),
        "median_ms": round(statistics.median(times), 2) if times else None,
        "p95_ms": round(ordered[round((len(ordered)-1)*.95)], 2) if times else None,
    }


def main():
    rig.FIXTURE = "Swiffle-Scroll-72-Pages-Long-Document-Reader-Test.pdf"
    rig.DEVICE_PDF = f"/sdcard/Download/{rig.FIXTURE}"
    rig.fixture_pdf(rig.OUT / rig.FIXTURE, count=72)
    rig.adb("shell", "mkdir", "-p", "/sdcard/Download")
    rig.adb("push", str(rig.OUT / rig.FIXTURE), rig.DEVICE_PDF)
    rig.adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d", f"file://{rig.DEVICE_PDF}")
    rig.adb("shell", "settings", "put", "system", "font_scale", "1.30")
    rig.adb("shell", "cmd", "uimode", "night", "no")
    try:
        rig.open_app()
        try:
            rig.tap("Open workspace", "Continue as guest", "Get started", retries=2)
        except RuntimeError:
            pass
        rig.open_fixture()
        rig.capture("01-reader-long-name-large-text", "~Go to page, current page")
        rig.adb("shell", "dumpsys", "gfxinfo", rig.PACKAGE, "reset")
        for _ in range(8):
            rig.adb("shell", "input", "swipe", "336", "1100", "336", "335", "190")
            time.sleep(.15)
        marker, _, xml = rig.find(("~Go to page, current page",), retries=5)
        values = [n.get("content-desc","") for n in rig.nodes(xml)]
        desc = next((x for x in values if "Go to page, current page" in x), "")
        match = re.search(r"current page (\d+)", desc)
        if not match or int(match.group(1)) <= 1:
            raise RuntimeError("The long fixture did not leave page 1 after repeated swipes.")
        raw = rig.adb("shell", "dumpsys", "gfxinfo", rig.PACKAGE, "framestats")
        (rig.OUT / "framestats.txt").write_bytes(raw)
        metrics = frame_summary(raw)
        metrics.update(page_after_swipes=int(match.group(1)), emulator_only=True)
        (rig.OUT / "scroll-summary.json").write_text(json.dumps(metrics, indent=2)+"\n")
        print(metrics, flush=True)
        rig.capture("02-reader-after-swipes", marker)
    finally:
        rig.adb("shell", "settings", "put", "system", "font_scale", "1.0")
        rig.adb("shell", "am", "force-stop", rig.PACKAGE)


if __name__ == "__main__":
    main()
