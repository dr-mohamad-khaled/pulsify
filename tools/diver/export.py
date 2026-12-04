"""Abyss Explorer, the diver (Meshy + Mixamo, Dec 2026) -> assets/pets/diver.pet (+ .jpg, _n.jpg, .json).

    python3 tools/diver/export.py <diver.fbx> <texture dir> <out dir>

Made from tools/reaper3/export.py, plus:
  - the 100k-polygon Meshy mesh is decimated to ~12% (about 24k triangles) for the phone;
  - the oxygen tanks are fused into the body mesh, and Meshy's rig spread their weights over the spine, shoulders
    and hips, so they bent with every stroke: every vertex in the tank block (behind the back, between the hips
    and the neck) is welded 100% to Spine2, so the tanks ride on his back as one rigid piece;
  - the 4K textures are written at 2048 (colour) and 1024 (normal).

REAPER_EXTRA adds the animations of other Mixamo exports of the same character (their meshes are dropped).

Needs the `bpy` module (pip install bpy). Writes PET3:
  'PET3' u32 nverts u32 nidx u32 nbones u32 nclips f32 height f32 fps u32 eyeMode u32 nctl u32 flags
  f32 fur[3] f32 lash[3]; vertices (40 bytes); u16 indices;
  clips: u8 nameLen, name, u16 frames, u8 loop, frames x nbones x 12 f16 (3x4 skin matrices), frames x nctl f16
Model space = Blender (z up, facing -y), feet at z = 0, centred on the hips, 1 unit = the model height
scaled to HEIGHT. 77 Mixamo bones are cut to the 34 that move the body (fingers fold into the hands).
Clips are baked at 30 fps; root travel (hips x/y) is taken out and saved per clip in the json, so the
scene decides where he goes.
"""
import math
import bpy, sys, json, math, struct, os
import numpy as np
from mathutils import Matrix, Vector

fbx, texdir, out = sys.argv[-3:]
HEIGHT = 1.0
NAME = 'diver'
DECIMATE = 0.12
# the tank block, in the FBX's world units (facing -y, z up, 1.7 tall): behind the back, hips to neck
TANK = dict(ymin=0.095, zmin=0.82, zmax=1.56, xmax=0.33)
bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.fbx(filepath=fbx)
mesh = [o for o in bpy.data.objects if o.type == 'MESH'][0]
arm = [o for o in bpy.data.objects if o.type == 'ARMATURE'][0]
scene = bpy.context.scene
dec = mesh.modifiers.new('dec', 'DECIMATE'); dec.ratio = DECIMATE; dec.use_collapse_triangulate = True

# ------------------------------------------------------------------ bones
def short(n): return n.replace('mixamorig:', '')
DROP = ('Thumb', 'Index', 'Middle', 'Ring', 'Pinky', '_End')
keep = [b.name for b in arm.data.bones if not any(k in b.name for k in DROP)]
assert len(keep) <= 40, len(keep)
bidx = {n: i for i, n in enumerate(keep)}
def kept_ancestor(name):
    b = arm.data.bones[name]
    while b is not None and b.name not in bidx: b = b.parent
    return bidx[b.name] if b is not None else 0

# ------------------------------------------------------------------ rest geometry (world space, rest pose)
arm.data.pose_position = 'REST'
bpy.context.view_layer.update()
dg = bpy.context.evaluated_depsgraph_get()
ev = mesh.evaluated_get(dg)
me = ev.to_mesh()
me.calc_loop_triangles()
W = mesh.matrix_world.copy()
WN = W.to_3x3().inverted().transposed()
P = np.array([(W @ v.co)[:] for v in me.vertices], np.float64)
zmin = P[:, 2].min(); zmax = P[:, 2].max()
hips = arm.matrix_world @ arm.data.bones['mixamorig:Hips'].head_local
S = HEIGHT / (zmax - zmin)
OFF = Vector((-hips.x, -hips.y, -zmin))
NORM = Matrix.Scale(S, 4) @ Matrix.Translation(OFF)
NINV = NORM.inverted()
print('height', zmax - zmin, 'scale', S)

