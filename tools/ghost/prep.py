import numpy as np, cv2
from scipy import ndimage as nd
im=cv2.imread('ref.jpg')[:,:,::-1].astype(np.float32)
X0,Y0,X1,Y1=18,323,762,1049
im=im[Y0:Y1,X0:X1]
L=im.max(2)
m=nd.binary_fill_holes(L>22)
m=nd.binary_opening(m,iterations=2)
lab,n=nd.label(m); sz=nd.sum(m,lab,range(1,n+1)); m=lab==(1+np.argmax(sz))
inner=nd.binary_erosion(m,iterations=4)
# colour of nearest inner pixel
idx=nd.distance_transform_edt(~inner,return_distances=False,return_indices=True)
near=im[idx[0],idx[1]]
Ln=near.max(2)+1e-3
a=np.where(inner,1.0,np.clip(L/Ln,0,1))
a=np.where(nd.binary_dilation(m,iterations=3),a,0)
col=np.where(inner[...,None],im,near)
# sockets: dark reddish region in the face
r,g,b=im[...,0],im[...,1],im[...,2]
yy,xx=np.mgrid[0:im.shape[0],0:im.shape[1]]
face=(yy>110)&(yy<230)&(xx>200)&(xx<420)
inn=nd.binary_erosion(m,iterations=12)
sock=face&inn&(((r>g*1.6)&(r>25))|(L<75))
sock=nd.binary_closing(sock,iterations=3); sock=nd.binary_fill_holes(sock)
lab,n=nd.label(sock); sz=nd.sum(sock,lab,range(1,n+1)); keep=np.argsort(sz)[-2:]+1
sock=np.isin(lab,keep)
for k in keep:
    ys,xs=np.where(lab==k); print('socket',k,xs.min(),xs.max(),ys.min(),ys.max(),len(xs))
orb=sock&(r>140)
for k in keep:
    s=orb&(lab==k); ys,xs=np.where(s); print('orb',xs.mean(),ys.mean(),xs.min(),xs.max(),ys.min(),ys.max())
np.save('a.npy',a); np.save('col.npy',col); np.save('sock.npy',sock); np.save('lab.npy',lab)
vis=col.copy(); vis[sock]=vis[sock]*0.3+np.array([0,255,0])*0.7; vis[orb]=[0,0,255]
cv2.imwrite('vis.png',vis[:,:,::-1].astype(np.uint8)[80:320,150:470])
cv2.imwrite('alpha.png',(a*255).astype(np.uint8))
