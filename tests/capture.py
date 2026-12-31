import json
import os
import re
import subprocess
import sys
import time

serial = sys.argv[1]
assert re.fullmatch("emulator-[0-9]+", serial)
shots = sys.argv[2] if len(sys.argv) > 2 else None
package = "dev.anurag.tuck.test"

def shell(*args):
    return subprocess.check_output(["adb", "-s", serial, "shell", *args], text=True, timeout=15)

def shot(name):
    if shots:
        time.sleep(0.5)
        with open(os.path.join(shots, name + ".png"), "wb") as f:
            f.write(subprocess.check_output(["adb", "-s", serial, "exec-out", "screencap", "-p"]))

def launch():
    shell("am", "start", "-W", "-n", package + "/dev.anurag.tuck.MainActivity")

def nodes():
    out = shell("dumpsys", "activity", "provider", package + "/dev.anurag.tuck.Probe")
    line = next((l.strip() for l in out.splitlines() if l.strip().startswith("TREE")), None)
    return json.loads(line[4:]) if line else []

def web(*args):
    out = shell("dumpsys", "activity", "provider", package + "/dev.anurag.tuck.Probe", *args)
    return json.loads(next(l.strip()[4:] for l in out.splitlines() if l.strip().startswith("TREE")))

def until(want):
    for _ in range(40):
        if web("look")[0] == want:
            return
        time.sleep(0.15)
    raise AssertionError((web("look"), want))

def match(label):
    want = label.casefold()
    for exact in (True, False):
        for node in nodes():
            for key in ("name", "text"):
                have = node[key].replace("\u2060", "").casefold()
                if have == want if exact else want in have:
                    return node
    return None

def wait(label, present):
    for _ in range(30):
        node = match(label)
        if (node is not None) == present:
            return node
        time.sleep(0.1)
    shot("failed")
    raise AssertionError(("missing: " if present else "still there: ") + label)

def find(label):
    return wait(label, True)

def gone(label):
    wait(label, False)

def box(node):
    return node["box"]

def still(label):
    last = None
    for _ in range(20):
        now = box(find(label))
        if now == last:
            break
        last = now
        time.sleep(0.12)
    return now

def tap(label):
    x, y, right, bottom = still(label)
    shell("input", "tap", str((x+right)//2), str((y+bottom)//2))
    time.sleep(0.7 if label == "More" else 0.35)

def hold(label):
    x, y, right, bottom = still(label)
    at = [str((x+right)//2), str((y+bottom)//2)]
    shell("input", "swipe", *at, *at, "700")
    time.sleep(0.3)

def text(value):
    shell("input", "text", value.replace(" ", "%s"))

def key(*codes):
    shell("input", "keyevent", *codes)

def back():
    key("KEYCODE_BACK")
    time.sleep(0.35)

def keyboard(up):
    for _ in range(25):
        if ("mInputShown=true" in shell("dumpsys", "input_method")) == up:
            return
        time.sleep(0.12)
    raise AssertionError("keyboard should be " + ("up" if up else "down"))

shell("pm", "clear", package)
launch()
text("Saturday ride")
find("Saturday ride")
time.sleep(0.3)
shell("am", "force-stop", package)
launch()
assert find("Saturday ride")["focused"]
keyboard(True)
shot("1-write")
tap("Tuck")
find("Tucked")
keyboard(True)
print("PASS draft survives force-stop, tuck, keyboard stays")

tap("Formatting")
for size in (4, 3, 2, 1):
    tap("Heading %d" % size)
text("Packing")
key("KEYCODE_ENTER")
tap("Checklist")
text("Boots")
key("KEYCODE_ENTER")
text("Cash for the ")
tap("Bold")
text("bus")
tap("Bold")
shot("2-format")
tap("Close formatting")
tap("Undo")
gone("bus")
tap("Redo")
find("bus")
print("PASS formatting, undo, redo")

x, y, right, bottom = still("Packing")
shell("input", "swipe", str((x+right)//2), str(y+60), str((x+right)//2), str(y+900), "260")
find("Tucked")
tap("All notes")
find("0 of 2 done")
shot("3-notes")
tap("Saturday ride")
find("Edited today")
keyboard(False)
tap("Saturday ride")
key("KEYCODE_MOVE_END")
text(" with Mina")
find("Edited just now")
back()
back()
find("Saturday ride with Mina")
print("PASS swipe to tuck, editing an old note")

tap("Packing")
x, y, right, bottom = still("Packing")
density = int(re.search(r"(\d+)\s*$", shell("wm", "density").strip()).group(1)) / 160
shell("input", "tap", str(int(x+34*density)), str(int(y+58*density)))
tap("More")
shot("4-menu")
tap("Find and replace")
text("bus")
find("1 of 1")
tap("Replace with")
text("ferry")
tap("Replace all")
shot("5-find")
find("Cash for the ferry")
tap("Close find")
tap("More")
tap("Pin")
tap("Back to notes")
find("Pinned")
find("1 of 2 done")
print("PASS checkbox tap, find and replace, pin")

tap("Search notes")
text("ferry")
gone("Saturday")
find("Packing")
shot("6-search")
tap("Clear search")
hold("Saturday ride")
find("1 selected")
tap("Delete")
gone("Saturday ride")
tap("Undo")
find("Saturday ride")
hold("Saturday ride")
tap("Delete")
gone("Saturday ride")
tap("More")
tap("Trash")
find("30 days")
tap("Saturday ride")
tap("Restore")
back()
find("Saturday ride")
print("PASS search, select, delete, undo, trash, restore")

tap("More")
tap("Notion")
assert find("Internal connection token")["password"]
tap("Cancel")
back()
text("Half a thought")
x, y, right, bottom = still("Formatting")
shell("input", "swipe", "700", str(y+60), "700", str(y-700), "230")
find("Packing")
tap("New note")
assert find("Half a thought")["focused"]

web("connect")
key("KEYCODE_HOME")
time.sleep(0.5)
launch()
tap("All notes")
find("Groceries")
find("0 of 2 done")
shot("7-synced")
tap("Photos")
find("View only")
shot("8-view-only")
gone("Formatting")
back()
tap("Groceries")
tap("Eggs")
key("KEYCODE_MOVE_END")
text(" x6")
back()
back()
until("Groceries|Milk|Eggs x6")
print("PASS notes arrive from Notion, view only, phone edit reaches Notion")
tap("Groceries")
find("Eggs x6")
key("KEYCODE_HOME")
time.sleep(0.8)
web("retype", "0", "Oat")
launch()
find("Oat")
back()
web("trash")
tap("More")
shot("9-menu")
tap("Sync now")
gone("Groceries")
hold("Photos")
tap("Delete")
for _ in range(40):
    if web("look")[1]:
        break
    time.sleep(0.15)
assert web("look")[1]
web("refuse")
tap("More")
tap("Sync now")
find("Turn on Read content")
shot("10-permission")
shell("am", "force-stop", package)
print("PASS open note refreshes, deletions both ways, missing permission shown")
print("PASS connection dialog, swipe up to notes, draft kept")
