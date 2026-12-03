"""Re-encodes the heavy statue textures (the birds and Nimbus shipped near-lossless at 3-5 MB each).

Colour and metal/roughness maps -> lossy WebP q90 (PSNR 36-44 dB against the originals).
Normal maps -> JPEG 4:4:4 q90 as <name>_n.jpg (WebP's 4:2:0 chroma costs normals ~31 dB at any quality;
StatueScene loads _n.jpg when it exists, else _n.webp).

    python3 tools/tex/shrink.py app/src/main/assets/statues
"""
import glob, io, os, sys
from PIL import Image

root = sys.argv[1]
for f in sorted(glob.glob(os.path.join(root, '*.webp'))):
    if os.path.getsize(f) < 1300 * 1024:
        continue
    im = Image.open(f).convert('RGB')
    if f.endswith('_n.webp'):
        out = f[:-5] + '.jpg'
        im.save(out, 'JPEG', quality=90, subsampling=0, optimize=True)
        os.remove(f)
    else:
        b = io.BytesIO(); im.save(b, 'WEBP', quality=90, method=6)
        open(f, 'wb').write(b.getvalue()); out = f
    print(os.path.basename(f), '->', os.path.basename(out), os.path.getsize(out) // 1024, 'KB')
