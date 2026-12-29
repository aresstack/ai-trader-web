"""Prepare original portrait-based textures and curved hair surface samples."""
from pathlib import Path
import numpy as np
from PIL import Image,ImageDraw,ImageFilter
from scipy.ndimage import binary_dilation,binary_closing,binary_fill_holes,gaussian_filter,distance_transform_edt,map_coordinates,label
from scipy.spatial import Delaunay
D=Path(__file__).parent
SPEC={
'politik':{'cx':407.5,'cy':262,'sx':1540.,'sy':1530.,'ez':.6729,'yc':-.066,'zcenter':.687,'radiusz':.125,'ry':.111,'poly':[(200,250),(210,224),(205,206),(215,181),(211,166),(232,151),(242,134),(253,117),(269,100),(292,98),(315,88),(334,76),(353,63),(373,54),(393,51),(412,53),(434,61),(455,77),(471,95),(486,99),(506,107),(525,121),(537,141),(533,160),(547,179),(561,197),(557,220),(548,237),(560,250),(555,270),(539,289),(530,311),(523,330),(512,347),(510,325),(510,294),(505,268),(499,247),(493,222),(480,196),(464,175),(445,163),(423,157),(406,156),(390,155),(374,159),(355,168),(342,185),(330,206),(315,226),(305,249),(296,273),(290,289),(283,281),(271,271),(261,276),(254,290),(257,309),(267,324),(275,345),(283,358),(285,374),(307,399),(283,392),(265,374),(254,355),(249,335),(236,317),(226,300),(211,277)]},
'handel':{'cx':366,'cy':258.5,'sx':1660.,'sy':1530.,'ez':.8093,'yc':-.059,'zcenter':.822,'radiusz':.125,'ry':.107,'poly':[(218,183),(216,165),(225,145),(233,126),(246,109),(265,94),(280,80),(302,73),(325,64),(347,62),(366,64),(386,63),(405,69),(425,78),(442,81),(456,100),(469,108),(482,126),(493,148),(499,171),(495,192),(498,215),(493,237),(483,251),(481,278),(475,265),(471,241),(466,219),(464,199),(454,174),(442,153),(421,147),(397,144),(378,151),(355,151),(335,156),(311,162),(290,176),(277,186),(268,206),(259,226),(252,248),(246,278),(239,265),(229,252),(223,232),(220,210)]},
'forschung':{'cx':356.5,'cy':264.5,'sx':1660.,'sy':1530.,'ez':.6752,'yc':-.058,'zcenter':.688,'radiusz':.125,'ry':.110,'poly':[(150,202),(163,180),(185,164),(203,142),(217,132),(199,117),(225,120),(245,111),(263,91),(280,78),(302,66),(327,57),(352,60),(375,59),(400,66),(424,78),(441,101),(445,122),(468,131),(488,143),(504,159),(510,176),(520,197),(525,217),(518,236),(506,251),(491,254),(484,269),(475,280),(480,251),(473,230),(458,213),(444,190),(428,171),(407,154),(389,150),(371,154),(353,166),(333,190),(310,213),(287,239),(262,263),(242,283),(218,303),(201,318),(178,326),(151,327),(169,314),(168,298),(155,275),(150,253),(150,226),(147,215),(150,200),(173,176),(156,205),(158,230),(169,250),(167,270),(176,283),(181,305),(198,329),(205,351),(214,378),(237,402),(261,421),(277,433),(269,407),(254,383),(245,362),(243,345),(239,326),(231,314),(217,329),(205,340),(197,366),(201,391),(191,380),(181,359),(179,339),(168,332),(154,328),(145,322),(161,316),(170,310),(164,294),(150,274),(147,247)]}}
# Research silhouette is easier to define without a self-crossing side contour: outline and cut the face separately.
SPEC['forschung']['poly']=[(150,202),(163,180),(185,164),(203,142),(217,132),(199,117),(225,120),(245,111),(263,91),(280,78),(302,66),(327,57),(352,60),(375,59),(400,66),(424,78),(441,101),(445,122),(468,131),(488,143),(504,159),(510,176),(520,197),(525,217),(518,236),(506,251),(491,254),(484,269),(475,280),(480,251),(473,230),(458,213),(444,190),(428,171),(407,154),(389,150),(371,154),(353,166),(333,190),(310,213),(287,239),(262,263),(242,283),(218,303),(207,319),(205,339),(216,366),(242,397),(270,424),(277,432),(254,421),(234,407),(218,390),(201,369),(194,347),(193,376),(201,400),(187,389),(177,368),(176,342),(166,330),(149,328),(145,321),(162,318),(174,306),(164,290),(153,270),(146,248),(145,225)]

