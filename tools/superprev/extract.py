# Pulls the statue shaders out of StatueScene.kt and makes small preview copies of the models' textures.
import re, json, sys, shutil, os
from PIL import Image
src = open(os.path.join(os.path.dirname(__file__), '../../app/src/main/java/app/pulsify/engine/StatueScene.kt')).read()
def grab(n): return re.search(r'private const val %s = """(.*?)"""' % n, src, re.S).group(1)
open('shaders.js', 'w').write('export const VS = %s;\nexport const FS = %s;\n' % (json.dumps(grab('VS')), json.dumps(grab('FS'))))
A = os.path.join(os.path.dirname(__file__), '../../app/src/main/assets/statues')
for m in sys.argv[1:]:
    shutil.copy(f'{A}/{m}.sta', f'p_{m}.sta')
    for k in ['c', 'n', 'mr']:
        Image.open(f'{A}/{m}_{k}.webp').convert('RGB').resize((1024, 1024), Image.LANCZOS).save(f'p_{m}_{k}.webp', quality=88)
    shutil.copy(f'../../app/build/bake/{m}.json', f'p_{m}.json')
