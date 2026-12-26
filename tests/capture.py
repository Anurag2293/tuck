import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

serial = sys.argv[1]
assert re.fullmatch("emulator-[0-9]+", serial)
package = "dev.anurag.tuck.test"

def shell(*args):
    return subprocess.check_output(["adb", "-s", serial, "shell", *args], text=True)

def launch():
    print(shell("am", "start", "-W", "-n", package + "/dev.anurag.tuck.MainActivity"))
    time.sleep(0.7)

def find(label):
    shell("uiautomator", "dump", "/sdcard/tuck-ui.xml")
    root = ET.fromstring(shell("cat", "/sdcard/tuck-ui.xml"))
    for node in root.iter("node"):
        if label.casefold() in node.get("text", "").casefold():
            return node
    raise AssertionError(label)

def tap(label):
    node = find(label)
    x, y, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
    shell("input", "tap", str((x+right)//2), str((y+bottom)//2))
    time.sleep(0.5)

shell("pm", "clear", package)
launch()
shell("input", "text", "Saturday%sride")
find("Draft saved")
shell("am", "force-stop", package)
launch()
assert find("Saturday ride").get("focused") == "true"
tap("Tuck away")
find("Saved on device")
assert "mInputShown=true" in shell("dumpsys", "input_method")
tap("Notes")
tap("Saturday ride")
find("Saturday ride")
tap("Close")
tap("Notion")
assert find("Internal connection token").get("password") == "true"
shell("am", "force-stop", package)
print("PASS capture, restart, local save, keyboard, history, connection dialog")
