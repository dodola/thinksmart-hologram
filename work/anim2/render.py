import bpy,sys
from pathlib import Path
s=bpy.context.scene;w=Path(__file__).resolve().parent;out=w.parents[1]/'outputs/hunyuan-motion'
args=sys.argv[sys.argv.index('--')+1:];mode=args[0]
front=next(o for o in s.objects if o.type=='CAMERA' and o.get('Viewer azimuth (deg)',999)==0)
por=bpy.data.objects['Portrait • front'];s.render.use_persistent_data=True
if mode=='test':
    shots=[(f,c,w/f'{n}.png') for f,c,n in [(1,por,'neutral'),(14,por,'closed'),(35,por,'smile'),(34,front,'wave'),(107,front,'turn')]]
    s.render.resolution_percentage=44;s.cycles.samples=5
elif mode=='movie':
    od=w/'frames';od.mkdir(exist_ok=True);shots=[(i,front,od/f'{i:03}.png') for i in range(int(args[1]),int(args[2]),2)];s.render.resolution_percentage=55;s.cycles.samples=5;s.cycles.max_bounces=3
else:
    s.render.resolution_percentage=92;s.cycles.samples=18;shots=[(f,c,out/(n+'.png')) for f,c,n in [(1,por,'neutral'),(14,por,'blink'),(36,por,'smile'),(34,front,'wave'),(107,front,'turn-back')]]
for frame,camera,loc in shots:
    s.frame_set(frame);s.camera=camera;s.render.filepath=str(loc);bpy.ops.render.render(write_still=True)
