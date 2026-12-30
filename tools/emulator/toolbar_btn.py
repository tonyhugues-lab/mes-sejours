"""Imprime les candidates cliquables en haut à droite d'un dump uiautomator
(toolbar overflow) : centre + classe + resource-id."""
import re
import sys

xml = open(sys.argv[1], encoding='utf-8', errors='replace').read()
for m in re.finditer(r'<node[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"[^>]*>', xml):
    x1, y1, x2, y2 = map(int, m.groups())
    tag = m.group(0)
    if x1 > 900 and y1 < 260 and 'class="android.widget' in tag and ('ImageView' in tag or 'Button' in tag):
        cls = re.search(r'class="([^"]*)"', tag).group(1)
        rid = re.search(r'resource-id="([^"]*)"', tag)
        desc = re.search(r'content-desc="([^"]*)"', tag)
        print((x1 + x2) // 2, (y1 + y2) // 2, cls.split('.')[-1], rid.group(1) if rid else '-', desc.group(1) if desc else '-')