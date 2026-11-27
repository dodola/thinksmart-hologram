import bpy
from pathlib import Path
o=Path(__file__).resolve().parents[2]/'outputs/hunyuan-motion/character-motion.glb';rig=bpy.data.objects['Character rig'];bpy.context.scene.frame_set(1)
bpy.ops.object.select_all(action='DESELECT')
for obj in [rig,*rig.children_recursive]:obj.select_set(True)
bpy.context.view_layer.objects.active=rig
bpy.ops.export_scene.gltf(filepath=str(o),use_selection=True,export_animations=True,export_animation_mode='SCENE',export_morph_normal=False,export_frame_range=True)
