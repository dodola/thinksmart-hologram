"""Fit each exposed eye to the 3D lid boundary measured from the existing mesh."""
from pathlib import Path
import cv2, numpy as np
from scipy.interpolate import PchipInterpolator
from scipy.ndimage import map_coordinates
from PIL import Image
from surface import data, screen, tri
w=Path(__file__).resolve().parent
vis=np.load(w/'hit.npz');depth=vis['depth']
def sample(img,x,y):
    return map_coordinates(img,[np.asarray(y,dtype=float),np.asarray(x,dtype=float)],order=1,mode='nearest')
def unproject(x,y,depth):
    proj=data['proj']; inv=np.linalg.inv(proj)
    ndcx=(x/400-1)*depth; ndcy=(1-y/640)*depth
    # For this perspective camera, clip z depends only on camera depth.
    near=.0
    pairs=np.stack((ndcx,ndcy,np.zeros_like(depth),depth),axis=-1)
    cz=(1-(pairs@inv.T)[...,3])/inv[3,2];pairs[...,2]=cz
    world=(pairs@inv.T)[...,:3]; mat=np.linalg.inv(data['m'])
    return world@mat[:3,:3].T+mat[:3,3]

mask=np.asarray(Image.open(w/'mask.png'),dtype=float)/255
cen=screen[tri].mean(1);cx,cy,cz=cen.T
close=abs(sample(depth,cx,cy)-cz)<.0025
near=sample(cv2.dilate(mask,np.ones((11,11),np.uint8)),cx,cy)>.002
tri_ok=near&close
# Remove the 3D relief of the old nearly shut lid under the new aperture,
# retaining the old outer canthi, upper orbital fold, and brow.
pixx,pixy,vd=screen.T
included=abs(sample(depth,pixx,pixy)-vd)<.0027
new_depth=vd.copy()
eyes=[]
for i,(ex,top,bot) in enumerate([
    ([258,271,288,306,323,339,351],[681,674,670,668,670,677,688],[681,690,697,701,698,693,688]),
    ([457,467,481,494,508,524,538,546],[683,676,670,668,668,672,676,677],[683,687,692,694,691,686,680,677])]):
    ex=np.array(ex);upper=PchipInterpolator(ex,top);lower=PchipInterpolator(ex,bot)
    x=np.clip(pixx,ex[0],ex[-1]);u=upper(x);l=lower(x)
    t=np.clip((pixy-u)/np.maximum(l-u,1),0,1)
    margin=np.minimum.reduce([pixy-u,l-pixy,pixx-ex[0],ex[-1]-pixx])
    envelope=np.clip((margin+3)/13,0,1)
    # remove a shallow crease in the old eyeball and recess the socket by 3.8 mm.
    new_depth+=np.where(included,.0038*envelope,0)
    # Structured convex cap in front of that socket, with exact 3D boundary depths.
    grid_x=np.linspace(ex[0]+.04,ex[-1]-.04,63)
    t0=np.linspace(0,1,19)
    xg,tg=np.meshgrid(grid_x,t0)
    yg=upper(xg)*(1-tg)+lower(xg)*tg
    dz0=sample(depth,xg[0],upper(xg[0]))
    dz1=sample(depth,xg[0],lower(xg[0]))
    base=(1-tg)*dz0 + tg*dz1
    dome=np.sin(tg*np.pi)*np.sin(np.pi*(xg-ex[0])/(ex[-1]-ex[0]))
    optical=base-.00048-.0032*dome
    verts=unproject(xg,yg,optical)
    ids=np.arange(xg.size).reshape(xg.shape)
    faces=np.stack((ids[:-1,:-1],ids[1:,:-1],ids[1:,1:],ids[:-1,1:]),axis=-1).reshape(-1,4)
    eyes.append((verts.reshape(-1,3),np.column_stack((xg.ravel(),yg.ravel())),faces))
out={'xyz':unproject(pixx,pixy,new_depth).astype('f'),'tag':tri_ok}
for i,(v,s,f) in enumerate(eyes):out.update({f'verts{i}':v,f'screen{i}':s,f'faces{i}':f})
np.savez(w/'geometry.npz',**out)
print('new face material',tri_ok.sum(),'recessed vertices',np.count_nonzero(new_depth-vd),
      'unchanged geometry error',abs(out['xyz'][~included]-data['xyz'][~included]).max())
# Crop to face detail. Two pixels of padding prevent black fringes at UV edges.
Image.open(w/'detailed.png').crop((170,560,630,982)).save(w/'face-color.png')
