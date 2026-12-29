"""Refine the three current AI Trader busts while preserving their inherited skinning and shape keys."""
from pathlib import Path
import math,sys,random,json
import numpy as np
import bpy,bmesh
from mathutils import Vector
from mathutils.bvhtree import BVHTree
from math import sin,cos,pi,sqrt,exp

D=Path(__file__).parent
OUT=D/'output'
NAME=sys.argv[sys.argv.index('--')+1] if '--' in sys.argv else 'politik'
PARAMS={'politik':(.6729,.034,.607,.050,.362), 'handel':(.8093,.033,.733,.055,.509),'forschung':(.6752,.033,.609,.048,.365)}
EZ,EX,MZ,NX,BOTTOM=PARAMS[NAME]
random.seed(867)
bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=str(D/'input'/f'{NAME}.glb'))
arm=bpy.data.objects['Figure'];body=bpy.data.objects['Body'];suit=bpy.data.objects['Suit'];oldhair=bpy.data.objects['Hair']
for o in list(bpy.data.objects):
 if o.name=='Icosphere':bpy.data.objects.remove(o,do_unlink=True)

def srgb(s):
 v=[int(s[i:i+2],16)/255 for i in [0,2,4]]
 return tuple(c/12.92 if c<=.04045 else ((c+.055)/1.055)**2.4 for c in v)+(1,)

def mat(name,color,rough=.65,texture=None,alpha=False,metal=0):
 m=bpy.data.materials.new(name);m.use_nodes=True;m.diffuse_color=srgb(color);m.use_backface_culling=False
 n=m.node_tree.nodes;p=n.get('Principled BSDF');p.inputs['Base Color'].default_value=srgb(color);p.inputs['Roughness'].default_value=rough;p.inputs['Metallic'].default_value=metal
 if texture:
  t=n.new('ShaderNodeTexImage');t.image=bpy.data.images.load(str(texture),check_existing=True);t.image.pack();m.node_tree.links.new(t.outputs['Color'],p.inputs['Base Color'])
  if alpha:
   cut=n.new('ShaderNodeMath');cut.operation='ROUND';m.node_tree.links.new(t.outputs['Alpha'],cut.inputs[0]);m.node_tree.links.new(cut.outputs[0],p.inputs['Alpha'])
 return m

def textured_cloth(name,color,kind):
 m=mat(name,color,.80);N=512;iy,ix=np.mgrid[0:N,0:N];r=np.random.default_rng(42);c=np.array(srgb(color)[:3]);
 if kind=='knit':variation=.10*np.cos(ix*pi/4)+.034*np.sin(iy*pi/2)*np.cos(ix*pi/2)+r.normal(0,.028,(N,N))
 elif kind=='lining':variation=.018*np.sin(ix*pi/2)*np.sin(iy*pi/2)+r.normal(0,.013,(N,N))
 else:variation=.045*np.sin(ix*pi/2)*np.cos(iy*pi/2)+.025*np.sin((ix+iy)*pi/2)+r.normal(0,.016,(N,N))
 v=np.ones((N,N,4),dtype=np.float32);v[:,:,:3]=np.clip(c*(1+variation[:,:,None]),0,1);im=bpy.data.images.new(name+' texture',width=N,height=N,alpha=False);im.pixels.foreach_set(v.ravel());im.pack();n=m.node_tree.nodes.new('ShaderNodeTexImage');n.image=im;m.node_tree.links.new(n.outputs['Color'],m.node_tree.nodes.get('Principled BSDF').inputs['Base Color']);return m

