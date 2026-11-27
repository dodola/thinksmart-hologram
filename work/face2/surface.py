from pathlib import Path
import cv2,numpy as np
from numba import njit
from PIL import Image
w=Path(__file__).resolve().parent
data=np.load(w/'dump.npz')
tri,screen=data['tri'],data['screen']
uv=data['uv']
@njit(cache=True)
def raster(screen,tri,uv):
    zbuf=np.full((1280,800),1e5,np.float32)
    uvmap=np.zeros((1280,800,2),np.float32)
    ids=np.full((1280,800),-1,np.int32)
    for i in range(len(tri)):
        a,b,c=screen[tri[i]]
        x0=max(0,int(np.ceil(min(a[0],b[0],c[0])))); x1=min(799,int(np.floor(max(a[0],b[0],c[0]))))
        y0=max(0,int(np.ceil(min(a[1],b[1],c[1])))); y1=min(1279,int(np.floor(max(a[1],b[1],c[1]))))
        ab=b-a; ac=c-a; den=ab[0]*ac[1]-ac[0]*ab[1]
        if abs(den)<1e-7 or x1<x0 or y1<y0:continue
        for y in range(y0,y1+1):
            for x in range(x0,x1+1):
                f=((x-a[0])*ac[1]-(y-a[1])*ac[0])/den
                g=((y-a[1])*ab[0]-(x-a[0])*ab[1])/den
                h=1-f-g
                if min(f,g,h)<-1e-5:continue
                inv=h/a[2]+f/b[2]+g/c[2]; z=1/inv
                if z>=zbuf[y,x]:continue
                zbuf[y,x]=z;ids[y,x]=i
                for k in range(2):uvmap[y,x,k]=(h*uv[i,0,k]/a[2]+f*uv[i,1,k]/b[2]+g*uv[i,2,k]/c[2])*z
    return zbuf,uvmap,ids
if __name__=='__main__':
    z,uvmap,ids=raster(screen,tri,uv)
    tex=np.asarray(Image.open(w/'base-image').convert('RGB'))
    s=tex.shape[0];raw=cv2.remap(tex,uvmap[:,:,0]*s-.5,(1-uvmap[:,:,1])*s-.5,cv2.INTER_LINEAR,borderMode=cv2.BORDER_WRAP)
    Image.fromarray(raw).save(w/'diffuse.png')
    np.savez(w/'hit.npz',depth=z,ids=ids)
    Image.fromarray(raw[570:962,178:617]).save(w/'raw.jpg')
