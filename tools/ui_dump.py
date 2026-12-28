#!/usr/bin/env python3
"""Dump the current Android UI hierarchy (uiautomator) and print text/desc/bounds."""
import subprocess
import sys
import xml.etree.ElementTree as ET

sys.stdout.reconfigure(encoding="utf-8")
ADB = r"F:\ai-touching-toolchains\android-sdk\platform-tools\adb.exe"


def main():
    show_all = "all" in sys.argv
    filt = None
    if "find" in sys.argv:
        filt = sys.argv[sys.argv.index("find") + 1]
    subprocess.run([ADB, "shell", "uiautomator", "dump", "/sdcard/ui.xml"], capture_output=True)
    raw = subprocess.run([ADB, "shell", "cat", "/sdcard/ui.xml"], capture_output=True).stdout.decode("utf-8", "replace")
    start = raw.find("<?xml")
    if start < 0:
        start = raw.find("<hierarchy")
    if start < 0:
        print("no hierarchy found; raw:", raw[:400])
        return 1
    root = ET.fromstring(raw[start:])
    for n in root.iter("node"):
        t = n.get("text") or ""
        d = n.get("content-desc") or ""
        b = n.get("bounds") or ""
        rid = n.get("resource-id") or ""
        cls = (n.get("class") or "").split(".")[-1]
        line = f"{cls} text={t!r} desc={d!r} id={rid} click={n.get('clickable')} bounds={b}"
        if filt:
            if filt in t or filt in d or filt in rid:
                print(line)
        elif show_all or t or d or rid:
            print(line)
    return 0


if __name__ == "__main__":
    sys.exit(main())
