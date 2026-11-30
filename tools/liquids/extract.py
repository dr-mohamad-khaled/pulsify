"""Pulls the liquid shaders out of FieldScene.kt (same text the app compiles) into shaders.js for the preview."""
import re, json, sys, pathlib
root = pathlib.Path(__file__).resolve().parents[2]
src = (root / "app/src/main/java/app/pulsify/engine/FieldScene.kt").read_text()
pack = re.search(r'private val PACK = """(.*?)"""', src, re.S).group(1)
out = {}
for name in ["LIQUID_SIM", "LIQUID_NORMAL", "DYE_SIM", "LIQUID_DRAW"]:
    body = re.search(r'val %s = """(.*?)"""' % name, src, re.S).group(1)
    body = body.replace("$PACK", pack).replace("${SLOPE_K}", "12.0")
    out[name] = body
fx = re.search(r'val LIQUIDS_FX = listOf\((.*?)\n        \)', src, re.S).group(1)
phys = []
for m in re.finditer(r'Liquid\(([\d.]+)f, ([\d.]+)f, ([\d.]+)f, (\d+), ([\d.]+)f, ([\d.]+)f, intArrayOf\(c\(0x(\w+)\), c\(0x(\w+)\), c\(0x(\w+)\)\)\)', fx):
    g = m.groups()
    phys.append(dict(stiff=float(g[0]), damp=float(g[1]), visc=float(g[2]), steps=int(g[3]), push=float(g[4]), rebound=float(g[5]), pal=[g[6][2:], g[7][2:], g[8][2:]]))
fw = (root / "app/src/main/java/app/pulsify/engine/FireworksScene.kt").read_text()
for name in ["POINT_VS", "POINT_FS", "COMP_FS"]:
    out["FW_" + name] = re.search(r'private const val %s = """(.*?)"""' % name, fw, re.S).group(1)
(pathlib.Path(__file__).parent / "shaders.js").write_text("const SH=" + json.dumps(out) + ";\nconst PHYS=" + json.dumps(phys) + ";\n")
print(len(phys), "liquids")
