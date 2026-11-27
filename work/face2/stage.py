import bpy,math,sys,numpy as np
from pathlib import Path
from mathutils import Matrix,Vector
w=Path(__file__).resolve().parent
out=w.parents[1]/'outputs/hunyuan-face-v2'
args=sys.argv[sys.argv.index('--')+1:]
proof='proof' in args
scene=bpy.context.scene
obj=next(o for o in scene.objects if o.type=='MESH' and len(o.data.vertices)>200000)
mesh=obj.data
data=np.load(w/'dump.npz'); geom=np.load(w/'geometry.npz')
assert len(mesh.polygons)==len(data['tri'])
portrait=bpy.data.objects['Portrait • front']
def to_uv(coords):
    return np.stack(((coords[:,0]-170+.5)/460,1-(coords[:,1]-560+.5)/422),axis=1).astype('f')
# Original atlas stays on the remainder of the body. The face region has its own image and UVs.
mat=mesh.materials[0].copy();mat.name='Face • portrait detail'
img=bpy.data.images.load(str(w/'face-color.png'));img.name='Face • calibrated design detail';img.pack()
for node in mat.node_tree.nodes:
    if node.type=='TEX_IMAGE':node.image=img
mesh.materials.append(mat)
idx=geom['tag'].astype(np.int32)
mesh.polygons.foreach_set('material_index',idx)
uv_layer=mesh.uv_layers.active
uv=np.zeros((len(mesh.loops),2),'f');uv_layer.data.foreach_get('uv',uv.ravel())
vi=np.empty(len(mesh.loops),'i');mesh.loops.foreach_get('vertex_index',vi)
face_ids=np.flatnonzero(idx)
starts=np.empty(len(mesh.polygons),'i');mesh.polygons.foreach_get('loop_start',starts)
loop_indices=(starts[face_ids,None]+np.arange(3)[None,:]).ravel()
uv[loop_indices]=to_uv(data['screen'][vi[loop_indices],:2])
uv_layer.data.foreach_set('uv',uv.ravel())
mesh.vertices.foreach_set('co',geom['xyz'].ravel());mesh.update()
eye_mat=mat.copy();eye_mat.name='Eyes • iris and sclera'
shader=next(n for n in eye_mat.node_tree.nodes if n.type=='BSDF_PRINCIPLED')
shader.inputs['Roughness'].default_value=.41
if not shader.inputs['Coat Weight'].is_linked:
    shader.inputs['Coat Weight'].default_value=.09
    shader.inputs['Coat Roughness'].default_value=.22
for i,side in enumerate(('R','L')):
    verts=geom[f'verts{i}']; faces=geom[f'faces{i}']
    me=bpy.data.meshes.new('Eye surface.'+side)
    me.from_pydata(verts.tolist(),[],faces.tolist());me.materials.append(eye_mat);me.update()
    eye=bpy.data.objects.new('Eye surface.'+side,me);obj.users_collection[0].objects.link(eye);eye.parent=obj
    layer=me.uv_layers.new(name='UVMap');uvs=to_uv(geom[f'screen{i}']);layer.data.foreach_set('uv',uvs[faces.ravel()].ravel())
    for poly in me.polygons:poly.use_smooth=True
cams={round(o['Viewer azimuth (deg)']):o for o in scene.objects if o.type=='CAMERA' and 'Viewer azimuth (deg)' in o}
portraits={0:portrait};target=Vector((0,-.095,1.979))
for angle in [-15,15]:
    c=portrait.copy();c.data=portrait.data.copy();c.name=f'Portrait • {angle:+}°'
    scene.collection.objects.link(c)
    c.location=target+Matrix.Rotation(math.radians(angle),3,'Z')@(portrait.location-target)
    c.rotation_euler=(target-c.location).to_track_quat('-Z','Y').to_euler()
    portraits[angle]=c
if not proof:
    scene.camera=cams[0];scene.render.filepath='//front.png'
    bpy.context.preferences.filepaths.save_version=0
    bpy.ops.file.pack_all()
    bpy.ops.wm.save_as_mainfile(filepath=str(out/'chamber.blend'),compress=True)
    root=bpy.data.objects['Character • display placement']
    world=root.matrix_basis.copy();root.matrix_basis=Matrix.Identity(4);bpy.context.view_layer.update()
    bpy.ops.object.select_all(action='DESELECT')
    for o in [root,*root.children_recursive]:o.select_set(True)
    bpy.context.view_layer.objects.active=obj
    bpy.ops.export_scene.gltf(filepath=str(out/'character.glb'),use_selection=True,
        export_format='GLB',export_animations=False,export_yup=True)
    root.matrix_basis=world;bpy.context.view_layer.update()
for marker in list(scene.timeline_markers):scene.timeline_markers.remove(marker)
shots=[('face',portraits[0]),('face-left-15',portraits[-15]),('face-right-15',portraits[15])]
if not proof:shots.extend([('front',cams[0]),('left-15',cams[-15]),('right-15',cams[15])])
if proof:
    scene.cycles.samples=6;scene.render.resolution_percentage=56
for name,cam in shots:
    scene.camera=cam; scene.render.filepath=str((w if proof else out)/(name+'.png'))
    bpy.ops.render.render(write_still=True)
