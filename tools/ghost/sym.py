# Front view: mirror the painting's near (right) half about the middle of his face, a little narrower.
import numpy as np, cv2
col=np.load('col.npy').astype(np.float32); a=np.load('a.npy').astype(np.float32)
AX=306.0; SX=0.88; W=770; H=col.shape[0]; C=W/2
xo=np.arange(W,dtype=np.float32); src=AX+np.abs(xo-C)/SX
mx=np.tile(src,(H,1)); my=np.tile(np.arange(H,dtype=np.float32)[:,None],(1,W))
# the dome peaked left of the mirror line: lift the crown so the top is one smooth curve
a0=cv2.remap(a,mx,my,cv2.INTER_LINEAR,borderMode=cv2.BORDER_CONSTANT,borderValue=0)
top=np.array([np.argmax(a0[:,x]>0.5) for x in range(W)],np.float32)
xs=np.r_[np.arange(int(C)-150,int(C)-55),np.arange(int(C)+56,int(C)+151)]
p=np.polyfit(xs,top[xs],2); want=np.polyval(p,xo)
lift=np.clip(top-want,0,None); lift[np.abs(xo-C)>150]=0
lift=cv2.GaussianBlur(lift[None,:],(0,0),6)[0]*1.1
yy=np.arange(H,dtype=np.float32)[:,None]; fall=np.clip(1-yy/260.0,0,1)**2
my=(my+lift[None,:]*fall).astype(np.float32)
col2=cv2.remap(col,mx,my,cv2.INTER_LINEAR,borderMode=cv2.BORDER_REPLICATE)
a2=cv2.remap(a,mx,my,cv2.INTER_LINEAR,borderMode=cv2.BORDER_CONSTANT,borderValue=0)
np.save('col_s.npy',col2); np.save('a_s.npy',a2)
cv2.imwrite('sym.png',(np.dstack([col2*a2[...,None]])[:,:,::-1]).clip(0,255).astype(np.uint8))
print(W,H)
# soften the crease the mirror leaves down the middle
band=np.exp(-((xo-C)/5.0)**2)[None,:,None]
blur=cv2.GaussianBlur(col2,(0,0),sigmaX=4,sigmaY=0.1)
col2=col2*(1-band)+blur*band
np.save('col_s.npy',col2)
a2=a2*(1-band[...,0])+cv2.GaussianBlur(a2,(0,0),sigmaX=4,sigmaY=0.1)*band[...,0]
np.save('a_s.npy',a2)