def mesh(name,verts,faces,material,uvs=None,bone='Root',material_indices=None):
 d=bpy.data.meshes.new(name);d.from_pydata(verts,[],faces);d.update();o=bpy.data.objects.new(name,d);bpy.context.collection.objects.link(o)
 for m in material if isinstance(material,list) else [material]:d.materials.append(m)
 for i,p in enumerate(d.polygons):
  p.use_smooth=True
  if material_indices:p.material_index=material_indices[i]
 if uvs:
  uv=d.uv_layers.new(name='SurfaceUV')
  for l in d.loops:uv.data[l.index].uv=uvs[l.vertex_index]
 o.parent=arm
 g=o.vertex_groups.new(name=bone);g.add(list(range(len(d.vertices))),1,'REPLACE');mod=o.modifiers.new('Armature','ARMATURE');mod.object=arm;return o

def thickness(o,amount):
 m=o.modifiers.new('Cloth thickness','SOLIDIFY');m.thickness=amount;m.offset=-1;bpy.context.view_layer.objects.active=o;bpy.ops.object.modifier_move_up(modifier=m.name);bpy.ops.object.modifier_apply(modifier=m.name)

def bvh_for(o):return BVHTree.FromPolygons([o.matrix_world@v.co for v in o.data.vertices],[list(p.vertices) for p in o.data.polygons],all_triangles=False)
bodytree=bvh_for(body);suittree=bvh_for(suit)

def front_y(tree,x,z,fallback):
 hit,n,idx,dist=tree.ray_cast(Vector((x,-.4,z)),Vector((0,1,0)),.8)
 return hit.y if hit is not None else fallback

def spline(points,n=55):
 out=[];P=[Vector(p) for p in points]
 for i in range(n):
  s=i/(n-1)*(len(P)-1);k=min(len(P)-2,int(s));t=s-k;a,b,c,d=P[max(0,k-1)],P[k],P[k+1],P[min(len(P)-1,k+2)];out.append(.5*((2*b)+(-a+c)*t+(2*a-5*b+4*c-d)*t*t+(-a+3*b-3*c+d)*t*t*t))
 return out

def ribbon(name,points,widths,depth,material,steps=22,n=55):
 P=spline(points,n);v=[];f=[];uv=[]
 for i,p in enumerate(P):
  t=i/(len(P)-1);tan=(P[min(i+1,len(P)-1)]-P[max(i-1,0)]).normalized();normal=Vector((p.x*.5,-1,.10)).normalized();side=tan.cross(normal).normalized();normal=side.cross(tan).normalized();u=t*(len(widths)-1);k=min(len(widths)-2,int(u));w=widths[k]*(1-(u-k))+widths[k+1]*(u-k)
  for j in range(steps+1):
   q=2*j/steps-1;pleat=depth*(.55*cos(q*pi)+.31*cos(2*pi*q+.6*sin(4*pi*t))+.14*cos(3*pi*q-t*3));pleat+=.0012*sin(t*20+q*4)*cos(q*pi/2);v.append(tuple(p+side*(w*q)+normal*pleat));uv.append((t*3,(q+1)/2))
 for i in range(n-1):
  for j in range(steps):a=i*(steps+1)+j;b=a+steps+1;f.append((a,b,b+1,a+1))
 o=mesh(name,v,f,material,uv);thickness(o,.0016);return o

