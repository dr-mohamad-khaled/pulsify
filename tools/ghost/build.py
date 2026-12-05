s=open('template.html').read().replace('__VERT__',open('boo.vert').read()).replace('__FRAG__',open('boo.frag').read())
import os; os.makedirs('site',exist_ok=True); open('site/index.html','w').write(s)
import shutil; shutil.copy('body.png','site/'); shutil.copy('lid.png','site/'); shutil.copy('hand.png','site/')