# vertex groups -> 4 kept bones
gname = {g.index: g.name for g in mesh.vertex_groups}
tank_n = [0]
vb = np.zeros((len(me.vertices), 4), np.int32); vw = np.zeros((len(me.vertices), 4), np.float32)
for v in me.vertices:
    acc = {}
    for g in v.groups:
        n = gname.get(g.group)
        if n is None or n not in arm.data.bones or g.weight <= 0: continue
        k = kept_ancestor(n); acc[k] = acc.get(k, 0) + g.weight
    w = W @ v.co
    if w.y > TANK['ymin'] and TANK['zmin'] < w.z < TANK['zmax'] and abs(w.x) < TANK['xmax']:
        acc = {bidx['mixamorig:Spine2']: 1.0}; tank_n[0] += 1
    top = sorted(acc.items(), key=lambda x: -x[1])[:4]
    s = sum(w for _, w in top) or 1.0
    for j, (k, w) in enumerate(top): vb[v.index, j] = k; vw[v.index, j] = w / s

# textures for gloss / glowing eyes
from PIL import Image
base = [f for f in os.listdir(texdir) if f.endswith('animation.png')][0]
tex = np.asarray(Image.open(os.path.join(texdir, base)).convert('RGB')).astype(np.float32) / 255
rough = np.asarray(Image.open(os.path.join(texdir, base[:-4] + '_roughness.png')).convert('L')).astype(np.float32) / 255
TH, TW = tex.shape[:2]

uvl = me.uv_layers.active.data
# Smooth normals. The Meshy mesh is low-poly with flat per-face normals (its viewer smooths them); exported as
# they are, every triangle of the skull showed. Average the area-weighted normals of the triangles that meet at
# the same point, but only those within CREASE degrees of each other, so real hard edges (the hood rim) stay.
CREASE = math.radians(68)
keyp = lambda co: (round(co.x, 5), round(co.y, 5), round(co.z, 5))
tri_n = []; at_pos = {}
for ti, tri in enumerate(me.loop_triangles):
    a, b, c = (me.vertices[i].co for i in tri.vertices)
    fn = (b - a).cross(c - a)                    # length = 2 x area: area weighting for free
    tri_n.append(fn)
    for vi in tri.vertices: at_pos.setdefault(keyp(me.vertices[vi].co), []).append(ti)
cosC = math.cos(CREASE)
def smooth_normal(ti, vi):
    f0 = tri_n[ti].normalized(); acc = Vector((0, 0, 0))
    for tj in at_pos[keyp(me.vertices[vi].co)]:
        fn = tri_n[tj]
        if fn.length > 0 and fn.normalized().dot(f0) >= cosC: acc += fn
    return acc.normalized() if acc.length > 0 else f0
verts = []; vmap = {}; idx = []
for ti, tri in enumerate(me.loop_triangles):
    for li, vi in zip(tri.loops, tri.vertices):
        u, v = uvl[li].uv
        n = (WN @ smooth_normal(ti, vi)).normalized()
        key = (vi, round(u, 5), round(v, 5), round(n.x, 2), round(n.y, 2), round(n.z, 2))
        if key not in vmap:
            vmap[key] = len(verts); verts.append((vi, u, v, n))
        idx.append(vmap[key])
