import numpy as np, cv2
from scipy import ndimage as nd
a=np.load('a_s.npy'); col=np.load('col_s.npy'); sock=np.load('sock_s.npy')
sock=nd.binary_dilation(sock,iterations=2)
soft=cv2.GaussianBlur(sock.astype(np.float32),(0,0),1.2)
# closed-eye skin: inpaint the sockets (a bit wider) with the surrounding skin, then smooth the patch
hole=nd.binary_dilation(sock,iterations=13)
src=np.clip(col,0,255).astype(np.uint8)
inp=cv2.inpaint(src,hole.astype(np.uint8)*255,25,cv2.INPAINT_TELEA).astype(np.float32)
bl=cv2.GaussianBlur(inp,(0,0),9)
w=cv2.GaussianBlur(hole.astype(np.float32),(0,0),4)[...,None]
skin=inp*(1-w)+bl*w
# body: socket interiors pushed to a deep dark so the shader's soft mask blends cleanly
dark=np.array([20,4,6],np.float32)
body=col*(1-soft[...,None])+dark*soft[...,None]
S=2
H,W=a.shape
up=lambda x:cv2.resize(x,(W*S,H*S),interpolation=cv2.INTER_LANCZOS4)
B=up(body); A=np.clip(up(a.astype(np.float32)),0,1)
# a light unsharp to keep the sculpt crisp after the upscale
g=cv2.GaussianBlur(B,(0,0),1.6); B=np.clip(B+0.45*(B-g),0,255)
rgba=np.dstack([B,A*255]).astype(np.uint8)
pad=np.zeros((2048,2048,4),np.uint8); pad[:rgba.shape[0],:rgba.shape[1]]=rgba
# bleed the edge colours into the padding so mip levels never pull in black
idx=nd.distance_transform_edt(pad[...,3]==0,return_distances=False,return_indices=True)
alpha=pad[...,3].copy(); pad=pad[idx[0],idx[1]]; pad[...,3]=alpha; rgba=pad
cv2.imwrite('body.png',cv2.cvtColor(rgba,cv2.COLOR_RGBA2BGRA),[cv2.IMWRITE_PNG_COMPRESSION,9])
# lid texture: face box only
fx0,fy0,fx1,fy1=265,110,505,240
sd=nd.distance_transform_edt(~sock)-nd.distance_transform_edt(sock)
df=np.clip(0.5-sd/24.0,0,1).astype(np.float32)
sk=up(skin)[fy0*S:fy1*S,fx0*S:fx1*S]; sm=np.clip(up(df),0,1)[fy0*S:fy1*S,fx0*S:fx1*S]
lid=np.dstack([sk,sm*255]).astype(np.uint8); lid=cv2.resize(lid,(512,256),interpolation=cv2.INTER_AREA)
cv2.imwrite('lid.png',cv2.cvtColor(lid,cv2.COLOR_RGBA2BGRA),[cv2.IMWRITE_PNG_COMPRESSION,9])
cv2.imwrite('lidvis.png',sk[:,:,::-1].astype(np.uint8))
print(W,H)
