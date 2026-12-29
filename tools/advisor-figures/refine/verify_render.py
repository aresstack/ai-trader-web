"""Verify the exported GLB contract and render actual imported model poses."""
import bpy,math,sys,json,numpy as np,struct
from pathlib import Path
from mathutils import Vector,Quaternion
D=Path(__file__).parent;OUT=D/'output';args=sys.argv[sys.argv.index('--')+1:];name=args[0];mode=args[1] if len(args)>1 else 'refined';full='full' in args
path=(D/'input' if mode=='baseline' else OUT)/f'{name}.glb'
bpy.ops.wm.read_factory_settings(use_empty=True);bpy.ops.import_scene.gltf(filepath=str(path))
for o in list(bpy.data.objects):
 if o.name=='Icosphere':bpy.data.objects.remove(o,do_unlink=True)
arm=bpy.data.objects['Figure'];assert arm.type=='ARMATURE';assert 'HeadPivot' in arm.data.bones
keys={'eyeBlink','viseme_AA','viseme_EE','viseme_OO','viseme_FV','viseme_MBP','viseme_UH'};body=bpy.data.objects['Body'];assert keys<=set(body.data.shape_keys.key_blocks.keys())
for n in ['Body','Eyes','Lashes','MouthBack','Teeth']:
 o=bpy.data.objects[n];assert any(m.type=='ARMATURE' for m in o.modifiers),n

def ev(o):
 bpy.context.view_layer.update();d=bpy.context.evaluated_depsgraph_get();b=o.evaluated_get(d);return np.array([b.matrix_world@v.co for v in b.data.vertices])
head=arm.pose.bones['HeadPivot'];head.rotation_mode='QUATERNION';hair=bpy.data.objects.get('HairFront') or bpy.data.objects['Hair'];before=ev(hair);head.rotation_quaternion=Quaternion((0,1,0),math.radians(12));after=ev(hair);motion=float(np.max(np.linalg.norm(after-before,axis=1)));assert motion>.003;head.rotation_quaternion=Quaternion()
before=ev(body);body.data.shape_keys.key_blocks['viseme_AA'].value=1;after=ev(body);speech=float(np.max(np.linalg.norm(after-before,axis=1)));assert speech>.001;body.data.shape_keys.key_blocks['viseme_AA'].value=0
before=ev(body);body.data.shape_keys.key_blocks['eyeBlink'].value=1;after=ev(body);blink=float(np.max(np.linalg.norm(after-before,axis=1)));assert blink>.001;body.data.shape_keys.key_blocks['eyeBlink'].value=0
with path.open('rb') as f:n=struct.unpack('<I',f.read(20)[12:16])[0];g=json.loads(f.read(n))
tris=sum(g['accessors'][p['indices']]['count']//3 for m in g['meshes'] for p in m['primitives']);verts=sum(g['accessors'][p['attributes']['POSITION']]['count'] for m in g['meshes'] for p in m['primitives']);sparse=sum('sparse' in a for a in g['accessors']);assert sparse==0 if mode=='refined' else True
report={'model':name,'mode':mode,'file_size_bytes':path.stat().st_size,'triangles':tris,'vertices':verts,'sparse_accessors':sparse,'shape_keys':sorted(keys),'head_rotation_hair_max_m':motion,'mouth_open_max_m':speech,'blink_max_m':blink,'skinned_mesh_nodes':sum('skin'in n for n in g['nodes']),'test_engine':'Blender glTF import'};(OUT/f'{name}-{mode}-validation.json').write_text(json.dumps(report,indent=2));print('VERIFIED',report,flush=True)
scene=bpy.context.scene
center={'politik':.616,'handel':.756,'forschung':.616}[name];world=bpy.data.worlds.new('Studio');world.use_nodes=True;world.node_tree.nodes['Background'].inputs[0].default_value=(.105,.12,.145,1);world.node_tree.nodes['Background'].inputs[1].default_value=.44;scene.world=world
for label,pos,power,col,size in [('Key',(-.48,-.80,center+.47),17,(1,.89,.77),.58),('Fill',(.45,-.58,center+.21),7,(.78,.87,1),.6),('Rim',(.08,.35,center+.48),11,(1,.89,.76),.45)]:
 bpy.ops.object.light_add(type='AREA',location=pos);o=bpy.context.object;o.name=label;o.data.energy=power;o.data.color=col;o.data.shape='DISK';o.data.size=size;o.rotation_euler=(Vector((0,-.04,center))-o.location).to_track_quat('-Z','Y').to_euler()
bpy.ops.object.camera_add(location=(0,-1.3,center+.02));cam=bpy.context.object;scene.camera=cam;cam.data.type='ORTHO';cam.data.ortho_scale=.47
scene.render.engine='CYCLES';scene.cycles.samples=24;scene.cycles.use_denoising=False;scene.render.resolution_x=480;scene.render.resolution_y=600;scene.render.resolution_percentage=100;scene.render.image_settings.file_format='PNG';scene.view_settings.view_transform='AgX';scene.view_settings.look='AgX - Medium High Contrast';scene.render.film_transparent=False
poses=[('front',0,0,0,0),('quarter',27,0,0,0)] if not full else [('front',0,0,0,0),('quarter',27,0,0,0),('blink',0,1,0,0),('speak',0,0,.7,9)]
if mode=='baseline':poses=poses[:1]
for label,angle,bl,aa,turn in poses:
 for o in bpy.data.objects:
  if o.type=='MESH' and o.data.shape_keys:
   for k in o.data.shape_keys.key_blocks:
    if k.name=='eyeBlink':k.value=bl
    elif k.name=='viseme_AA':k.value=aa
 head.rotation_quaternion=Quaternion((0,1,0),math.radians(turn));cam.location=(1.25*math.sin(math.radians(angle)),-1.25*math.cos(math.radians(angle)),center+.02);cam.rotation_euler=(Vector((0,-.06,center))-cam.location).to_track_quat('-Z','Y').to_euler();scene.render.filepath=str(OUT/f'{name}-{mode}-{label}.png');bpy.ops.render.render(write_still=True)
