#!/usr/bin/env python3
"""Centroïde d'un nœud uiautomator par texte (outil de debug des coordonnées
de navigation de captures.py). Usage : python tools/ui_coords.py "Détail" """
import re
import subprocess
import sys

ADB = r"D:\IA\Android\sdk\platform-tools\adb.exe"
EMULATOR = "emulator-5554"


def sh(args):
    return subprocess.run([ADB, "-s", EMULATOR, "shell"] + args,
                          capture_output=True, text=True).stdout


mot = sys.argv[1] if len(sys.argv) > 1 else ""
sh(["uiautomator", "dump", "/sdcard/window_dump.xml"])
dump = sh(["cat", "/sdcard/window_dump.xml"])
for node in re.finditer(r"<node\b[^>]*>", dump):
    tag = node.group(0)
    tm = re.search(r'text="([^"]*)"', tag)
    bm = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag)
    if tm and bm and mot in tm.group(1):
        x1, y1, x2, y2 = (int(bm.group(i)) for i in range(1, 5))
        print(f"{(x1 + x2) // 2} {(y1 + y2) // 2}\t{tm.group(1)[:60]}")