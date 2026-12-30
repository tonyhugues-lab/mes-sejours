"""Attente PAR ÉVÉNEMENT d'un élément dans le dump UI : boucle dump + recherche
toutes les 0.35 s jusqu'à match (ou timeout), puis imprime le centre du nœud.
Remplace les `sleep N; dump; find_coords` : revient dès que l'élément apparaît.

Usage : wait_for.py <motif> [timeout_s] [chemin dump local]
Motif : sous-chaîne ou regex, cherchée dans text OU content-desc des nœuds.
Sortie : « x y » sur stdout (exit 0) ou rien (exit 1) si timeout.
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ADB = r'D:\IA\Android\sdk\platform-tools\adb.exe'
motif = sys.argv[1]
timeout = float(sys.argv[2]) if len(sys.argv) > 2 else 15.0
local = sys.argv[3] if len(sys.argv) > 3 else r'C:\Users\Aurel\AppData\Local\hermes\cache\scratch\ui_wait.xml'
rx = re.compile(motif)
deadline = time.time() + timeout
while time.time() < deadline:
    subprocess.run([ADB, 'exec-out', 'uiautomator', 'dump', '/sdcard/uw.xml'],
                   capture_output=True, timeout=30)
    xml = subprocess.run([ADB, 'exec-out', 'cat', '/sdcard/uw.xml'],
                         capture_output=True, timeout=30).stdout.decode('utf-8', 'replace')
    open(local, 'w', encoding='utf-8').write(xml)
    try:
        root = ET.fromstring(xml)
    except ET.ParseError:
        time.sleep(0.35)
        continue
    for node in root.iter('node'):
        t = (node.get('text') or '') + ' ' + (node.get('content-desc') or '')
        if rx.search(t):
            m = re.match(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', node.get('bounds') or '')
            if m:
                x1, y1, x2, y2 = map(int, m.groups())
                print(f'{(x1 + x2) // 2} {(y1 + y2) // 2}')
                sys.exit(0)
    time.sleep(0.35)
sys.exit(1)
