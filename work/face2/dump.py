import bpy,numpy as np
from pathlib import Path
work=Path(__file__).resolve().parent
obj=next(o for o in bpy.context.scene.objects if o.type=='MESH' and len(o.data.vertices)>200000)
me=obj.data
xyz=np.zeros((len(me.vertices),3),'f');me.vertices.foreach_get('co',xyz.ravel())
m=np.array(obj.matrix_world);world=xyz@m[:3,:3].T+m[:3,3]
cam=bpy.data.objects['Portrait • front']
proj=np.array(cam.calc_matrix_camera(bpy.context.evaluated_depsgraph_get(),x=800,y=1280) @ cam.matrix_world.inverted())
def project(world):
    p=world@proj[:,:3].T+proj[:,3]
    q=p[:,:2]/p[:,3:4];return np.stack(((q[:,0]+1)*400,(1-q[:,1])*640,p[:,3]),axis=1)
screen=project(world)
me.calc_loop_triangles()
tri=np.zeros((len(me.loop_triangles),3),'i');me.loop_triangles.foreach_get('vertices',tri.ravel())
loops=np.empty_like(tri);me.loop_triangles.foreach_get('loops',loops.ravel())
uv=np.zeros((len(me.loops),2),'f');me.uv_layers.active.data.foreach_get('uv',uv.ravel())
np.savez(work/'dump.npz',tri=tri,uv=uv[loops],xyz=xyz,screen=screen,proj=proj,m=m)
print('mesh',obj.name,'world',m,'uv',me.uv_layers.active.name,'images')
for n in obj.data.materials[0].node_tree.nodes:
 if n.type=='TEX_IMAGE':
    print(n.image.name,n.image.size[:],n.image.file_format)
    if n.image.packed_file:(work/'base-image').write_bytes(n.image.packed_file.data)