# Build a photo-derived, curved hair surface rather than a flat billboard.
# Conform the inner hairline to the existing skull and construct a rear volume matching the silhouette.
h=np.load(OUT/f'{NAME}-hair.npz');pts=h['pts'];tri=h['tri'];rows=h['rows'];left=h['left'];right=h['right'];cx,cy,sx,sy,ez,yc,zc,rz,ry=h['params'];
frontmat=mat('Hair | swept strands', '605a55',.67,OUT/f'{NAME}-hair-front.png',alpha=True);backmat=mat('Hair | crown and nape','4d4642',.65,OUT/f'{NAME}-hair-back.jpg')
for material in [frontmat,backmat]:material.node_tree.nodes.get('Principled BSDF').inputs['Specular IOR Level'].default_value=.22
# Preserve the original back hair as a foundation only where the new crown does not extend.
# Replace the original hair mesh with a continuous rear shell, backed by the existing skull geometry.
bpy.data.objects.remove(oldhair,do_unlink=True)
def hair_surface(px,py):
 x=float((px-cx)/sx);z=float(ez+(cy-py)/sy);l=float((np.interp(py,rows,left)-cx)/sx);r=float((np.interp(py,rows,right)-cx)/sx);mid=(l+r)/2;half=max(.028,(r-l)/2)
 if half<.07:mid=0;half=.093
 xi=(x-mid)/half;zeta=(z-zc)/rz;depth=ry*sqrt(max(.025,1-zeta*zeta))*sqrt(max(.025,1-xi*xi));y=yc-depth
 if NAME=='handel':y-=.0038*(.5+.5*cos(0.10*px+0.12*py+1.6*sin(.09*px)))*max(0,min(1,(z-EZ)/.1))
 else:y-=.0030*(.5+.5*cos(.055*px+.08*py+1.3*sin(.04*px)))
 return x,min(y,front_y(bodytree,x,z,1.0)-.0026),z
v=[];uv=[];f=[]
for px,py in pts:
 v.append(hair_surface(px,py));uv.append((float(px/723),float(1-py/723)))
for a,b,c in tri:
 # The image grid's Y axis points down; reverse the actual face normal toward -Y.
 if (pts[b,0]-pts[a,0])*(pts[c,1]-pts[a,1])-(pts[b,1]-pts[a,1])*(pts[c,0]-pts[a,0])>0:f.append((int(c),int(b),int(a)))
 else:f.append((int(a),int(b),int(c)))
mesh('HairFront',v,f,frontmat,uv,bone='HeadPivot')
# A closed three-dimensional scalp at the rear; project a coherent silhouette onto a rounded volume.
M=94;N=62;v=[];f=[];uv=[];top=float(rows.min());end=float(rows.max());nape={'politik':.603,'handel':.756,'forschung':.590}[NAME]
for j in range(N+1):
 t=j/N;z=float(ez+(cy-top)/sy)*(1-t)+nape*t;py=float(cy-(z-ez)*sy);l=float((np.interp(py,rows,left)-cx)/sx);r=float((np.interp(py,rows,right)-cx)/sx);zeta=(z-zc)/rz;hh=.087*sqrt(max(.01,1-zeta*zeta));mid=(l+r)/2;half=(r-l)/2
 if half<.060 and t>.24:l=min(l,-hh);r=max(r,hh);mid=(l+r)/2;half=(r-l)/2
 half=max(.001,half);backdepth=(.105 if NAME!='handel' else .116)*sqrt(max(.016,1-zeta*zeta))
 # Bring the crown to the visible hair edge rather than ending it on the middle plane of the skull.
 # The overlapping seam is curved near the temples and runs behind the alpha-cutout surface.
 front_l=hair_surface(float(np.interp(py,rows,left)),py)[1]
 front_r=hair_surface(float(np.interp(py,rows,right)),py)[1]
 if py>end:front_l=front_r=yc-.010
 for i in range(M+1):
  a=-pi/2+pi*i/M;wave=.0018*sin(12*a+9*t)*sin(pi*t)**.6;q=sin(a);x=mid+(half-.0018+wave)*q
  seam=(front_l*(1-q)+front_r*(1+q))*.5+.0025
  c=cos(a);y=seam*(1-c)+ (yc+backdepth)*c + wave*c
  v.append((x,y,z));uv.append((i/M,1-t))
for j in range(N):
 for i in range(M):a=j*(M+1)+i;b=a+M+1;f.append((a,a+1,b+1,b))
mesh('HairCrownAndNape',v,f,backmat,uv,bone='HeadPivot')

