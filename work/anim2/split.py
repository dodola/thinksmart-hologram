import numpy as np
from scipy.sparse import coo_matrix
from scipy.sparse.csgraph import connected_components
from pathlib import Path
w=Path(__file__).resolve().parent
d=np.load(w.parent/'face2/dump.npz');mat=d['m'];xyz=d['xyz']@mat[:3,:3].T+mat[:3,3];tri=d['tri'];v,idx=np.unique(np.round(xyz,6),axis=0,return_inverse=True)
edges=idx[tri[:,[0,1,1,2,2,0]]].reshape(-1,2)
graph=coo_matrix((np.ones(len(edges),'B'),edges.T),shape=(len(v),len(v))).tocsr()
def groups(mask):
 sub=graph[mask][:,mask];k,labels=connected_components(sub,directed=False);ids=np.flatnonzero(mask)
 return [ids[labels==j] for j in np.argsort(np.bincount(labels))[::-1] if np.count_nonzero(labels==j)>80]
if __name__=='__main__':
 for limit in [1.52,1.59,1.49,.76,.72]:
  print(limit)
  for g in groups(v[:,2]<limit)[:8]:
   gg=v[g];print(len(g),gg.mean(0).round(2),gg.min(0).round(2),gg.max(0).round(2))