print('verts', len(verts), 'tris', len(idx) // 3, 'tank verts', tank_n[0])
assert len(verts) < 65536

def texel(img, u, v):
    x = min(TW - 1, max(0, int(u % 1.0 * TW))); y = min(TH - 1, max(0, int((1 - v % 1.0) * TH)))
    return img[y, x]

vbuf = bytearray()
glow_n = 0
for vi, u, v, n in verts:
    p = (NORM @ Vector(P[vi])); nn = n
    c = texel(tex, u, v); r = texel(rough, u, v)
    gloss = int(max(0, min(255, (1 - r) * 255)))
    # the eyes: small orange-red glints in a dark socket -> emissive (the shader lights vCol.a in 0.2..0.5 by vCol.r)
    sat = c.max() - c.min()
    glow = False
    col = (255, 0, 0, 90) if glow else (0, 0, 0, 0)
    glow_n += glow
    vbuf += struct.pack('<3f', p.x, p.y, p.z)
    vbuf += struct.pack('<4b', int(nn.x * 127), int(nn.y * 127), int(nn.z * 127), gloss - 256 if gloss > 127 else gloss)
    vbuf += struct.pack('<2H', int(max(0, min(1, u)) * 65535), int(max(0, min(1, v)) * 65535))
    vbuf += struct.pack('<2h', 32767, 32767)
    vbuf += struct.pack('<4B', *[int(b) for b in vb[vi]])
    w = vw[vi]; wq = [int(round(x * 255)) for x in w]; wq[0] += 255 - sum(wq)
    vbuf += struct.pack('<4B', *wq)
    vbuf += struct.pack('<4B', *col)
    vbuf += struct.pack('<2h', 32767, 32767)
print('glowing eye verts', glow_n)
ev.to_mesh_clear()

# ------------------------------------------------------------------ more animation packs of the same rig
for extra in [e for e in os.environ.get('REAPER_EXTRA', '').split(':') if e]:
    before = set(bpy.data.objects)
    bpy.ops.import_scene.fbx(filepath=extra)
    for a in bpy.data.actions: a.use_fake_user = True
    for o in set(bpy.data.objects) - before: bpy.data.objects.remove(o, do_unlink=True)

# ------------------------------------------------------------------ clips
arm.data.pose_position = 'POSE'
NICE = {
    'Swim_Forward': ('Swim', True), 'Swim_Idle': ('Tread', True), 'swimming_to_edge': ('ToEdge', False),
    'Walking': ('Walk', True), 'Running': ('Run', True),
}
FPS = 30
arest = {n: arm.data.bones[n].matrix_local.inverted() for n in keep}
AW = arm.matrix_world; AWI = AW.inverted()
clips = []; meta = {'bones': [short(n) for n in keep], 'clips': {}}
hipsi = bidx['mixamorig:Hips']
for act in bpy.data.actions:
    key = act.name.split('|')[1]
    if key not in NICE: continue
    nm, loop = NICE[key]
    if nm in meta['clips']: continue
    arm.animation_data_create(); arm.animation_data.action = act
    if hasattr(arm.animation_data, 'action_slot') and act.slots: arm.animation_data.action_slot = act.slots[0]
    f0, f1 = int(act.frame_range[0]), int(act.frame_range[1])
    frames = []; root = []
    for f in range(f0, f1 + 1):
        scene.frame_set(f)
        mats = []
        for n in keep:
            pb = arm.pose.bones[n]
            M = NORM @ AW @ pb.matrix @ arest[n] @ AWI @ NINV
            mats.append(np.array(M)[:3, :4])
        h = NORM @ AW @ arm.pose.bones['mixamorig:Hips'].head
        root.append((h.x, h.y, h.z)); frames.append(np.array(mats))
    frames = np.array(frames); root = np.array(root)
    # take the root travel out (x and y, linear from first to last frame), keep the sway; store the travel
    n = len(frames); t = np.linspace(0, 1, n)
    travel = root[-1, :2] - root[0, :2]
    drift = np.outer(t, travel)
    if np.linalg.norm(travel) > .05 or nm in ('Skip', 'Run', 'Walk', 'Sneak'):
        frames[:, :, 0, 3] -= drift[:, None, 0]; frames[:, :, 1, 3] -= drift[:, None, 1]
    else: travel = np.zeros(2)
    meta['clips'][nm] = {'frames': n, 'loop': loop, 'travel': [float(travel[0]), float(travel[1])],
                         'hipsZ': [float(x) for x in root[::3, 2]]}
    print(nm, n, 'travel', travel.round(3), 'hips z %.2f..%.2f' % (root[:, 2].min(), root[:, 2].max()))
    clips.append((nm, loop, frames))

NB = len(keep); NCTL = 12
os.makedirs(out, exist_ok=True)
with open(os.path.join(out, NAME + '.pet'), 'wb') as f:
    f.write(b'PET3')
    f.write(struct.pack('<4I', len(verts), len(idx), NB, len(clips)))
    f.write(struct.pack('<2f', HEIGHT, FPS))
    f.write(struct.pack('<3I', 0, NCTL, 0))
    f.write(struct.pack('<6f', .1, .1, .1, .1, .1, .1))
    f.write(vbuf)
    f.write(struct.pack('<%dH' % len(idx), *idx))
    for nm, loop, frames in clips:
        b = nm.encode(); f.write(struct.pack('<B', len(b))); f.write(b)
        f.write(struct.pack('<HB', len(frames), 1 if loop else 0))
        f.write(frames.astype(np.float16).tobytes())
        f.write(np.zeros((len(frames), NCTL), np.float16).tobytes())
# rig facts the scene needs: pivots (model space, rest) of the head, neck, hands, jaw-less skull
def head_of(n): return list(NORM @ AW @ arm.data.bones[n].head_local)
for k, n in [('neck', 'mixamorig:Neck'), ('head', 'mixamorig:Head'), ('handL', 'mixamorig:LeftHand'), ('handR', 'mixamorig:RightHand'),
             ('hips', 'mixamorig:Hips'), ('spine2', 'mixamorig:Spine2'), ('footL', 'mixamorig:LeftFoot'), ('footR', 'mixamorig:RightFoot')]:
    meta[k + 'Bone'] = bidx[n]; meta[k + 'Pivot'] = head_of(n)
def below(n):
    out_ = []
    for b in arm.data.bones[n].children_recursive:
        if b.name in bidx: out_.append(bidx[b.name])
    return out_
meta['neck'] = below('mixamorig:Neck') + [bidx['mixamorig:Neck']]
meta['head'] = below('mixamorig:Head') + [bidx['mixamorig:Head']]
meta['armL'] = below('mixamorig:LeftArm') + [bidx['mixamorig:LeftArm']]; meta['armLBone'] = bidx['mixamorig:LeftArm']; meta['armLPivot'] = head_of('mixamorig:LeftArm')
meta['armR'] = below('mixamorig:RightArm') + [bidx['mixamorig:RightArm']]; meta['armRBone'] = bidx['mixamorig:RightArm']; meta['armRPivot'] = head_of('mixamorig:RightArm')
meta['foreL'] = below('mixamorig:LeftForeArm') + [bidx['mixamorig:LeftForeArm']]; meta['foreLBone'] = bidx['mixamorig:LeftForeArm']; meta['foreLPivot'] = head_of('mixamorig:LeftForeArm')
meta['foreR'] = below('mixamorig:RightForeArm') + [bidx['mixamorig:RightForeArm']]; meta['foreRBone'] = bidx['mixamorig:RightForeArm']; meta['foreRPivot'] = head_of('mixamorig:RightForeArm')
json.dump(meta, open(os.path.join(out, NAME + '.json'), 'w'))
# textures: colour as jpg, normal map at 1024 (Pet3D reads it at 1024 anyway)
Image.open(os.path.join(texdir, base)).convert('RGB').resize((2048, 2048), Image.LANCZOS).save(os.path.join(out, NAME + '.jpg'), quality=88)
Image.open(os.path.join(texdir, base[:-4] + '_normal.png')).convert('RGB').resize((1024, 1024), Image.LANCZOS).save(os.path.join(out, NAME + '_n.jpg'), quality=92, subsampling=0)
print('done', NB, 'bones', len(clips), 'clips')
