"""Puts screenshots side by side, to look at several at once:  python3 tools/sheet.py <folder> <out.png> <width> <numbers...>"""
import glob, os, sys
from PIL import Image

folder, out, width = sys.argv[1], sys.argv[2], int(sys.argv[3])
names = [m[0] for p in sys.argv[4:] if (m := sorted(glob.glob(os.path.join(folder, p + "-*.png"))))]
images = [Image.open(n).convert("RGB") for n in names]
images = [i.resize((width, int(i.height * width / i.width)), Image.LANCZOS) for i in images]
sheet = Image.new("RGB", (sum(i.width for i in images) + 12 * (len(images) - 1), max(i.height for i in images)), (120, 120, 120))
x = 0
for i in images:
    sheet.paste(i, (x, 0)); x += i.width + 12
sheet.save(out); print([os.path.basename(n) for n in names])
