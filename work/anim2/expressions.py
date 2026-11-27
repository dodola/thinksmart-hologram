from pathlib import Path
from scipy.ndimage import map_coordinates
from scipy.interpolate import PchipInterpolator
import numpy as np,cv2
from PIL import Image
w=Path(__file__).resolve().parent;fw=w.parent/'face2'
d=np.load(fw/'dump.npz'); geom=np.load(fw/'geometry.npz'); dep=np.load(fw/'hit.npz')['depth']
mat=d['m'];proj=d['proj'];inv=np.linalg.inv(proj)
def sample(a,x,y):return map_coordinates(a,[y,x],order=1,mode='nearest')
def world(x,y,depth):
    pairs=np.stack(((x/400-1)*depth,(1-y/640)*depth,np.zeros_like(x),depth),axis=-1)
    pairs[...,2]=(1-(pairs@inv.T)[...,3])/inv[3,2];return (pairs@inv.T)[...,:3]
original=geom['xyz']@mat[:3,:3].T+mat[:3,3]
x,y,ds=d['screen'].T
visible=abs(ds-sample(dep,x,y))<.003
cheeks=np.exp(-((abs(x-400)-94)/40)**2-((y-791)/43)**2)
corners=np.exp(-((abs(x-398)-51)/31)**2-((y-850)/27)**2)
mid=np.exp(-((x-398)/39)**2-((y-854)/15)**2)
dy=-(10.5*corners+4*cheeks-.25*mid)*visible
dx=np.sign(x-398)*(5.2*corners+2*cheeks)*visible
offset=world(x+dx,y+dy,ds-.0017*(cheeks+corners)*visible)-world(x,y,ds)
allout={'smile':(original+offset).astype('f')}
photo=np.asarray(Image.open(w.parents[1]/'outputs/character-design/02-face.png').convert('RGB'))
atlas=np.zeros((256,512,3),np.uint8)
for i,(ex,hi,lo) in enumerate([
    ([250,258,271,288,306,323,339,351,355],[680,678,670,665,664,667,674,684,687],[680,684,693,700,704,701,697,692,687]),
    ([452,457,467,481,494,508,524,538,546,552],[683,680,672,666,664,664,668,671,674,675],[683,687,691,696,698,695,690,684,679,675])]):
    ex=np.array(ex);U=PchipInterpolator(ex,hi);L=PchipInterpolator(ex,lo)
    # The join is gently curved like the lash line in the closed-eye design.
    uu,tt=np.meshgrid(np.linspace(.0001,.9999,56),np.linspace(0,1,19));xx=ex[0]+uu*(ex[-1]-ex[0]);upper=U(xx);lower=L(xx)
    seam=upper+.72*(lower-upper);xm=uu[0];sm=np.sin(uu*np.pi)
    def depths(px,py,pr):
        surface=sample(dep,px,py)
        # Always in front of the glossy convex cap at full closure.
        eye=geom[f'verts{i}']@mat[:3,:3].T+mat[:3,3];s=geom[f'screen{i}'].reshape(19,63,2)
        eye_d=(eye@proj[3,:3]+proj[3,3]).reshape(19,63)
        from scipy.interpolate import LinearNDInterpolator
        interp=LinearNDInterpolator(s.reshape(-1,2),eye_d.ravel())(px,py)
        return np.minimum(surface,np.nan_to_num(interp,nan=100.))
    for k in range(2):
        edge=upper if k==0 else lower
        yy_closed=edge+tt*(seam-edge)+(tt*.38 if k==0 else -tt*.38)*sm
        yy_open=edge+tt*(.25 if k==0 else -.25)*sm
        open_d=sample(dep,xx,yy_open)+.0013
        closed_d=depths(xx,yy_closed,tt)-.00065-.00015*sm
        verts=world(xx,yy_open,open_d); target=world(xx,yy_closed,closed_d)
        ids=np.arange(xx.size).reshape(xx.shape)
        faces=np.stack((ids[:-1,:-1],ids[1:,:-1],ids[1:,1:],ids[:-1,1:]),axis=-1).reshape(-1,4)
        if k==1:faces=faces[:,::-1]
        ax0=i*256;ay0=k*128
        uv=np.stack(((ax0+1+uu*253)/512,1-(ay0+1+tt*125)/256),axis=-1)
        allout.update({f'v{i}{k}':verts.reshape(-1,3),f't{i}{k}':target.reshape(-1,3),f'f{i}{k}':faces,f'uv{i}{k}':uv.reshape(-1,2)})
        su,st=np.meshgrid(np.clip((np.arange(256)-1)/253,0,1),np.clip((np.arange(128)-1)/125,0,1))
        sx=(142+46*su) if i==0 else (234+45*su)
        lash=(731.0+5.7*np.sin(np.pi*su)+1.2*su) if i==0 else (728.5+3*np.sin(np.pi*su)-6.6*su)
        sy=lash+((-1 if k==0 else 1)*(1-st)*(14 if k==0 else 8)*np.sin(np.pi*su))
        rgb=cv2.remap(photo,sx.astype('f'),sy.astype('f'),cv2.INTER_CUBIC).astype(float)
        rgb=np.clip((rgb-np.array([207,171,171]))*.83+np.array([213,184,186]),0,255)
        atlas[ay0:ay0+128,ax0:ax0+256]=rgb
Image.fromarray(atlas).save(w/'lids.png')
np.savez(w/'expressions.npz',**allout)
