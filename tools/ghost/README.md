# Boo (the ghost)

Boo is the owner's painting (ref.jpg, 768x1376 on black), cut out and rigged in code.

1. `prep.py` – mattes the ghost off the black (crop x 18..762, y 323..1049 = 744x726 "art px") and finds the eye sockets.
2. `art.py` – writes `body.png` (2048² POT, art at 2 px per art px in the top-left, sockets darkened, edge colours bled
   into the padding) and `lid.png` (512x256 over art box 200,110,240,130: closed-eye skin + socket distance field in alpha).
   Copy both to `app/src/main/assets/puppets/boo/`.
3. The shaders are `app/src/main/assets/shaders/boo.vert` / `boo.frag`; `build.py` puts them and the template into `site/`
   for the browser preview (`shot.py` renders stills with Playwright).
