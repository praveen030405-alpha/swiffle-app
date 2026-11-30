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
    for _ in range(4):
        for n in tree().iter("node"):
            if label in (n.get("text"), n.get("content-desc")):
                x, y, r, b = map(int, re.findall(r"\d+", n.get("bounds")))
                adb("shell", "input", "tap", str((x+r)//2), str((y+b)//2))
                time.sleep(1)
                return
        time.sleep(1)
    raise RuntimeError("Missing "+label)

def capture(name):
    (out/(name+".png")).write_bytes(adb("exec-out", "screencap", "-p"))

adb("install", "-r", "app/build/outputs/apk/debug/app-debug.apk")
adb("shell", "cmd", "uimode", "night", "yes")
launch()
capture("welcome")
click("Get started")
capture("sign-in")
adb("shell", "am", "force-stop", pkg)
xml = '<map><boolean name="hasCompletedOnboarding_v9_statemachine" value="true" /></map>'
subprocess.run(["adb", "shell", "run-as "+pkg+" sh -c 'mkdir -p shared_prefs; cat >shared_prefs/OrigamiPrefs.xml'"], input=xml.encode(), check=True)
launch()
click("Open navigation drawer")
click("Settings")
capture("settings-dark")
adb("shell", "cmd", "uimode", "night", "no")
time.sleep(3)
capture("settings-light")
