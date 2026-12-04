"""Spooky Ghost (Meshy, Dec 2026, a 1M-polygon untextured sculpt) -> assets/pets/ghost.pet (+ .jpg, .json).

    python3 tools/ghost/export.py <ghost.glb> <out dir>

No UVs, no texture, no rig in the source, so:
  - shading comes from the sculpt itself: concavity is measured on the full-resolution mesh (sockets, the grin,
    folds of the sheet go dark) and carried onto the decimated mesh as vertex colours (PET colour alpha 255);
  - a 7-bone rig is built here from the shape: 0 root, 1 body, 2 head, 3 left arm, 4 right arm, 5 hem (the
    wavy bottom), 6 jaw (the lower lip of the grin), with smooth geometric weights; the scene animates the
    bones itself, the file has one rest clip;
  - the json gives the eye socket centres and the mouth for the glowing eyes and the mouth drawn in the scene.
Model space as the other pets: Blender, z up, facing -y, base at z = 0, 1 unit tall.
"""
import bpy, sys, json, struct, os, math
import numpy as np
from mathutils import Vector

glb, out = sys.argv[-2:]
NAME = 'ghost'; TRIS = 18000
bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=glb)
o = [o for o in bpy.data.objects if o.type == 'MESH'][0]
W = np.array(o.matrix_world)

def world(me):
    co = np.array([v.co[:] for v in me.vertices]); return (W[:3, :3] @ co.T).T + W[:3, 3]

# ---- concavity on the full mesh: (mean of neighbours - vertex) . normal  (> 0: in a hollow)
me = o.data
co = world(me); nv = len(co)
nr = np.array([v.normal[:] for v in me.vertices]); nr = (W[:3, :3] @ nr.T).T; nr /= np.linalg.norm(nr, axis=1)[:, None] + 1e-9
ed = np.array([e.vertices[:] for e in me.edges])
acc = np.zeros((nv, 3)); cnt = np.zeros(nv)
for a, b in ((0, 1), (1, 0)):
    np.add.at(acc, ed[:, a], co[ed[:, b]]); np.add.at(cnt, ed[:, a], 1)
lap = acc / np.maximum(cnt, 1)[:, None] - co
cav = (lap * nr).sum(1)
# smooth it over a few rings so it reads as soft shading, not noise
for _ in range(6):
    s = np.zeros(nv); np.add.at(s, ed[:, 0], cav[ed[:, 1]]); np.add.at(s, ed[:, 1], cav[ed[:, 0]])
    cav = .5 * cav + .5 * s / np.maximum(cnt, 1)
scale = np.percentile(np.abs(cav), 97)
cavn = np.clip(cav / scale, -1, 1)
zmin, zmax = co[:, 2].min(), co[:, 2].max(); H = zmax - zmin
print('height', H, 'verts', nv)

# eye sockets and mouth: the hollow, front-facing parts of the face
front = nr[:, 1] < -.35
zr = (co[:, 2] - zmin) / H
def centre(mask):
    w = np.clip(cavn, 0, None) * mask; return (co * w[:, None]).sum(0) / max(w.sum(), 1e-9)
eyeL = centre(front & (zr > .6) & (zr < .8) & (co[:, 0] > .02) & (co[:, 0] < .35))
eyeR = centre(front & (zr > .6) & (zr < .8) & (co[:, 0] < -.02) & (co[:, 0] > -.35))
mouth = centre(front & (zr > .45) & (zr < .63) & (np.abs(co[:, 0]) < .32))
print('eyes', eyeL.round(3), eyeR.round(3), 'mouth', mouth.round(3))

# ---- decimate
from scipy.spatial import cKDTree
tree = cKDTree(co)
mod = o.modifiers.new('dec', 'DECIMATE'); mod.ratio = TRIS / len(me.polygons)
dg = bpy.context.evaluated_depsgraph_get(); ev = o.evaluated_get(dg); dm = ev.to_mesh(); dm.calc_loop_triangles()
dco = world(dm)
_, near = tree.query(dco, k=8)
dcav = cavn[near].mean(1)
print('decimated', len(dco), 'tris', len(dm.loop_triangles))

# ---- normalise: base at 0, centred, 1 unit tall
OFF = np.array([-(dco[:, 0].max() + dco[:, 0].min()) / 2, -(dco[:, 1].max() + dco[:, 1].min()) / 2, -zmin]); S = 1.0 / H
P = (dco + OFF) * S
def N(p): return ((np.array(p) + OFF) * S).tolist()
z = P[:, 2]; x = P[:, 0]; y = P[:, 1]
def ss(a, b, t): t = np.clip((t - a) / (b - a), 0, 1); return t * t * (3 - 2 * t)