# Preserve inherited facial expressions; relax the squint in the neutral face without altering the closed blink target.
for o in [body,bpy.data.objects.get('Lashes')]:
 if not o or not o.data.shape_keys:continue
 for k in o.data.shape_keys.key_blocks:
  if k.name=='eyeBlink':continue
  for p in k.data:
   x,y,z=p.co;w=exp(-((abs(x)-EX)/.018)**4-((z-EZ)/.014)**4)*max(0,min(1,(-y-.108)/.022));p.co.z+=w*.38*(z-EZ)
# Reduce flat eye glare and retain the brown iris atlas.
eye=bpy.data.materials.get('Eyes')
if eye:eye.node_tree.nodes.get('Principled BSDF').inputs['Roughness'].default_value=.26
skin=bpy.data.materials.get('Skin');skin.node_tree.nodes.get('Principled BSDF').inputs['Roughness'].default_value=.65
# Keep the oral cavity inside the lips and behind the actual teeth.
mb=bpy.data.objects.get('MouthBack')
if mb:
 pivot=Vector((0,-.091,MZ));
 for p in mb.data.vertices:
  q=p.co-pivot;p.co=pivot+Vector((q.x*.74,q.y*.90,q.z*.67))

# Smooth the open cut garment boundaries without changing the UV coordinates or removing skin weights.
bm=bmesh.new();bm.from_mesh(suit.data);boundary={w for e in bm.edges if e.is_boundary for w in e.verts}
for _ in range(3):
 updates={}
 for w in boundary:
  ns=[e.other_vert(w).co.copy() for e in w.link_edges if e.is_boundary]
  if len(ns)==2:updates[w]=w.co*.6+(ns[0]+ns[1])*.2
 for w,p in updates.items():w.co=p
bm.to_mesh(suit.data);bm.free()
# Add subtle woven detail to the existing suit texture and retain its tailoring and UVs.
sm=bpy.data.materials.get('Suit');sm.node_tree.nodes.get('Principled BSDF').inputs['Roughness'].default_value=.85
for n in sm.node_tree.nodes:
 if n.type=='TEX_IMAGE':
  im=n.image;w,hh=im.size;arr=np.empty(len(im.pixels),dtype=np.float32);im.pixels.foreach_get(arr);arr=arr.reshape(hh,w,4);iy,ix=np.mgrid[:hh,:w];weave=.035*np.sin(ix*pi/2)*np.cos(iy*pi/2)+.012*np.cos((ix+iy)*pi/2);arr[:,:,:3]=np.clip(arr[:,:,:3]*(1+weave[:,:,None]),0,1);im.pixels.foreach_set(arr.ravel());im.pack()

# Sew each advisor's clothing to match its own portrait silhouette.
def panel(name,mat,xwidth,top_z,bottom,width_end,yoffset=.004):
 U=38;V=38;verts=[];faces=[];uv=[]
 for j in range(V+1):
  t=j/V;w=xwidth*(1-t)+width_end*t
  for i in range(U+1):
   u=2*i/U-1;x=w*u;z=(top_z+.024*u*u)*(1-t)+bottom*t;y=front_y(suittree,x,z,-.11)-yoffset;verts.append((x,y,z));uv.append((i/U*2,t*2))
 for j in range(V):
  for i in range(U):a=j*(U+1)+i;b=a+U+1;faces.append((a,a+1,b+1,b))
 o=mesh(name,verts,faces,mat,uv);thickness(o,.0015);return o

