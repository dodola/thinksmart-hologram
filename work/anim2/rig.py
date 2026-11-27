import bpy,numpy as np,math,sys
from pathlib import Path
from mathutils import Matrix,Vector,Quaternion
w=Path(__file__).resolve().parent;out=w.parents[1]/'outputs/hunyuan-motion'
s=bpy.context.scene
for m in list(s.timeline_markers):s.timeline_markers.remove(m)
s.frame_start=1;s.frame_end=150;s.frame_set(1);s.render.fps=24
cam=next(o for o in s.objects if o.type=='CAMERA' and o.get('Viewer azimuth (deg)',1)==0)
s.camera=cam
body=bpy.data.objects['node_0'];eyes=list(body.children)
collection=body.users_collection[0]; collection.name='01  •  Hunyuan animated character'
trans={o:o.matrix_world.copy() for o in [body,*eyes]}
# Put skeleton and render meshes in one metric coordinate system.
for o in [body,*eyes]:
    o.parent=None;o.matrix_parent_inverse=Matrix.Identity(4);o.matrix_basis=Matrix.Identity(4);o.data.transform(trans[o]);o.data.update()
body.name='Character • Hunyuan'
arm=bpy.data.armatures.new('Hunyuan • full body');rig=bpy.data.objects.new('Character rig',arm);collection.objects.link(rig)
bpy.context.view_layer.objects.active=rig;rig.select_set(True);bpy.ops.object.mode_set(mode='EDIT')
def bone(n,a,b,p=None):
    k=arm.edit_bones.new(n);k.head=a;k.tail=b
    if p:k.parent=arm.edit_bones[p]
bone('Pivot',(.071,0,0),(.071,0,.18));arm.edit_bones['Pivot'].use_deform=False
sp=[('Hips',(0,.008,1.19),(0,.012,1.40)),('Spine',(0,.012,1.40),(0,.004,1.54)),('Chest',(0,.004,1.54),(0,.01,1.738)),('Neck',(0,.01,1.738),(0,0,1.84)),('Head',(0,0,1.84),(0,.018,2.155))]
p='Pivot'
for n,a,b in sp:bone(n,a,b,p);p=n
bone('Hair',(0,.14,1.77),(0,.21,1.32),'Chest');bone('Skirt',(0,.012,1.25),(0,.012,.78),'Hips')
for side,ss in [('L',1),('R',-1)]:
    for names,coords,parent in [
        (['Clavicle','UpperArm','Forearm','Hand'],[(.046,.01,1.698),(.201,.023,1.69),(.276,.02,1.386),(.426,-.018,1.122),(.485,-.024,.991)],'Chest'),
        (['Thigh','Shin','Foot'],[(.077,.014,1.14),(.082,-.003,.60),(.08,.053,.165),(.08,-.136,.048)],'Hips')]:
        for j,n in enumerate(names):
            co=lambda v:(v[0]*ss,v[1],v[2])
            key=n+'.'+side;bone(key,co(coords[j]),co(coords[j+1]),parent);parent=key
bpy.ops.object.mode_set(mode='OBJECT');arm.display_type='STICK';rig.show_in_front=False
def bind(o):
    o.parent=rig
    mod=o.modifiers.new('Character skin','ARMATURE');mod.object=rig;mod.use_deform_preserve_volume=False
def rigid(o):
    bind(o);g=o.vertex_groups.new(name='Head');g.add(list(range(len(o.data.vertices))),1.,'REPLACE')
skin=np.load(w/'skin.npz');bind(body)
for j,name in enumerate(skin['names']):
    group=body.vertex_groups.new(name=str(name));ids,slots=np.where(skin['ids']==j)
    weight=np.rint(skin['weights'][ids,slots]*1000).astype('i')
    for k in np.unique(weight):
        if k:group.add(ids[weight==k].tolist(),float(k)/1000,'REPLACE')
for eye in eyes:rigid(eye)
expr=np.load(w/'expressions.npz')
body.shape_key_add(name='Basis');smile=body.shape_key_add(name='Smile');smile.data.foreach_set('co',expr['smile'].ravel())
img=bpy.data.images.load(str(w/'lids.png'));img.name='Closed eyelids • design study';img.pack()
mat=bpy.data.materials[body.data.materials[1].name].copy();mat.name='Eyelid skin'
next(n for n in mat.node_tree.nodes if n.type=='TEX_IMAGE').image=img
lids=[]
for i,side in enumerate(['R','L']):
    meshes=[expr[f'v{i}{k}'] for k in [0,1]]
    coords=np.vstack(meshes); faces=np.vstack((expr[f'f{i}0'],expr[f'f{i}1']+len(meshes[0])))
    uv=np.vstack((expr[f'uv{i}0'],expr[f'uv{i}1']))
    me=bpy.data.meshes.new('Lids.'+side);me.from_pydata(coords.tolist(),[],faces.tolist());me.materials.append(mat);me.update()
    lid=bpy.data.objects.new('Eyelids.'+side,me);collection.objects.link(lid);rigid(lid)
    me.uv_layers.new(name='UVMap').data.foreach_set('uv',uv[faces].astype('f').ravel())
    for f in me.polygons:f.use_smooth=True
    lid.shape_key_add(name='Basis');key=lid.shape_key_add(name='Blink.'+side)
    key.data.foreach_set('co',np.vstack((expr[f't{i}0'],expr[f't{i}1'])).astype('f').ravel());lids.append(key)
