import pathlib
import re
import subprocess
import time
import xml.etree.ElementTree as ET

out = pathlib.Path("review")
out.mkdir(exist_ok=True)
pkg = "com.swiffle.app"

def adb(*args):
    return subprocess.check_output(["adb", *args])

def launch():
    adb("shell", "am", "start", "-n", pkg+"/.MainActivity")
    time.sleep(7)

def tree():
    adb("shell", "uiautomator", "dump", "/sdcard/swiffle-ui.xml")
    return ET.fromstring(adb("exec-out", "cat", "/sdcard/swiffle-ui.xml"))

def click(label):
    print("Tap",label,flush=True)
    wait_for(label, tap=True)

def wait_for(label, tap=False):
    deadline = time.monotonic() + 75
    labels = []
    while time.monotonic() < deadline:
        try:
            nodes = list(tree().iter("node"))
        except (ET.ParseError, subprocess.CalledProcessError):
            time.sleep(2)
            continue
        labels = [n.get("text") or n.get("content-desc") for n in nodes]
        for target in ("Close app", "Allow", "While using the app", "Got it", label):
            matches = [n for n in nodes if target.casefold() in ((n.get("text") or "").casefold(), (n.get("content-desc") or "").casefold())]
            if not matches:
                continue
            if tap or target != label:
                x, y, r, b = map(int, re.findall(r"\d+", matches[0].get("bounds")))
                adb("shell", "input", "tap", str((x+r)//2), str((y+b)//2))
                time.sleep(1.5)
            if target == label:
                return
            if target == "Close app":
                launch()
            break
        time.sleep(1)
    capture("diagnostic")
    print(adb("logcat","-b","crash","-d").decode()[-8000:])
    raise RuntimeError(f"Missing {label}. Visible labels: {labels}")

def capture(name):
    (out/(name+".png")).write_bytes(adb("exec-out", "screencap", "-p"))

adb("shell","wm","size","720x1440")
adb("shell","wm","density","320")
adb("shell","input","keyevent","82")
adb("shell","wm","dismiss-keyguard")
adb("install", "-g", "-r", "app/build/outputs/apk/debug/app-debug.apk")
adb("shell", "cmd", "uimode", "night", "yes")
import json
root = ET.Element("map")
ET.SubElement(root, "boolean", name="hasCompletedOnboarding_v9_statemachine", value="true")
ET.SubElement(root, "string", name="swiffle_ai_chat_history_v1").text = json.dumps([dict(id="test", title="Revision sheet", updatedAtMs=1, messages=[
    dict(id="user", isUser=True, text="Revision sheet"), dict(id="assistant", isUser=False, text="# Cash flow\n\n| Activity | Example |\n| --- | --- |\n| Operating | Cash receipts |")
])])
subprocess.run(["adb","shell","run-as "+pkg+" sh -c 'mkdir -p shared_prefs; cat >shared_prefs/OrigamiPrefs.xml'"],input=ET.tostring(root),check=True)
def open_chat():
    launch()
    for label in ["Open navigation drawer","Swiffle AI Chat","Chat options","Chat History","Revision sheet"]:
        click(label)

open_chat()
click("Export as PDF")
click("Save")
wait_for("Open PDF")
capture("saved-reply")
files = adb("shell","find","/sdcard/Download","-name","*.pdf").decode().splitlines()
assert files, "Missing downloaded PDF"
adb("pull",files[0],"review/export.pdf")

adb("shell","am","force-stop",pkg)
open_chat()
click("Open PDF")
time.sleep(3)
capture("reopened-pdf")
activity = adb("shell","dumpsys","activity","top").decode()
focus = adb("shell","dumpsys","window","windows").decode()
print("Active windows:", [line for line in focus.splitlines() if "CurrentFocus" in line or "FocusedApp" in line])
print("Activities:", [line for line in activity.splitlines() if "ACTIVITY " in line])
print("Crash log:", adb("logcat","-b","crash","-d").decode()[-2500:])
assert "PdfViewerActivity" in activity or any("PdfViewerActivity" in line for line in focus.splitlines() if "CurrentFocus" in line)
