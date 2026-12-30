import re, sys

# Usage: python ui_find.py <uiautomator-dump.xml> <text|content-desc> <value>
# Prints "CENTER x y" for every node whose attribute equals value (exact match).
path, attr, want = sys.argv[1], sys.argv[2], sys.argv[3]
data = open(path, encoding="utf-8", errors="replace").read()
for m in re.finditer(r'<node[^>]*>', data):
    tag = m.group(0)
    am = re.search(attr + r'="([^"]*)"', tag)
    if am and am.group(1).strip() == want:
        bm = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag)
        if bm:
            x1, y1, x2, y2 = map(int, bm.groups())
            print("CENTER %d %d" % ((x1 + x2) // 2, (y1 + y2) // 2))
