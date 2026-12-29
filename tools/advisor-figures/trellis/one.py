# Runs TRELLIS on one reference view and saves the thinned template with the colour of each point.
import os, sys, types, time
os.environ.setdefault('SPCONV_ALGO', 'native')
os.environ.setdefault('PYTORCH_CUDA_ALLOC_CONF', 'expandable_segments:True')
try:
    import kaolin  # noqa
except Exception:
    k = types.ModuleType('kaolin'); ku = types.ModuleType('kaolin.utils'); kt = types.ModuleType('kaolin.utils.testing')
    kt.check_tensor = lambda *a, **kw: True
    k.utils = ku; ku.testing = kt
    sys.modules.update({'kaolin': k, 'kaolin.utils': ku, 'kaolin.utils.testing': kt})
sys.path.insert(0, '/opt/trellis/TRELLIS')
try:
    from xformers.ops.fmha.dispatch import _set_use_fa3
    _set_use_fa3(False)
except Exception as e:
    print('fa3 switch', e)
import torch, numpy as np, trimesh, open3d as o3d
from PIL import Image
from scipy.spatial import cKDTree
from trellis.pipelines import TrellisImageTo3DPipeline

pipeline = TrellisImageTo3DPipeline.from_pretrained('microsoft/TRELLIS-image-large')
pipeline.cuda()
for job in sys.argv[1:]:
    name, picture = job.split('=')
    with torch.no_grad():
        result = pipeline.run(Image.open(picture), seed=1, formats=['mesh'])
    mesh = result['mesh'][0]
    v = mesh.vertices.detach().cpu().numpy(); f = mesh.faces.detach().cpu().numpy()
    attrs = mesh.vertex_attrs.detach().cpu().numpy()
    print(name, 'mesh', v.shape, f.shape, flush=True)
    m = o3d.geometry.TriangleMesh(o3d.utility.Vector3dVector(v.astype(np.float64)), o3d.utility.Vector3iVector(f.astype(np.int32)))
    m.remove_duplicated_vertices(); m.remove_degenerate_triangles()
    m = m.simplify_quadric_decimation(120000)
    m.remove_unreferenced_vertices()
    tv, tf = np.asarray(m.vertices), np.asarray(m.triangles)
    dist, hit = cKDTree(v).query(tv)
    colour = np.clip(attrs[hit, :3], 0, 1)
    out = f'/opt/trellis/vorlage/{name}-frontal-farbe.ply'
    trimesh.Trimesh(tv, tf, vertex_colors=(colour * 255).astype(np.uint8), process=False).export(out)
    print('saved', out, len(tv), len(tf), os.path.getsize(out), flush=True)
print('ALL DONE')
