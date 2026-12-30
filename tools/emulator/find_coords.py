"""Coordonnées (x, y) du premier nœud dont le text contient le motif donné (dump UI récent). Usage: python find_coords.py <motif>"""
import subprocess
import sys
import re
import xml.etree.ElementTree as ET

ADB = r'D:\IA\Android\sdk\platform-tools\adb.exe'
SCRATCH = r'C:\Users\Aurel\AppData\Local\hermes\cache\scratch'

pattern = sys.argv[1] if len(sys.argv) > 1 else ''
subprocess.run([ADB, '-s', 'emulator-5554', 'exec-out', 'uiautomator', 'dump', '/sdcard/u.xml'],
               capture_output=True)
p = subprocess.run([ADB, '-s', 'emulator-5554', 'exec-out', 'cat', '/sdcard/u.xml'],
                   capture_output=True)
path = SCRATCH + r'\ui_find.xml'
open(path, 'wb').write(p.stdout)
xml = open(path, encoding='utf-8', errors='replace').read()
root = ET.fromstring(xml)
for n in root.iter('node'):
    t = (n.get('text') or '') + ' ' + (n.get('content-desc') or '')
    if pattern in t:
        m = re.match(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', n.get('bounds') or '')
        if m:
            x = (int(m.group(1)) + int(m.group(3))) // 2
            y = (int(m.group(2)) + int(m.group(4))) // 2
            print(x, y)
            break