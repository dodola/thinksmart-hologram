import numpy as np
from scipy.sparse import coo_matrix
from scipy.sparse.csgraph import connected_components
from pathlib import Path
from PIL import Image,ImageDraw
w=Path(__file__).resolve().parent
d=np.load(w.parent/'face2/dump.npz');mat=d['m'];xyz=d['xyz']@mat[:3,:3].T+mat[:3,3];tri=d['tri'];v,idx=np.unique(np.round(xyz,6),axis=0,return_inverse=True)
edges=idx[tri[:,[0,1,1,2,2,0]]].reshape(-1,2)
graph=coo_matrix((np.ones(len(edges),'B'),edges.T),shape=(len(v),len(v))).tocsr()
k,lab=connected_components(graph,directed=False);lab=lab[idx]
np.save(w/'components.npy',lab)
count=np.bincount(lab)
for i in np.argsort(count)[-23:][::-1]:
    p=xyz[lab==i];print(i,len(p),p.min(0).round(3),p.max(0).round(3))
img=Image.new('RGB',(770,1140),'#24252a');g=ImageDraw.Draw(img)
for axis in [0,1]:
    s=425;ox=[253,612][axis];oy=1046
    for j in np.argsort(xyz[:,1-axis])[::-1][::2]:
        x,y,z=xyz[j];g.point((ox+s*xyz[j,axis],oy-s*z),fill=tuple((np.array([146,211,230])*(.8+.21*np.sin(29*lab[j]))).astype(int)))
    for k in range(-5,6):
        ax=ox+k*s/10;g.line((ax,oy,ax,120),fill=(77,77,77));g.text((ax-9,82),str(k/10),fill='white')
    for k in range(23):
        yy=oy-k*s/10;g.line((ox-195,yy,ox+180,yy),fill='#333340');g.text((ox-214,yy-5),str(k/10),fill='white')
img.save(w/'coords.jpg')
