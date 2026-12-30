"""Imprime le centre du premier nœud dont le texte EST EXACTEMENT le titre donné
(évite d'appariéer un sous-chaîne comme « ... · Japon »)."""
import re
import sys
import xml.etree.ElementTree as ET

titre = sys.argv[1]
path = sys.argv[2] if len(sys.argv) > 2 else r'C:\Users\Aurel\AppData\Local\hermes\cache\scratch\ui_x.xml'
root = ET.parse(path).getroot()
for n in root.iter('node'):
    if (n.get('text') or '').strip() == titre:
        m = re.match(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', n.get('bounds') or '')
        if m:
            x1, y1, x2, y2 = map(int, m.groups())
            print(f'{(x1 + x2) // 2} {(y1 + y2) // 2}')
            break