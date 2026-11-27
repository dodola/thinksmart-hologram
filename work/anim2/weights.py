from split import *
from scipy.sparse.csgraph import dijkstra
from scipy.ndimage import gaussian_filter1d
x,y,z=v.T; ax=np.abs(x); n=len(v)
def ease(t):
    t=np.clip(t,0,1);return t*t*(3-2*t)
def ramp(q,a,b):return ease((q-a)/(b-a))
groups_lo=groups(z<1.49)
armseed=np.zeros(n,bool)
for g in groups_lo:
    if abs(x[g].mean())>.30 and z[g].min()<1.03:armseed[g]=True
# Use distances along the surface so a cuff does not drag nearby skirt fabric.
aa=armseed.copy(); aa|=(ax>.258)&(z>1.48)&(z<1.68)&(y<.123)
bb=(z<1.49)&~armseed
bb|=(z>1.79)|(ax<.092)|((y>.145)&(z>1.49))|((ax<.14)&(z>1.48))
dist=np.linalg.norm(v[edges[:,0]]-v[edges[:,1]],axis=1)
e=np.unique(np.sort(edges,axis=1),axis=0)
gg=coo_matrix((np.linalg.norm(v[e[:,0]]-v[e[:,1]],axis=1),e.T),shape=(n,n)).tocsr();gg=gg+gg.T
def gd(mask):return dijkstra(gg,indices=np.flatnonzero(mask),min_only=True,directed=False)
da,db=gd(aa),gd(bb)
# Soft transition between sleeve cap and bodice.
arm=ease(.5+(db-da)/.15)
arm=np.where(z<1.48,armseed.astype(float),arm)
weights={}
def add(name,a):weights[name]=weights.get(name,0)+a
def chain(names,w,t):
    for i,name in enumerate(names):
        a=(t[i-1] if i else 1)-(t[i] if i<len(t) else 0)
        add(name,w*np.maximum(a,0))
for side,s in [('L',1),('R',-1)]:
    a=arm*(x*s>0)
    chain(['Clavicle.'+side,'UpperArm.'+side,'Forearm.'+side,'Hand.'+side],a,
          [ramp(1.76-z,-.005,.115),ramp(1.394-z,-.075,.075),ramp(1.124-z,-.047,.047)])
body=1-arm
# Distance between legs and the garment surface also follows the actual mesh.
legseed=(z<.66);skirtseed=(z>.85)|((z>.72)&((ax>.205)|(abs(y)>.152)))
dl,ds=gd(legseed),gd(skirtseed)
legs=body*ease(.5+(ds-dl)/.18)
for side,s in [('L',1),('R',-1)]:
    # Do not force apart the welded surface at the inner ankles.
    c=legs*ramp(s*x,-.022,.022)
    chain(['Thigh.'+side,'Shin.'+side,'Foot.'+side],c,[ramp(.60-z,-.075,.075),ramp(.17-z,-.065,.055)])
body-=legs
hair=body*ramp(y,.095,.167)*ramp(z,1.28,1.38)*(1-ramp(z,1.70,1.88))
hair=np.minimum(hair,body);add('Hair',hair);body-=hair
skirt=body*(1-ramp(z,1.04,1.34))
add('Skirt',skirt);body-=skirt
chain(['Hips','Spine','Chest','Neck','Head'],body,[ramp(z,1.27,1.46),ramp(z,1.47,1.61),ramp(z,1.73,1.83),ramp(z,1.81,1.90)])
names=list(weights);W=np.stack(list(weights.values()),axis=-1)
top=np.argsort(W,axis=1)[:,-4:];weights=np.take_along_axis(W,top,axis=1);weights/=weights.sum(1,keepdims=True)
print('bone weights',len(names),'finite',np.isfinite(weights).all(),'source arms',armseed.sum())
np.savez(w/'skin.npz',names=names,ids=top[idx].astype(np.uint8),weights=weights[idx].astype(np.float32))
