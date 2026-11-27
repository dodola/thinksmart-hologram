import bpy
from pathlib import Path
s=bpy.context.scene
for c in s.collection.children:
 print('COL',c.name,[(o.name,o.type) for o in c.all_objects if o.type in ['MESH','FONT']][:55])
for o in s.objects:
 if o.type=='CAMERA' and o.get('Viewer azimuth (deg)',999) in [0,15]:
    print('CAM',o.name,o.location[:],o.rotation_euler[:],o.data.lens,o.data.sensor_fit,o.data.sensor_height,o.data.shift_x,o.data.shift_y)
w=Path(__file__).resolve().parent
bpy.ops.object.select_all(action='DESELECT')
room=next(c for c in s.collection.children if c.name.startswith('02'))
for o in room.all_objects:
 if o.type in ['MESH','FONT']:o.select_set(True)
bpy.ops.export_scene.gltf(filepath=str(w/'project/app/src/main/assets/room.glb'),use_selection=True,export_animations=False,export_apply=True)
