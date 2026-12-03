"""UI smoke tests for bundled ML Kit OCR and the LiteRT-LM native encoder."""
from pathlib import Path
import sys
import time
from PIL import Image, ImageDraw, ImageFont

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "toolkit"))
from capture_conversion import OUT, adb, capture, find, install_fixture, open_app, pick_file, reveal, tap, try_capture


def verify_ocr():
    name = "Swiffle-ocr-fixture.pdf"
    image = Image.new("RGB", (1080, 1440), "white")
    draw = ImageDraw.Draw(image)
    font = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", 57)
    draw.multiline_text((82, 330), "ORCHARD INVOICE\nTOTAL AMOUNT 247139\nPAYMENT DUE FRIDAY", fill="black", font=font, spacing=24)
    image.save(OUT / name, format="PDF", resolution=150)
    install_fixture(name)
    open_app()
    tap("Open workspace", "Continue as guest", "Get started")
    tap("Tools", "~Workspace tools")
    tap("PDF to Markdown")
    tap("Choose PDF")
    pick_file(name)
    reveal("Convert 1 page")
    tap("Convert 1 page")
    reveal("Download Markdown")
    tap("Download Markdown")
    find(("~Saved to",), retries=12)
    for _ in range(15):
        files = adb("shell", "ls", "/sdcard/Download/Swiffle").decode().splitlines()
        for item in files:
            if item.startswith("Swiffle-ocr-fixture") and item.endswith(".md"):
                output = adb("shell", "cat", f"/sdcard/Download/Swiffle/{item}").decode().upper()
                assert "ORCHARD INVOICE" in output and "247139" in output, f"OCR output did not contain the expected visible text: {output[:300]}"
                (OUT / "ocr-output.md").write_text(output)
                capture("ocr-result", "~Saved to")
                return
        time.sleep(1)
    raise RuntimeError("Downloaded OCR Markdown was not found.")


def verify_litert():
    adb("shell", "am", "force-stop", "com.swiffle.app")
    open_app()
    tap("Open workspace", "Continue as guest", "Get started")
    tap("Settings")
    reveal("Advanced AI")
    tap("Advanced AI")
    reveal("Download model (157 MiB)")
    tap("Download model (157 MiB)")
    find(("Local encoder ready",), retries=45)
    capture("litert-encoder-ready", "Local encoder ready", "Verified on-device PDF retrieval")


if __name__ == "__main__":
    checks = {"ocr": verify_ocr, "litert": verify_litert}
    key = sys.argv[2]
    if not try_capture(key, checks[key]):
        sys.exit(f"{key} smoke test failed")
