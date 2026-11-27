from pathlib import Path
from PIL import Image
from scipy.interpolate import LinearNDInterpolator
import numpy as np, cv2
w=Path(__file__).resolve().parent
original=np.asarray(Image.open(w/'diffuse.png').convert('RGB'))
reference=np.asarray(Image.open(w.parents[1]/'outputs/character-design/02-face.png').convert('RGB'))
p=[];q=[]
def row(items):
    for x,y,s,t in items:p.append((x,y));q.append((s,t))
# Pixels in the portrait camera and corresponding landmarks in the design sheet.
row([(140,550,173,139),(400,550,305,143),(660,550,438,138),
     (155,750,177,245),(641,750,434,245),(170,993,190,367),(400,993,308,367),(630,993,422,367)])
row([(245,644,230,183),(300,632,258,178),(342,643,279,184),
     (451,642,330,183),(493,631,352,176),(542,639,380,177)])
row([(248,679,235,207),(304,681,260,205),(350,686,280,210),
     (453,685,332,209),(492,679,351,204),(550,676,380,203)])
row([(300,725,257,226),(492,723,351,225),(397,715,306,223),
     (361,787,291,267),(397,793,305,270),(429,787,322,265),
     (398,820,307,283),(336,850,279,302),(399,851,308,302),(460,850,337,302),
     (399,881,308,316),(398,946,307,349)])
row([(228,746,221,241),(252,817,233,277),(291,878,251,312),(333,923,273,334),
     (561,748,394,238),(548,818,384,277),(511,879,361,313),(469,922,341,332)])
Y,X=np.indices(original.shape[:2],dtype=np.float32)
sub=(slice(560,982),slice(170,630))
maps=LinearNDInterpolator(p,np.array(q))(X[sub],Y[sub]).astype(np.float32)
s=cv2.remap(reference,maps[:,:,0],maps[:,:,1],cv2.INTER_CUBIC,borderMode=cv2.BORDER_REPLICATE)
# Color-match a cheek sample. Preserve the photographic contrast of the eyes and lip line.
srcskin=np.median(s[182:211,125:146],axis=(0,1)); dstskin=np.median(original[742:771,295:316],axis=(0,1))
s=np.clip((s.astype(np.float32)-srcskin)*.91 + dstskin,0,255)
def ellipse(x,y,rx,ry):
    r=((X-x)/rx)**2+((Y-y)/ry)**2
    k=np.clip((1-r)/.55,0,1)
    return k*k*(3-2*k)
alpha=np.maximum(ellipse(303,682,77,68),ellipse(496,680,77,68))
alpha=np.maximum(alpha,.80*ellipse(397,851,96,57))
alpha=np.maximum(alpha,.62*ellipse(400,783,66,79))
alpha=np.maximum(alpha,.40*np.maximum(ellipse(310,762,69,73),ellipse(489,763,69,73)))
# Side locks and the two central strands in the original mesh are in front of the face.
skin=np.zeros_like(X,dtype=np.uint8)
edge=[(225,758),(234,715),(244,686),(249,656),(259,633),(277,609),(288,608),
      (337,608),(352,639),(375,664),(392,676),(402,676),(399,658),(415,661),
      (428,677),(447,697),(459,707),(460,693),(455,675),(450,657),
      (476,639),(490,620),(510,605),(526,615),(545,646),(550,664),
      (560,686),(569,708),(576,750),(560,808),(538,854),(505,895),
      (457,932),(398,950),(341,932),(288,892),(254,841)]
cv2.fillPoly(skin,[np.array(edge,np.int32)],255)
hair_protect=cv2.GaussianBlur(skin.astype(np.float32)/255,(0,0),2.2)
alpha*=hair_protect
a=alpha[sub,None] if False else alpha[sub][:,:,None]
result=original.copy()
result[sub]=np.uint8(np.clip(original[sub]*(1-a)+s*a,0,255))
Image.fromarray(result).save(w/'detailed.png')
Image.fromarray(result[570:962,178:617]).save(w/'detail-check.jpg',quality=95)
Image.fromarray(np.uint8(alpha*255)).save(w/'mask.png')
print('skin match',srcskin,dstskin)
