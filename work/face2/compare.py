from PIL import Image,ImageDraw,ImageFont
from pathlib import Path
p=Path(__file__).resolve().parents[2]/'outputs'
v=p/'hunyuan-face-v2'
def font(n,bold=False):
    return ImageFont.truetype('/usr/share/fonts/opentype/noto/NotoSansCJK-'+('Bold' if bold else 'Regular')+'.ttc',n,index=2)
def panel(board,src,crop,rect):
    im=Image.open(src).convert('RGB')
    if crop:im=im.crop(crop)
    xy=rect[:2];im=im.resize(rect[2:],Image.Resampling.LANCZOS);board.paste(im,xy)
bg=(239,238,234);ink=(31,40,52);secondary=(70,80,90);line=(194,195,193)
board=Image.new('RGB',(1296,880),bg);d=ImageDraw.Draw(board)
d.text((30,16),'蓝发角色 · 面部修订',font=font(34,True),fill=ink)
d.text((1266,32),'BLENDER  /  CYCLES',font=font(17),anchor='ra',fill=secondary)
d.line((30,76,1266,76),fill=line)
d.text((30,84),'混元原版',font=font(22),fill=ink);d.text((414,84),'修订后',font=font(22,True),fill=ink)
d.text((834,84),'展舱正面 · 全身',font=font(22),fill=ink)
area=(152,476,648,998)
panel(board,p/'hunyuan-views/face.png',area,(30,124,372,392))
panel(board,v/'face.png',area,(414,124,372,392))
d.line((30,548,786,548),fill=line)
for j,(name,label) in enumerate([('face-left-15','左 15°'),('face','正面'),('face-right-15','右 15°')]):
    x=30+j*256
    d.text((x,561),label,font=font(20),fill=ink)
    panel(board,v/(name+'.png'),(137,460,663,1020),(x,602,244,260))
panel(board,v/'front.png',None,(828,124,438,701))
d.text((829,841),'原始渲染尺寸  800 × 1280',font=font(17),fill=secondary)
board.save(v/'review.jpg',quality=94,subsampling=0)
