# A hand for gripping the screen's edges: the rounded tip of his left sleeve, turned to point up, wrist fading out.
import numpy as np, cv2, math
col=np.load('col_s.npy').astype(np.float32); a=np.load('a_s.npy').astype(np.float32)
P=120
col=cv2.copyMakeBorder(col,P,P,P,P,cv2.BORDER_REPLICATE); a=cv2.copyMakeBorder(a,P,P,P,P,cv2.BORDER_CONSTANT,value=0)
piv=np.array([197.,294.])+P; tip=np.array([18.,228.])+P
ang=math.degrees(math.atan2(tip[1]-piv[1],tip[0]-piv[0]))   # image angle of the arm (y down)
# turn the picture so the arm points straight up (-90 deg in image coords), about the tip
M=cv2.getRotationMatrix2D((float(tip[0]),float(tip[1])),ang+90,1.0)
cr=cv2.warpAffine(col,M,(col.shape[1],col.shape[0]),flags=cv2.INTER_CUBIC,borderMode=cv2.BORDER_REPLICATE)
ar=cv2.warpAffine(a,M,(a.shape[1],a.shape[0]),flags=cv2.INTER_LINEAR,borderValue=0)
SPAN=118
x0=int(tip[0]-SPAN/2); y0=int(tip[1]-10)
c=cr[y0:y0+SPAN,x0:x0+SPAN]; al=ar[y0:y0+SPAN,x0:x0+SPAN]
# centre the sleeve across the texture
w=al[int(SPAN*.2):int(SPAN*.7)]; cx=(w*np.arange(SPAN)[None,:]).sum()/w.sum()
sh=int(round(cx-SPAN/2)); c=cr[y0:y0+SPAN,x0+sh:x0+sh+SPAN]; al=ar[y0:y0+SPAN,x0+sh:x0+sh+SPAN]
r0=int(np.argmax(al.max(1)>.5)); c=cr[y0+r0-4:y0+r0-4+SPAN,x0+sh:x0+sh+SPAN]; al=ar[y0+r0-4:y0+r0-4+SPAN,x0+sh:x0+sh+SPAN]
N=256; c=cv2.resize(c,(N,N),interpolation=cv2.INTER_CUBIC); al=cv2.resize(al,(N,N),interpolation=cv2.INTER_LINEAR)
V=(np.arange(N)+.5)/N; al=al*np.clip((0.97-V)/0.35,0,1)[:,None]
rgba=np.dstack([c,al*255]).clip(0,255).astype(np.uint8)
cv2.imwrite('hand.png',cv2.cvtColor(rgba,cv2.COLOR_RGBA2BGRA),[cv2.IMWRITE_PNG_COMPRESSION,9])
cv2.imwrite('handvis.png',(c*al[...,None])[:,:,::-1].clip(0,255).astype(np.uint8))
