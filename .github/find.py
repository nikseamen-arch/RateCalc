"""Prints the centre of the n-th element with the given text in a uiautomator dump."""
import re
import sys
import xml.etree.ElementTree as ET

path, text, index = sys.argv[1], sys.argv[2], int(sys.argv[3])
found = [n for n in ET.parse(path).iter("node") if text in (n.get("text"), n.get("content-desc"))]
if index >= len(found):
    sys.exit(1)
x1, y1, x2, y2 = map(int, re.findall(r"\d+", found[index].get("bounds")))
print((x1 + x2) // 2, (y1 + y2) // 2)
