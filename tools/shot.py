"""截取真机屏幕：python tools/shot.py docs/verify/shots/name.png"""
import os
import subprocess
import sys

ADB = r"F:\ai-touching-toolchains\android-sdk\platform-tools\adb.exe"


def main():
    out = sys.argv[1]
    data = subprocess.check_output([ADB, "exec-out", "screencap", "-p"])
    os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
    with open(out, "wb") as f:
        f.write(data)
    print(f"{out}  {len(data)} bytes")


if __name__ == "__main__":
    main()