# ---- the rig (bone pivots in model space)
xs = np.abs(x); armx = x.max() * .55
# the arms are only what sticks out sideways at shoulder height: wider than the body there (measured below
# and above the arms), and no higher than the crown or lower than the waist -- the first rig let the arm bones
# take the sides of the head and of the robe, so raising the arms pulled the head square and lifted the hem
band = (z > .45) & (z < .78)
bodyw = max(np.percentile(xs[(z > .78) & (z < .82)], 99), np.percentile(xs[(z > .40) & (z < .44)], 99))
ARM0 = float(bodyw) + .01
print('body half-width at the shoulders', bodyw)
eL, eR, mo = np.array(N(eyeL)), np.array(N(eyeR)), np.array(N(mouth))
piv = {
    'root': [0, 0, .45], 'body': [0, 0, .45], 'head': [0, 0, .66],
    'armL': [ARM0 + .02, 0, float(np.median(z[x > armx]))], 'armR': [-ARM0 - .02, 0, float(np.median(z[x < -armx]))],
    'hem': [0, 0, .25], 'jaw': [0, float(mo[1]) + .06, float(mo[2]) + .02],
}
w = np.zeros((len(P), 7))
arm = ss(ARM0, ARM0 + .07, xs) * ss(.40, .47, z) * ss(.86, .78, z)
armL = arm * (x > 0); armR = arm * (x < 0)
head = ss(.6, .72, z) * (1 - arm)
hem = ss(.32, .12, z) * (1 - arm)
# jaw: the front of the face just under the mouth line, fading out sideways and downwards
jaw = ss(.06, .0, np.abs(z - (mo[2] - .045)) - .02) * ss(.3, .18, np.abs(x)) * ss(mo[1] + .12, mo[1] + .04, y) * (z < mo[2] + .005)
body = np.clip(1 - armL - armR - head - hem - jaw, 0, 1)
w[:, 1] = body; w[:, 2] = head; w[:, 3] = armL; w[:, 4] = armR; w[:, 5] = hem; w[:, 6] = jaw
w /= w.sum(1, keepdims=True) + 1e-9

# ---- vertex colours: a pale sheet, darker in the folds, near black deep in the sockets and the mouth
shade = 1 - .55 * np.clip(dcav, 0, 1) ** 1.2 + .06 * np.clip(-dcav, 0, 1)
face_hole = (np.linalg.norm(P - eL, axis=1) < .07) | (np.linalg.norm(P - eR, axis=1) < .07) | ((np.abs(P[:, 2] - mo[2]) < .03) & (np.abs(P[:, 0] - mo[0]) < .2) & (P[:, 1] < mo[1] + .05))
shade = np.where(face_hole & (dcav > .25), shade * .25, shade)

# ---- smooth normals of the decimated mesh
dnr = np.array([v.normal[:] for v in dm.vertices]); dnr = (W[:3, :3] @ dnr.T).T; dnr /= np.linalg.norm(dnr, axis=1)[:, None] + 1e-9

vbuf = bytearray()
for i in range(len(P)):
    p = P[i]; n = dnr[i]
    vbuf += struct.pack('<3f', *p)
    vbuf += struct.pack('<4b', int(n[0] * 127), int(n[1] * 127), int(n[2] * 127), 40)            # low gloss: a sheet
    vbuf += struct.pack('<2H', 0, 0) + struct.pack('<2h', 32767, 32767)
    top = np.argsort(-w[i])[:4]; tw = w[i][top]; tw = tw / (tw.sum() + 1e-9)
    q = [int(round(t * 255)) for t in tw]; q[0] += 255 - sum(q)
    vbuf += struct.pack('<4B', *[int(b) for b in top]) + struct.pack('<4B', *q)
    c = int(np.clip(shade[i], 0, 1) * 255)
    vbuf += struct.pack('<4B', c, c, c, 255) + struct.pack('<2h', 32767, 32767)
idx = [v for t in dm.loop_triangles for v in t.vertices]
assert len(P) < 65536

nb = 7
ident = np.zeros((nb, 12), np.float16); ident[:, 0] = 1; ident[:, 5] = 1; ident[:, 10] = 1
hdr = b'PET3' + struct.pack('<4I', len(P), len(idx), nb, 1) + struct.pack('<2f', 1.0, 30.0) + struct.pack('<3I', 0, 0, 0) + struct.pack('<6f', 1, 1, 1, 1, 1, 1)
clip = bytes([4]) + b'Rest' + struct.pack('<H', 1) + bytes([1]) + ident.tobytes()
os.makedirs(out, exist_ok=True)
open(os.path.join(out, NAME + '.pet'), 'wb').write(hdr + bytes(vbuf) + struct.pack(f'<{len(idx)}H', *idx) + clip)
meta = {'bones': ['root', 'body', 'head', 'armL', 'armR', 'hem', 'jaw'], 'pivots': {k: [float(a) for a in v] for k, v in piv.items()},
        'eyeL': eL.tolist(), 'eyeR': eR.tolist(), 'mouth': mo.tolist(), 'clips': {'Rest': {'frames': 1, 'loop': True, 'travel': [0, 0]}}}
json.dump(meta, open(os.path.join(out, NAME + '.json'), 'w'))
from PIL import Image
Image.new('RGB', (4, 4), (235, 238, 245)).save(os.path.join(out, NAME + '.jpg'))
print('done', len(P), 'verts', len(idx) // 3, 'tris', meta['eyeL'], meta['mouth'], piv['armL'])