if NAME=='politik':
 for n in ['Scarf','ScarfLower','ScarfEndA','ScarfEndB']:
  o=bpy.data.objects.get(n)
  if o:bpy.data.objects.remove(o,do_unlink=True)
 cloth=textured_cloth('Scarf | amber wool','bf872f','wool');shade=textured_cloth('Scarf | inner weave','926021','wool')
 # A low drape crossing the torso with asymmetric folds. The high sides wrap the actual neck.
 U=96;W=22;v=[];f=[];uv=[]
 for i in range(U+1):
  a=-pi+2*pi*i/U;c=cos(a);s=sin(a);front=max(0,c);top=.558+.035*(1-front)+.005*s;bottom=.508+.037*(1-front)
  for j in range(W+1):
   t=j/W;z=top*(1-t)+bottom*t;fold=.0045*sin(2*pi*t+.5*sin(a))+.0015*sin(4*pi*t+2*a);v.append(((.060+.018*t+fold)*s,-.052-(.079+.029*t+fold)*c,z));uv.append((i/U*3,t))
 for i in range(U):
  for j in range(W):a=i*(W+1)+j;b=a+W+1;f.append((a,b,b+1,a+1))
 o=mesh('ScarfNeckWrap',v,f,shade,uv);thickness(o,.0016)
 ribbon('ScarfLeftDrape',[(-.060,-.035,.590),(-.072,-.092,.570),(-.072,-.135,.542),(-.036,-.170,.51),(.008,-.190,.48),(.055,-.192,.437),(.079,-.149,.365)],[.016,.020,.025,.030,.031,.028,.026],.010,cloth)
 ribbon('ScarfRightDrape',[(.052,-.030,.587),(.069,-.095,.56),(.069,-.146,.52),(.055,-.169,.482),(.041,-.165,.428),(.010,-.145,.365)],[.014,.021,.024,.026,.023,.022],.008,cloth)
 ribbon('ScarfDiagonalFold',[(-.055,-.132,.55),(-.036,-.168,.52),(-.001,-.185,.49),(.041,-.196,.454),(.070,-.178,.420),(.057,-.159,.37)],[.020,.028,.032,.030,.025,.020],.008,cloth)
 # Cover small discontinuities in the inherited clipped neck while keeping the front neckline low.
 inner=textured_cloth('Scarf | folded inner edge','a8722d','lining')
 ribbon('ScarfInnerFold',[(-.055,-.113,.579),(-.045,-.136,.57),(-.014,-.145,.555),(.021,-.141,.555),(.051,-.122,.579)],[.015,.017,.017,.017,.015],.004,inner,steps=15,n=40)
elif NAME=='handel':
 knit=textured_cloth('Crewneck | oat heather knit','c3b9ab','knit');rib=textured_cloth('Crewneck | ribbed binding','a99f91','knit')
 panel('CrewneckPullover',knit,.063,.656,BOTTOM-.008,.095,.012)
 # Wrap the collar around the throat, with a lowered rounded front neckline.
 U=92;W=16;v=[];f=[];uv=[]
 for i in range(U+1):
  a=-pi+2*pi*i/U;c=cos(a);s=sin(a);front=max(0,c);top=.692-.037*front;bt=top-.015
  for j in range(W+1):
   t=j/W;ribbing=.0010*cos(i*2*pi/4)*sin(pi*t);x=(.054+.005*t+ribbing)*s;y=-.046-(.085+.018*t+ribbing)*c;z=top*(1-t)+bt*t;v.append((x,y,z));uv.append((i/U*4,t))
 for i in range(U):
  for j in range(W):a=i*(W+1)+j;b=a+W+1;f.append((a,b,b+1,a+1))
 o=mesh('KnittedCrewneckBinding',v,f,rib,uv);thickness(o,.0014)
 # Remove inherited shirt and tie in the central area, leaving blazer lapels untouched.
 # The panel was fitted against the intact surface before trimming the hidden polygons.
 bm=bmesh.new();bm.from_mesh(suit.data);cut=[]
 for q in bm.faces:
  c=q.calc_center_median();x,y,z=c
  if y<-.03 and z>.65 and abs(x)<.041:cut.append(q)
 bmesh.ops.delete(bm,geom=cut,context='FACES');bm.to_mesh(suit.data);bm.free()
