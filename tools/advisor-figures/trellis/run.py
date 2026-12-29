# Runs TRELLIS (microsoft/TRELLIS-image-large) on reference views and saves only the generated mesh as PLY:
#   ATTN_BACKEND=sdpa SPARSE_ATTN_BACKEND=xformers python run.py <name> <out folder> <picture> [<picture> ...]
# One picture gives the template from that view, several pictures the one from all views together.
# TRELLIS_HOME names the clone of github.com/microsoft/TRELLIS (default: ./TRELLIS).
import os, sys, types, time
os.environ.setdefault('ATTN_BACKEND', 'xformers')
os.environ.setdefault('SPCONV_ALGO', 'native')
os.environ.setdefault('PYTORCH_CUDA_ALLOC_CONF', 'expandable_segments:True')
# The mesh extraction only takes a small check from kaolin; stand in for it.
try:
    import kaolin  # noqa
except Exception:
    k = types.ModuleType('kaolin'); ku = types.ModuleType('kaolin.utils'); kt = types.ModuleType('kaolin.utils.testing')
    kt.check_tensor = lambda *a, **kw: True
    k.utils = ku; ku.testing = kt
    sys.modules.update({'kaolin': k, 'kaolin.utils': ku, 'kaolin.utils.testing': kt})
sys.path.insert(0, os.environ.get('TRELLIS_HOME', 'TRELLIS'))
try:
    # This kernel of xformers fails on the newest cards ("CUDA error: invalid argument").
    from xformers.ops.fmha.dispatch import _set_use_fa3
    _set_use_fa3(False)
except Exception as e:
    print('fa3 switch', e)
import torch, numpy as np, trimesh
from PIL import Image
from trellis.pipelines import TrellisImageTo3DPipeline

name, out, images = sys.argv[1], sys.argv[2], sys.argv[3:]
t = time.time()
pipeline = TrellisImageTo3DPipeline.from_pretrained('microsoft/TRELLIS-image-large')
pipeline.cuda()
print('loaded', round(time.time() - t), 's', flush=True)
pictures = [Image.open(p) for p in images]
with torch.no_grad():
    if len(pictures) == 1:
        result = pipeline.run(pictures[0], seed=1, formats=['mesh'])
    else:
        result = pipeline.run_multi_image(pictures, seed=1, formats=['mesh'])
mesh = result['mesh'][0]
v = mesh.vertices.detach().cpu().numpy(); f = mesh.faces.detach().cpu().numpy()
colour = np.clip(mesh.vertex_attrs.detach().cpu().numpy()[:, :3], 0, 1)
print('mesh', v.shape, f.shape, 'after', round(time.time() - t), 's', 'peak GB', round(torch.cuda.max_memory_allocated() / 2**30, 1), flush=True)
os.makedirs(out, exist_ok=True)
trimesh.Trimesh(v, f, vertex_colors=(colour * 255).astype(np.uint8), process=False).export(f'{out}/{name}.ply')
print('saved', f'{out}/{name}.ply')