def shape(key,keys):
    for fr,t in keys:key.value=t;key.keyframe_insert('value',frame=fr)
shape(smile,[(1,0),(8,0),(24,.8),(37,1),(54,.82),(73,.08),(85,.05),(119,.15),(138,.64),(150,0)])
for i,k in enumerate(lids):
    times=[(1,0),(11,0),(14,1),(15,1),(19,0),(67,0),(70,1),(71,1),(75,0),(136,0),(139,1),(140,1),(144,0),(150,0)]
    shape(k,times)
def ramp(fr,a,b):
    t=min(1,max(0,(fr-a)/(b-a)));return t*t*(3-2*t)
def deg(x):return math.radians(x)
def rot(axis,val):return Quaternion(Vector(axis),deg(val))
identity=Quaternion()
Z=(0,0,1);X=(1,0,0);Y=(0,1,0)
def target_orient(name,aim,twist=0):
    b=arm.bones[name];u=(b.tail_local-b.head_local).normalized();v=Vector(aim).normalized()
    return Quaternion(v,deg(twist)) @ u.rotation_difference(v)
# In each pose, orient the upper arm, forearm and hand in the same world reference.
def set_rel(name,qworld):
    b=arm.bones[name];p=rig.pose.bones[name];r=b.matrix_local.to_quaternion();p.rotation_quaternion=r.inverted()@qworld@r
prev={}
for fr in sorted(set(range(1,151,2))|{150}):
    wave=ramp(fr,6,27)*(1-ramp(fr,53,76));phase=math.sin((fr-28)*math.pi/9)*ramp(fr,25,32)*(1-ramp(fr,50,56))
    turning=ramp(fr,77,135);energy=math.sin(math.pi*turning)
    wind=ramp(fr,72,85)*(1-ramp(fr,83,99));settle=ramp(fr,124,138)*(1-ramp(fr,138,149))
    lead=energy*8+wind*(-5)-settle*3
    angles={'Pivot':rot(Z,360*turning),'Hips':rot(Y,-2*wave+1.5*energy),
            'Spine':rot(Z,-3*wave+lead*.4),'Chest':rot(Z,-3*wave+lead*.6),
            'Head':rot(Y,-3*wave)@rot(Z,4*wave+energy*9-settle*4),
            'Skirt':rot(Z,-10*energy+settle*4)@rot(Y,2*energy),
            'Hair':rot(Z,-8*energy+settle*4)@rot(X,-2.3*energy),
            'Thigh.R':rot(X,-6*energy),'Shin.R':rot(X,13*energy),'Foot.R':rot(X,-6*energy),
            'UpperArm.L':rot(Y,-9*energy),'Forearm.L':rot(X,-6*energy)}
    upper=target_orient('UpperArm.R',(-.245,-.094,-.103),-4)
    fore=target_orient('Forearm.R',(-.072+.04*phase,-.128,.24),-39)
    hand=target_orient('Hand.R',(.009+.093*phase,-.036,.123),-55)
    angles['UpperArm.R']=identity.slerp(upper,wave)@rot(Y,7*energy)
    angles['Forearm.R']=identity.slerp(upper.inverted()@fore,wave)
    angles['Hand.R']=identity.slerp(fore.inverted()@hand,wave)
    for name,quat in angles.items():
        set_rel(name,quat);p=rig.pose.bones[name];q=p.rotation_quaternion.copy()
        if name in prev:q.make_compatible(prev[name]);p.rotation_quaternion=q
        prev[name]=q;p.keyframe_insert('rotation_quaternion',frame=fr,group=name)
for t,n in [(1,'Neutral'),(14,'Blink'),(36,'Wave and smile'),(75,'Pivot preparation'),(106,'Turn • back'),(150,'Loop')]:s.timeline_markers.new(n,frame=t)
s.frame_set(1);bpy.context.view_layer.update();s.render.filepath='//front.png'
bpy.context.preferences.filepaths.save_version=0;bpy.ops.file.pack_all()
bpy.ops.wm.save_as_mainfile(filepath=str(out/'chamber-motion.blend'),compress=True)
if '--export' in sys.argv:
    bpy.ops.object.select_all(action='DESELECT')
    for o in [rig,*rig.children_recursive]:o.select_set(True)
    bpy.context.view_layer.objects.active=rig
    bpy.ops.export_scene.gltf(filepath=str(out/'character-motion.glb'),use_selection=True,export_animations=True,export_animation_mode='SCENE',export_morph_normal=False,export_optimize_animation_size=True,export_frame_range=True)
