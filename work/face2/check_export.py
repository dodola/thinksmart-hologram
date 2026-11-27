import bpy,numpy as np,struct,json
from pathlib import Path
w=Path(__file__).resolve().parent;o=w.parents[1]/'outputs/hunyuan-face-v2'
bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=str(o/'character.glb'))
meshes=[q for q in bpy.context.scene.objects if q.type=='MESH']
assert len(meshes)==3
assert all(t.image.packed_file for q in meshes for mat in q.data.materials for t in mat.node_tree.nodes if t.type=='TEX_IMAGE')
with (o/'character.glb').open('rb') as f:
    f.seek(12);l,t=struct.unpack('<II',f.read(8)); doc=json.loads(f.read(l))
assert all('bufferView' in im for im in doc['images'])
print('GLB imported:',[(q.name,len(q.data.polygons),len(q.data.uv_layers)) for q in meshes],'materials',[m['name'] for m in doc['materials']],'images',len(doc['images']))
bpy.ops.wm.open_mainfile(filepath=str(o/'chamber.blend'))
s=bpy.context.scene
print('Packed scene:',[(n.name, bool(n.packed_file)) for n in bpy.data.images if n.source=='FILE'],'cameras',len([c for c in s.objects if c.type=='CAMERA']))
assert s.render.resolution_x==800 and s.render.resolution_y==1280