for name,s in SPEC.items():
 im=Image.open(D/'input'/f'{name}-portrait.png').convert('RGB');rgb=np.asarray(im).astype(np.float32)/255
 poly=Image.new('L',im.size,0);ImageDraw.Draw(poly).polygon(s['poly'],fill=255);pm=np.asarray(poly)>0
 # Exclude skin and coloured backdrop. Preserve dark highlights and fine strands from the original portrait.
 r,g,b=rgb[:,:,0],rgb[:,:,1],rgb[:,:,2];mx=rgb.max(2);mn=rgb.min(2)
 if name=='politik':allowed=(r-g<.145)&(g-b<.13)&(mx>.025)
 elif name=='handel':allowed=(np.abs(r-g)<.105)&(np.abs(g-b)<.105)&(mx<.48)
 else:allowed=(r-g<.13)&(g-b<.12)&(b-r<.10)&(mx<.65)
 m=pm&allowed;m=binary_closing(m,iterations=2);m=binary_fill_holes(m)&binary_dilation(pm,iterations=1)
 # Keep the main hair silhouette; remove isolated pixels at the eyebrows and backdrop.
 cc,n=label(m);counts=np.bincount(cc.ravel());counts[0]=0;m=cc==counts.argmax()
 # Extend nearest valid hair RGB into transparent pixels to prevent a coloured edge after filtering.
 _,idx=distance_transform_edt(~m,return_indices=True);clean=rgb[idx[0],idx[1]];alpha=(gaussian_filter(m.astype(np.float32),.58)>.43).astype(np.float32)
 tex=np.concatenate((clean,alpha[:,:,None]),axis=2);Image.fromarray(np.uint8(np.clip(tex,0,1)*255),'RGBA').save(D/'output'/f'{name}-hair-front.png')
 # A similar-tone side/back atlas with many longitudinal strands. This supplies volume behind the portrait-facing surface.
 W,H=768,512;rng=np.random.default_rng({'politik':41,'handel':42,'forschung':43}[name]);u,t=np.meshgrid(np.linspace(0,1,W),np.linspace(0,1,H));stripes=gaussian_filter(rng.normal(0,1,W),.8);stripes=(stripes-stripes.min())/(stripes.max()-stripes.min());shift=(np.sin(t*7+u*7)*9+np.sin(t*16+u*11)*4);fine=map_coordinates(stripes,[(u*(W-1)+shift)%W],order=1,mode='wrap');broad=.5+.5*np.sin(u*48+3*np.sin(t*8+9*u));lum=np.percentile(clean[m].mean(1),[15,65,90]);lo,mid,hi=lum;g0=np.clip(lo+(mid-lo)*fine+(hi-mid)*broad*.45,0,1);mean=np.median(clean[m],axis=0);tint=mean/(mean.mean()+1e-8);back=np.clip(g0[:,:,None]*tint,0,1);Image.fromarray(np.uint8(back*255)).save(D/'output'/f'{name}-hair-back.jpg',quality=92)
 # Triangulate a sparse pixel grid that follows the cutout. Export the original silhouette profile for the closed rear volume.
 md=binary_dilation(m,iterations=5);yy,xx=np.mgrid[0:724:5,0:724:5];sel=md[yy,xx];pts=np.column_stack((xx[sel],yy[sel])).astype(np.float32);tri=Delaunay(pts).simplices;cent=pts[tri].mean(1).astype(int);tri=tri[md[cent[:,1],cent[:,0]]];# remove long faces spanning face opening
 spans=np.ptp(pts[tri],axis=1);tri=tri[np.max(spans,axis=1)<17]
 rows=np.where(m.any(1))[0];left=np.array([np.where(m[z])[0][0] for z in rows],np.float64);right=np.array([np.where(m[z])[0][-1] for z in rows],np.float64);left=gaussian_filter(left,2);right=gaussian_filter(right,2)
 np.savez(D/'output'/f'{name}-hair.npz',pts=pts,tri=tri,rows=rows,left=left,right=right,params=np.array([s[k] for k in ('cx','cy','sx','sy','ez','yc','zcenter','radiusz','ry')]))
 print(name,'coverage',m.sum(),'verts',len(pts),'faces',len(tri),'bbox',(int(np.min(np.where(m)[1])),int(rows.min()),int(np.max(np.where(m)[1])),int(rows.max())))