else:
 navy=textured_cloth('Technical jacket | midnight navy','27354b','wool');lining=textured_cloth('Raised collar | teal lining','648d8b','lining');seam=mat('Zipper | dark gunmetal','354c55',.42,metal=.35);pull=mat('Zipper | brushed metal','7b898d',.38,metal=.5)
 panel('TechnicalJacketFront',navy,.073,.532,BOTTOM-.006,.103,.007)
 # Standing collar with a front slit, lined independently on the inside.
 U=100;W=22;v=[];f=[];uv=[];vi=[];fi=[]
 for i in range(U+1):
  a=.60+(2*pi-1.20)*i/U;c=cos(a);s=sin(a);nearfront=max(0,c);upper=.599-.037*nearfront+.004*abs(s);lower=.528-.010*nearfront
  for j in range(W+1):
   t=j/W;z=lower*(1-t)+upper*t;rx=.067+.023*t;ry=.078+.024*t;x=rx*s;y=-.052-ry*c;v.append((x,y,z));vi.append(((rx-.003)*s,-.052-(ry-.003)*c,z-.001));uv.append((i/U*2,t))
 for i in range(U):
  for j in range(W):a=i*(W+1)+j;b=a+W+1;f.append((a,b,b+1,a+1));fi.append((a,a+1,b+1,b))
 outer=mesh('StandCollarOuter',v,f,navy,uv);thickness(outer,.0017);inner=mesh('StandCollarLining',vi,fi,lining,uv);thickness(inner,.001)
 # Raised zipper piping follows the lapel opening; use a continuous rib and individual teeth, not a painted line.
 ribbon('ZipperLeft',[(-.05,-.135,.563),(-.038,-.153,.531),(-.022,-.164,.484),(-.008,-.167,.433),(-.005,-.165,BOTTOM)],[.005,.004,.003,.003,.003],.0018,seam,steps=8,n=34)
 ribbon('ZipperRight',[(.05,-.135,.563),(.038,-.153,.531),(.022,-.164,.484),(.008,-.167,.433),(.005,-.165,BOTTOM)],[.005,.004,.003,.003,.003],.0018,seam,steps=8,n=34)
 # Cut the old exposed shirt collar in the neckline.
 bm=bmesh.new();bm.from_mesh(suit.data);cut=[]
 for q in bm.faces:
  x,y,z=q.calc_center_median()
  if y<-.03 and z>.533 and abs(x)<.045:cut.append(q)
 bmesh.ops.delete(bm,geom=cut,context='FACES');bm.to_mesh(suit.data);bm.free()

# Close the outer arm cutouts using the garment's own boundary and diffuse material.
# Preserve the bottom opening, which sits below the viewport.
bm=bmesh.new();bm.from_mesh(suit.data)
edges=[e for e in bm.edges if e.is_boundary]
while edges:
 seed=edges.pop();component=[seed];seen=set(seed.verts);changed=True
 while changed:
  changed=False
  for e in edges[:]:
   if any(v in seen for v in e.verts):
    edges.remove(e);component.append(e);seen.update(e.verts);changed=True
 if len(component)<4:continue
 if all(abs(v.co.x)>.075 for v in seen) and max(v.co.z for v in seen)>BOTTOM+.07:
  newfaces=bmesh.ops.holes_fill(bm,edges=component,sides=0).get('faces',[])
  for face in newfaces:face.material_index=0;face.smooth=True
bm.to_mesh(suit.data);bm.free()

# Keep all original shape names and the original armature contract. Do not export sparse morph accessors.
for o in bpy.data.objects:
 if o.type=='MESH':
  for p in o.data.polygons:p.use_smooth=True
for im in bpy.data.images:
 if im.size[0] and not im.packed_file:
  try:im.pack()
  except RuntimeError:pass
bpy.ops.wm.save_as_mainfile(filepath=str(OUT/f'{NAME}.blend'),compress=True)
bpy.ops.export_scene.gltf(filepath=str(OUT/f'{NAME}.glb'),export_format='GLB',export_animations=False,export_morph=True,export_morph_normal=True,export_try_sparse_sk=False,export_yup=True)
