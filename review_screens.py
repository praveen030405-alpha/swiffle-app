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
    wait_for(label, tap=True)

def wait_for(label, tap=False):
    deadline = time.monotonic() + 75
    labels = []
    while time.monotonic() < deadline:
        try:
            nodes = list(tree().iter("node"))
        except (ET.ParseError, subprocess.CalledProcessError):
            continue
        labels = [n.get("text") or n.get("content-desc") for n in nodes]
        for target in ("Close app", "Allow", "While using the app", "Got it", label):
            matches = [n for n in nodes if target in (n.get("text"), n.get("content-desc"))]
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
launch()
wait_for("Get started")
capture("welcome")
click("Get started")
capture("sign-in")
adb("shell", "am", "force-stop", pkg)
xml = '<map><boolean name="hasCompletedOnboarding_v9_statemachine" value="true" /><string name="app_theme_mode_v2_dark_void">system</string></map>'
subprocess.run(["adb", "shell", "run-as "+pkg+" sh -c 'mkdir -p shared_prefs; cat >shared_prefs/OrigamiPrefs.xml'"], input=xml.encode(), check=True)
launch()
click("Open navigation drawer")
click("Settings")
capture("settings-dark")
adb("shell", "cmd", "uimode", "night", "no")
time.sleep(3)
capture("settings-light")
