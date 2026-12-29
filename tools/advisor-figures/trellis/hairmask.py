# Cuts the hair out of a frontal reference view: everything else becomes see-through.
import sys
import numpy as np
from PIL import Image
from scipy import ndimage
src, dst, below = sys.argv[1], sys.argv[2], float(sys.argv[3])
im = np.asarray(Image.open(src).convert('RGB')).astype(np.float32) / 255
h, w = im.shape[:2]
edge = np.concatenate([im[0], im[-1], im[:, 0], im[:, -1]])
ground = np.median(edge[edge.mean(axis=1) > 0.6], axis=0)
like = np.abs(im - ground).max(axis=2) < 0.07
lab, _ = ndimage.label(like)
border = np.unique(np.concatenate([lab[0], lab[-1], lab[:, 0], lab[:, -1]]))
back = np.isin(lab, border[border > 0])
share = im / np.maximum(im.sum(axis=2, keepdims=True), 1e-3)
warm = (share[..., 0] > 0.375) & (im.max(axis=2) > 0.25)
hair = ~back & ~warm
hair[int(below * h):] = False
hair = ndimage.binary_opening(hair, iterations=2)
lab, n = ndimage.label(hair)
sizes = ndimage.sum(hair, lab, range(1, n + 1))
hair = lab == (1 + int(np.argmax(sizes)))
hair = ndimage.binary_closing(hair, iterations=3)
alpha = ndimage.gaussian_filter(hair.astype(np.float32), 1.0)
out = np.dstack([im, alpha])
Image.fromarray((out * 255).astype(np.uint8), 'RGBA').save(dst)
