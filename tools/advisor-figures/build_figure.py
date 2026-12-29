"""Builds an advisor's figure from MakeHuman's CC0 base mesh, shapes and parts, and writes it as a glTF file.

Usage: python build_figure.py <recipe.py> <out.glb>
"""
import importlib.util
import os
import sys

import bpy
import numpy as np
from PIL import Image

import mh

HERE = os.path.dirname(os.path.abspath(__file__))
WORK = os.environ.get('AVATAR_WORK', os.path.join(HERE, 'work'))
DATA = os.path.join(WORK, 'src/mpfb2-master/src/mpfb/data')
PACKS = os.path.join(WORK, 'packs/x')
TARGETS = os.path.join(DATA, 'targets')
UNIT = 0.1  # MakeHuman counts in decimetres
# STAGE=head builds the bare head in grey; STAGE=clay the whole figure in grey.
STAGE = os.environ.get('STAGE', '')
CLAY = STAGE in ('head', 'clay', 'shell')
# STAGE=shell: the animatable face inside the template's hair and clothes, in grey; STAGE=figure: the same in colour.
SHELL = STAGE in ('shell', 'figure')
TEETH_NARROW = 0.0
TEETH_SHIFT = (0.0, 0.0, 0.0)     # set from the recipe: moves the teeth, in eye distances (right, up, forward)
FITTED = {}
# How the template's skin is told by colour; the recipe may adjust it (TEMPLATE_SKIN).
SKIN_BY_COLOUR = {}
# The faces of the base that are the inside of the mouth, once known (the shell stages work them out).
INNER_FACES = None


def load_recipe(path):
    spec = importlib.util.spec_from_file_location('recipe', path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def target(name, count):
    for folder in (TARGETS, os.path.join(PACKS, 'faceunits01/targets'), os.path.join(PACKS, 'visemes02/targets')):
        for ending in ('.target.gz', '.target'):
            path = os.path.join(folder, name + ending)
            if os.path.exists(path):
                return mh.read_target(path, count)
    raise FileNotFoundError(name)


def smoothstep(low, high, value):
    t = np.clip((value - low) / (high - low), 0, 1)
    return t * t * (3 - 2 * t)


def to_blender(points):
    """MakeHuman: y up, z to the front. Blender: z up, -y to the front."""
    return np.stack([points[:, 0], -points[:, 2], points[:, 1]], axis=1) * UNIT


def prepare_texture(source, name, out_dir, size, tint=None, keep_alpha=False, adjust=None):
    image = Image.open(source).convert('RGBA')
    if max(image.size) > size:
        image = image.resize((size, size), Image.LANCZOS)
    if tint or adjust:
        pixels = np.asarray(image).astype(np.float32) / 255
        rgb = pixels[:, :, :3]
        if tint:
            grey = rgb.mean(axis=2, keepdims=True)
            grey = np.clip((grey - tint.get('black', 0)) / max(1e-6, tint.get('white', 1) - tint.get('black', 0)), 0, 1)
            grey = grey ** tint.get('gamma', 1.0)
            dark = np.array(tint['dark'])
            light = np.array(tint['light'])
            rgb = dark + (light - dark) * grey
        if adjust:
            rgb = adjust(rgb)
        pixels = np.concatenate([np.clip(rgb, 0, 1), pixels[:, :, 3:]], axis=2)
        image = Image.fromarray((pixels * 255 + 0.5).astype(np.uint8), 'RGBA')
    if keep_alpha:
        path = os.path.join(out_dir, name + '.png')
        image.save(path)
    else:
        path = os.path.join(out_dir, name + '.jpg')
        image.convert('RGB').save(path, quality=90)
    return path


def material(name, texture=None, colour=(0.8, 0.8, 0.8), roughness=0.6, alpha=None, metallic=0.0, two_sided=False,
             normal=None, vertex_colours=False):
    if CLAY:
        # Form only: everything in one grey, like a sculpture.
        if name in ('Eyes', 'Teeth') and SHELL:
            pass                             # eyes and teeth keep their picture: blank, they read as holes and lumps
        else:
            texture = None
        normal, alpha, metallic, roughness = None, None, 0.0, 0.75
        colour = (0.30, 0.295, 0.285) if name != 'Eyes' else (0.16, 0.16, 0.16)
        if name in ('MouthInside', 'MouthBack'):
            colour = (0.03, 0.02, 0.02)
        if os.environ.get('TELL_APART') and name == 'Shell':
            colour = (0.45, 0.20, 0.15)      # shows which surface is the template's
    mat = bpy.data.materials.new(name)
    mat.use_nodes = True
    mat.use_backface_culling = not two_sided
    nodes = mat.node_tree.nodes
    links = mat.node_tree.links
    shader = nodes['Principled BSDF']
    shader.inputs['Roughness'].default_value = roughness
    shader.inputs['Metallic'].default_value = metallic
    shader.inputs['Base Color'].default_value = (*colour, 1)
    if vertex_colours:
        shader.inputs['Base Color'].default_value = (1, 1, 1, 1)
        paint = nodes.new('ShaderNodeVertexColor')
        paint.layer_name = 'Col'
        links.new(paint.outputs['Color'], shader.inputs['Base Color'])
    if texture:
        image = nodes.new('ShaderNodeTexImage')
        image.image = bpy.data.images.load(texture)
        links.new(image.outputs['Color'], shader.inputs['Base Color'])
        if vertex_colours:
            # Picture times point colour: the exporter writes both.
            both = nodes.new('ShaderNodeMix')
            both.data_type, both.blend_type = 'RGBA', 'MULTIPLY'
            both.inputs['Factor'].default_value = 1.0
            links.new(image.outputs['Color'], both.inputs['A'])
            links.new(paint.outputs['Color'], both.inputs['B'])
            links.new(both.outputs['Result'], shader.inputs['Base Color'])
        if alpha == 'cut':
            # The exporter writes a clipped alpha (MASK) for exactly this node setup.
            cut = nodes.new('ShaderNodeMath')
            cut.operation = 'ROUND'
            links.new(image.outputs['Alpha'], cut.inputs[0])
            links.new(cut.outputs[0], shader.inputs['Alpha'])
        elif alpha == 'blend':
            links.new(image.outputs['Alpha'], shader.inputs['Alpha'])
    if normal:
        image = nodes.new('ShaderNodeTexImage')
        image.image = bpy.data.images.load(normal)
        image.image.colorspace_settings.name = 'Non-Color'
        bump = nodes.new('ShaderNodeNormalMap')
        links.new(image.outputs['Color'], bump.inputs['Color'])
        links.new(bump.outputs['Normal'], shader.inputs['Normal'])
    return mat


def bake_portrait(skin_path, shape, faces, uvs, face_uvs, eyes, mouth, spec, out_dir):
    """Lays a portrait from the front onto the face and bakes it into the skin picture.

    The portrait is fitted at the eyes and the mouth; it counts where the skin faces the viewer and fades out
    towards the sides, the neck and the hair. The rest of the skin takes over the portrait's skin tone.
    """
    from PIL import ImageFilter, ImageDraw
    skin = np.asarray(Image.open(skin_path).convert('RGB')).astype(np.float32) / 255
    size = skin.shape[0]
    picture = Image.open(spec['image']).convert('RGB')
    # Eyes are parts of their own; on the lids only skin may be painted.
    blurred = picture.filter(ImageFilter.GaussianBlur(14))
    if spec.get('thin_lines_out'):
        # Painted spectacle rims: thin dark lines round the eyes give way to what lies beside them.
        from scipy import ndimage
        raw = np.asarray(picture).astype(np.float32) / 255
        calm = ndimage.median_filter(raw, size=(spec['thin_lines_out'], spec['thin_lines_out'], 1))
        (ax, ay), (bx, by) = spec['eyes']
        reach = abs(ax - bx)
        yy, xx = np.mgrid[:raw.shape[0], :raw.shape[1]]
        near = (np.abs(yy - (ay + by) / 2) < 0.75 * reach) & (np.abs(xx - (ax + bx) / 2) < 1.7 * reach)
        thin = near & (raw.mean(axis=2) < calm.mean(axis=2) - 0.04)
        thin = ndimage.binary_dilation(thin, iterations=1)
        calm = ndimage.median_filter(np.where(thin[..., None], calm, raw), size=(5, 5, 1))
        picture = Image.fromarray((np.where(thin[..., None], calm, raw) * 255).astype(np.uint8))
    hole = Image.new('L', picture.size, 0)
    draw = ImageDraw.Draw(hole)
    for ex, ey in spec['eyes']:
        rx, ry = spec.get('eye_size', (30, 13))
        draw.ellipse([ex - rx, ey - ry, ex + rx, ey + ry], fill=255)
    below = picture.transform(picture.size, Image.AFFINE, (1, 0, 0, 0, 1, spec.get('eye_fill_from', 30)))
    below = below.filter(ImageFilter.GaussianBlur(5))
    picture = Image.composite(below, picture, hole.filter(ImageFilter.GaussianBlur(3)))
    source = np.asarray(picture).astype(np.float32) / 255
    (lx, ly), (rx_, ry_) = spec['eyes']
    mx, my = spec['mouth']
    mouth = mouth + np.array([0, spec.get('mouth_raise', 0), 0])
    eye_px = np.array([(lx + rx_) / 2, (ly + ry_) / 2])
    eye_3d = eyes.mean(axis=0)
    span = abs(eyes[0][0] - eyes[1][0])
    sx = abs(rx_ - lx) / span
    sy = (my - eye_px[1]) / (eye_3d[1] - mouth[1])
    print('portrait fit', sx, sy, eye_3d, mouth)

    normals = np.zeros_like(shape)
    for face in faces:
        pts = shape[face]
        n = np.cross(pts[1] - pts[0], pts[2] - pts[0])
        normals[face] += n
    normals /= np.maximum(1e-9, np.linalg.norm(normals, axis=1, keepdims=True))
    if normals[np.argmax(shape[:, 2])][2] < 0:
        normals = -normals

    chin = spec['chin_below_mouth'] * (eye_3d[1] - mouth[1])
    out = skin.copy()
    weight_map = np.zeros((size, size), np.float32)
    fringe_map = np.zeros((size, size), bool)
    roots_map = np.zeros((size, size), np.float32)
    colour_map = np.zeros((size, size, 3), np.float32)
    for face, corners in zip(faces, face_uvs):
        pts, nrm = shape[face], normals[face]
        inner = (INNER_FACES is None or tuple(face) in INNER_FACES) and (np.abs(pts[:, 0]) < 0.42).all() and (np.abs(pts[:, 1] - mouth[1]) < 0.45).all() and (pts[:, 1] > mouth[1] - 0.3).all() \
            and (pts[:, 2] < mouth[2] - 0.13).all() and (pts[:, 2] > mouth[2] - 1.1).all() \
            and nrm[:, 2].mean() < 0.25
        if not inner and (pts[:, 2].max() < eye_3d[2] - 1.1 or pts[:, 1].min() < mouth[1] - chin - 0.5):
            continue
        uv = np.array([[uvs[i][0] * size, (1 - uvs[i][1]) * size] for i in corners])
        for tri in ((0, 1, 2), (0, 2, 3))[:len(face) - 2]:
            a, b, c = uv[list(tri)]
            x0, x1 = int(np.floor(min(a[0], b[0], c[0]))), int(np.ceil(max(a[0], b[0], c[0])))
            y0, y1 = int(np.floor(min(a[1], b[1], c[1]))), int(np.ceil(max(a[1], b[1], c[1])))
            x0, y0, x1, y1 = max(x0, 0), max(y0, 0), min(x1, size - 1), min(y1, size - 1)
            if x1 < x0 or y1 < y0:
                continue
            gx, gy = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
            det = (b[1] - c[1]) * (a[0] - c[0]) + (c[0] - b[0]) * (a[1] - c[1])
            if abs(det) < 1e-9:
                continue
            w0 = ((b[1] - c[1]) * (gx - c[0]) + (c[0] - b[0]) * (gy - c[1])) / det
            w1 = ((c[1] - a[1]) * (gx - c[0]) + (a[0] - c[0]) * (gy - c[1])) / det
            w2 = 1 - w0 - w1
            inside = (w0 >= -0.02) & (w1 >= -0.02) & (w2 >= -0.02)
            if not inside.any():
                continue
            bary = np.stack([w0, w1, w2], axis=-1)
            pos = bary @ pts[list(tri)]
            nz = (bary @ nrm[list(tri)])[..., 2]
            px = eye_px[0] + (pos[..., 0] - eye_3d[0]) * sx * spec.get('mirror', 1)
            py = eye_px[1] - (pos[..., 1] - eye_3d[1]) * sy
            ix = np.clip(px, 0, source.shape[1] - 1.001)
            iy = np.clip(py, 0, source.shape[0] - 1.001)
            fx, fy = ix - np.floor(ix), iy - np.floor(iy)
            jx, jy = ix.astype(int), iy.astype(int)
            col = (source[jy, jx] * ((1 - fx) * (1 - fy))[..., None] + source[jy, jx + 1] * (fx * (1 - fy))[..., None]
                   + source[jy + 1, jx] * ((1 - fx) * fy)[..., None] + source[jy + 1, jx + 1] * (fx * fy)[..., None])
            w = smoothstep(spec.get('facing', (0.3, 0.75))[0], spec.get('facing', (0.3, 0.75))[1], nz)
            w = w * smoothstep(mouth[1] - chin - 0.12, mouth[1] - chin + 0.18, pos[..., 1])
            w = w * (1 - smoothstep(spec['side'][0] * span, spec['side'][1] * span, np.abs(pos[..., 0] - eye_3d[0])))
            w = w * (1 - smoothstep(eye_3d[1] + spec['top'][0] * span, eye_3d[1] + spec['top'][1] * span, pos[..., 1]))
            up = np.maximum(0, pos[..., 1] - eye_3d[1]) / (spec['top'][1] * span)
            across_ = (pos[..., 0] - eye_3d[0]) / (spec['side'][1] * span)
            w = w * (1 - smoothstep(0.72, 1.0, up ** 2 + across_ ** 2))
            w = w * smoothstep(eye_3d[2] - 0.95, eye_3d[2] - 0.55, pos[..., 2])
            # Hair that hangs into the portrait's forehead is not skin.
            brightest, darkest = col.max(axis=-1), col.min(axis=-1)
            greyish = (brightest - darkest) < 0.16 * np.maximum(brightest, 1e-3) + 0.03
            hairy = greyish | (brightest < spec.get('hair_dark', 0.0))
            fringe = hairy & (pos[..., 1] > eye_3d[1] + spec.get('hair_above', 0.45) * span)
            if spec.get('hair_beside'):
                # Hair that falls beside the brows in the picture.
                fringe = fringe | (hairy & (np.abs(pos[..., 0] - eye_3d[0]) > spec['hair_beside'] * span) & (pos[..., 1] > eye_3d[1] - 0.1 * span))
            # ... unless the recipe wants it painted on: then the hair line sits where the portrait has it.
            w = np.where(fringe, smoothstep(eye_3d[2] - 0.95, eye_3d[2] - 0.55, pos[..., 2]) if spec.get('hair_on_skin') else 0, w)
            col = np.clip(col * spec.get('gain', 1.0), 0, 1)
            if inner:
                # The inside of the mouth lies in the dark.
                w = np.ones_like(w)
                col = np.broadcast_to(np.array(spec.get('mouth_inside', (0.10, 0.035, 0.035)), np.float32), col.shape)
            sel = inside
            ys, xs = (gy[sel] - 0.5).astype(int), (gx[sel] - 0.5).astype(int)
            weight_map[ys, xs] = w[sel]
            fringe_map[ys, xs] = fringe[sel]
            # Under the hair the skin darkens towards the roots, so the hair line is no hard edge.
            line = eye_3d[1] + spec.get('roots_from', 1.0) * span - 0.25 * span * np.abs((pos[..., 0] - eye_3d[0]) / span) ** 2
            grain = 0.5 + 0.25 * np.sin(pos[..., 0] * 37 + np.sin(pos[..., 1] * 9) * 2) + 0.25 * np.sin(pos[..., 0] * 13 + 1.7)
            r = smoothstep(line - 0.05 * span, line + 0.30 * span, pos[..., 1] + 0.10 * span * grain)
            roots_map[ys, xs] = (r * spec.get('roots_strength', 0.85))[sel]
            colour_map[ys, xs] = col[sel]
    strong = (weight_map > 0.9) & ~fringe_map
    tone = colour_map[strong].mean(axis=0) / skin[strong].mean(axis=0)
    print('skin tone', tone)
    out = np.clip(skin * tone * spec.get('tone_lift', 1.0), 0, 1)
    out = out * (1 - weight_map[..., None]) + colour_map * weight_map[..., None]
    out = out * (1 - roots_map[..., None]) + np.array(spec.get('roots', (0.2, 0.2, 0.22)), np.float32) * roots_map[..., None]
    path = os.path.join(out_dir, 'skin-portrait.jpg')
    Image.fromarray((np.clip(out, 0, 1) * 255 + 0.5).astype(np.uint8)).save(path, quality=92)
    return path


def face_measures(shape, eyes, mouth, neck_y):
    """The face's proportions, in units of the distance between the eyes, measured from the level of the eyes."""
    span = abs(eyes[0][0] - eyes[1][0])
    level = eyes[:, 1].mean()
    depth = eyes[:, 2].mean()
    head = shape[:, 1] > neck_y + 0.3
    middle = head & (np.abs(shape[:, 0]) < 0.1)
    tip = shape[middle][np.argmax(shape[middle][:, 2])]
    below = head & (np.abs(shape[:, 0]) < 0.12) & (shape[:, 2] > mouth[2] - 0.35) & (shape[:, 1] < mouth[1])
    chin = shape[below][:, 1].min()
    front = head & (shape[:, 2] > depth - 0.55)

    def width(y):
        band = front & (np.abs(shape[:, 1] - y) < 0.06)
        return 2 * np.abs(shape[band][:, 0]).max()

    return {'span': span, 'level': level, 'nose_tip': (level - tip[1]) / span, 'mouth': (level - mouth[1]) / span,
            'chin': (level - chin) / span, 'cheek_width': width(level - 0.45 * span) / span,
            'jaw_width': width(mouth[1]) / span}


def fit_face(shape, eyes, mouth, neck_y, want):
    """Moves the face's proportions onto those measured in the portrait: heights first, then widths."""
    have = face_measures(shape, eyes, mouth, neck_y)
    span, level = have['span'], have['level']
    print('face before', {k: round(float(v), 3) for k, v in have.items()})
    keys = ['chin', 'mouth', 'nose_tip']
    old = [neck_y + 0.2] + [level - have[k] * span for k in keys] + [level]
    new = [neck_y + 0.2] + [level - want.get(k, have[k]) * span for k in keys] + [level]
    y = shape[:, 1]
    # Only the face is fitted: ears, neck and the back of the head keep their own shape.
    face = np.clip((shape[:, 2] - (eyes[:, 2].mean() - 1.7 * span)) / (0.9 * span), 0, 1)
    face = face * face * (3 - 2 * face)
    moved = np.where((y > old[0]) & (y < level), np.interp(y, old, new), y)
    shape = shape.copy()
    shape[:, 1] = y + (moved - y) * face
    mouth = mouth.copy()
    mouth[1] = np.interp(mouth[1], old, new)
    mid = face_measures(shape, eyes, mouth, neck_y)
    cheek = np.clip(want.get('cheek_width', mid['cheek_width']) / mid['cheek_width'], 0.8, 1.25)
    jaw = np.clip(want.get('jaw_width', mid['jaw_width']) / mid['jaw_width'], 0.8, 1.25)
    top = shape[:, 1].max()
    levels = [neck_y + 0.1, level - mid['chin'] * span, mouth[1], level - 0.45 * span, level + 0.6 * span, top]
    factors = [1.0, (1 + jaw) / 2, jaw, cheek, (1 + cheek) / 2, 1.0]
    shape[:, 0] *= 1 + (np.interp(shape[:, 1], levels, factors) - 1) * face
    return shape, mouth


def profile_line(shape, eyes, neck_y, downs):
    """How far forward the face reaches along its middle line, at the given heights below the eyes."""
    span = abs(eyes[0][0] - eyes[1][0])
    level = eyes[:, 1].mean()
    strip = (shape[:, 1] > neck_y + 0.2) & (np.abs(shape[:, 0]) < 0.12 * span) & (shape[:, 2] > eyes[:, 2].mean() - span)
    points = shape[strip]
    line = []
    for down in downs:
        band = points[np.abs(points[:, 1] - (level - down * span)) < 0.08 * span]
        line.append(band[:, 2].max() if len(band) else np.nan)
    line = np.array(line)
    fill = np.isnan(line)
    line[fill] = np.interp(np.flatnonzero(fill), np.flatnonzero(~fill), line[~fill])
    return line


def fit_profile(shape, eyes, neck_y, want, rounds=3):
    """Moves the face's middle line onto the outline traced in the side view.

    `want` lists (below the eyes, forward of the root of the nose), both in distances between the eyes. The shift is
    full on the middle line and fades towards the sides, so nose, lips and chin keep their own form.
    """
    span = abs(eyes[0][0] - eyes[1][0])
    level = eyes[:, 1].mean()
    want = np.array(sorted(want))
    downs = np.linspace(want[0, 0], want[-1, 0], 90)
    target = np.interp(downs, want[:, 0], want[:, 1]) * span
    root = np.argmin(np.abs(downs - 0.0))
    shape = shape.copy()
    for _ in range(rounds):
        line = profile_line(shape, eyes, neck_y, downs)
        shift = target - (line - line[root])
        shift -= shift[root]
        kernel = np.exp(-np.linspace(-2, 2, 13) ** 2)
        shift = np.convolve(np.pad(shift, 6, mode='edge'), kernel / kernel.sum(), mode='valid')
        down = (level - shape[:, 1]) / span
        inside = (down > downs[0] - 0.25) & (down < downs[-1] + 0.25) & (shape[:, 1] > neck_y + 0.2)
        ends = np.clip(np.minimum(down - (downs[0] - 0.25), downs[-1] + 0.25 - down) / 0.25, 0, 1)
        frontal = np.clip((shape[:, 2] - (eyes[:, 2].mean() - 1.3 * span)) / (1.1 * span), 0, 1)
        frontal = frontal * frontal * (3 - 2 * frontal)
        ends = ends * ends * (3 - 2 * ends)
        # The broad run of the outline (how far brow, mid face and jaw stand forward) moves the whole width of the
        # face; only what is left (nose, lips, the fold over the chin) stays near the middle line.
        wide = np.exp(-np.linspace(-2, 2, 45) ** 2)
        broad = np.convolve(np.pad(shift, 22, mode='edge'), wide / wide.sum(), mode='valid')
        fine = shift - broad
        across = np.exp(-(shape[:, 0] / (1.6 * span)) ** 2)
        near = np.exp(-(shape[:, 0] / (np.interp(down, [0.75, 0.95], [0.33, 0.6]) * span)) ** 2)
        moved = np.interp(down, downs, broad) * across + np.interp(down, downs, fine) * near
        shape[:, 2] += np.where(inside, moved * ends * frontal, 0)
    line = profile_line(shape, eyes, neck_y, downs)
    print('profile off by at most', round(float(np.abs(line - line[root] - target).max() / span), 3), 'eye distances')
    return shape


def fit_template(shape, faces, eyes, neck_y, path, spare, rounds=(16, 14, 12, 10, 8, 7, 6, 5, 5, 4, 4, 3, 3)):
    """Lays the face onto a generated form template (a rigid mesh of the whole bust, z up, looking along -y).

    The template is first brought to the head's size and place (nose and brow as first guess, then the best rigid fit
    of the face), after that the skin of the face is drawn onto it step by step. Each step is smoothed over the mesh,
    so lids, lips and the inside of the mouth follow their surroundings and the mesh keeps its order.
    """
    import trimesh
    from scipy.spatial import cKDTree
    from scipy import sparse
    loaded = trimesh.load(path, process=False)
    raw = np.asarray(loaded.vertices)
    t_faces = np.asarray(loaded.faces)
    # Where the template carries colours they tell its skin from hair and cloth: only skin is a form for the face.
    t_skin = np.ones(len(raw), bool)
    t_warm = np.zeros(len(raw), bool)
    tint = None
    if getattr(loaded.visual, 'kind', None) == 'vertex':
        tint = np.asarray(loaded.visual.vertex_colors)[:, :3].astype(float)
        share = tint / (tint.sum(axis=1, keepdims=True) + 1e-6)
        blue_min = SKIN_BY_COLOUR.get('blue_min', 0.205)       # darker skin carries less blue
        score = (np.clip((share[:, 0] - 0.39) / 0.05, 0, 1) * (share[:, 2] > blue_min)).astype(float)
        ends = np.concatenate([t_faces[:, [0, 1]], t_faces[:, [1, 2]], t_faces[:, [2, 0]]])
        near = sparse.coo_matrix((np.ones(len(ends)), (ends[:, 0], ends[:, 1])), shape=(len(raw), len(raw))).tocsr()
        near = near + near.T + sparse.identity(len(raw))
        near = sparse.diags(1 / np.asarray(near.sum(axis=1)).ravel()) @ near
        for _ in range(14):
            score = near @ score
        t_skin = score > 0.55
        t_warm = (share[:, 0] > 0.40) & (share[:, 2] <= blue_min)      # scarf, gold
        print('template skin by colour:', int(t_skin.sum()), 'of', len(raw), 'points')
    tpl = np.stack([raw[:, 0], raw[:, 2], -raw[:, 1]], axis=1)
    span = abs(eyes[0][0] - eyes[1][0])
    level = eyes[:, 1].mean()
    depth = eyes[:, 2].mean()

    def nose_and_root(points, low, half):
        strip = points[(np.abs(points[:, 0]) < half) & (points[:, 1] > low)]
        tip = strip[np.argmax(strip[:, 2])]
        reach = np.ptp(points[:, 1][points[:, 1] > low]) * 0.22
        above = strip[(strip[:, 1] > tip[1] + reach * 0.25) & (strip[:, 1] < tip[1] + reach)]
        bins = np.linspace(above[:, 1].min(), above[:, 1].max(), 16)
        line = [above[(above[:, 1] >= a) & (above[:, 1] < b)][:, 2].max() for a, b in zip(bins[:-1], bins[1:])
                if ((above[:, 1] >= a) & (above[:, 1] < b)).any()]
        root = bins[int(np.argmin(line))]
        return tip, root

    head = shape[shape[:, 1] > neck_y + 0.2]
    m_tip, m_root = nose_and_root(head, neck_y + 0.2, 0.12 * span)
    height = np.ptp(tpl[:, 1])
    t_tip, t_root = nose_and_root(tpl, tpl[:, 1].min() + 0.5 * height, 0.02 * height)
    scale = (m_root - m_tip[1]) / (t_root - t_tip[1])
    # The root of the nose is easily mistaken (brows, a fringe); the width of the head at the tip of the nose is a check.
    across = np.ptp(head[np.abs(head[:, 1] - m_tip[1]) < 0.05 * span][:, 0]) / np.ptp(tpl[np.abs(tpl[:, 1] - t_tip[1]) < 0.02 * height][:, 0])
    if abs(scale / across - 1) > 0.2:
        print('template first guess: by the root of the nose', round(float(scale), 3), 'by the width of the head', round(float(across), 3), '- the width is taken')
        scale = across
    if SKIN_BY_COLOUR.get('scale'):
        # Glasses hide the root of the nose and big hair widens the head: then the recipe names the scale.
        print('template first guess: measured', round(float(scale), 3), '- the recipe gives', SKIN_BY_COLOUR['scale'])
        scale = SKIN_BY_COLOUR['scale']
    tpl = (tpl - t_tip) * scale + m_tip
    print('template first guess: scale', round(float(scale), 3))

    down = (level - shape[:, 1]) / span
    # From the nose down the face reaches back to the angle of the jaw; higher up the hair begins sooner.
    back = np.interp(down, [0.0, 0.6], [1.5, 2.0])
    frontal = np.clip((shape[:, 2] - (depth - back * span)) / (0.7 * span), 0, 1)
    upper = np.clip((0.85 - (-down)) / 0.25, 0, 1)      # fades out below the hair line
    lower = np.clip((3.4 - down) / 0.3, 0, 1)          # fades out under the chin
    # Above the brows only the middle of the forehead: at the temples the template shows hair, not skin.
    temples = np.clip((np.interp(-down, [0.3, 0.7], [1.6, 0.75]) - np.abs(shape[:, 0]) / span) / 0.25, 0, 1)
    weight = frontal * upper * lower * temples * (shape[:, 1] > neck_y + 0.2)
    weight = weight * weight * (3 - 2 * weight)
    region = np.flatnonzero(weight > 0.5)
    coloured = not t_skin.all()
    # With a coloured template the whole head goes onto its skin (face, ears, neck); hair and cloth pull nothing.
    # Face, ears and the front of the neck; the skull and the nape stay under the template's hair and collar.
    zone = smoothstep(depth - 2.6 * span, depth - 2.2 * span, shape[:, 2]) * smoothstep(-1.5, -1.2, down) \
        * (1 - smoothstep(1.9, 2.3, down) * (1 - smoothstep(depth - 1.9 * span, depth - 1.5 * span, shape[:, 2])))
    reach = np.clip((4.3 - down) / 0.3, 0, 1) * zone * (shape[:, 1] > neck_y - SKIN_BY_COLOUR.get('neck_reach', 0.3)) if coloured else weight

    # Best rigid fit with scale of the face onto the template (the template moves, the head stays).
    for _ in range(25):
        tree = cKDTree(tpl)
        dist, hit = tree.query(shape[region])
        keep = dist < np.percentile(dist, 80)
        src, dst = tpl[hit[keep]], shape[region][keep]
        mu_s, mu_d = src.mean(axis=0), dst.mean(axis=0)
        cov = (dst - mu_d).T @ (src - mu_s) / len(src)
        u, sv, vt = np.linalg.svd(cov)
        flip = np.diag([1, 1, np.sign(np.linalg.det(u @ vt))])
        rot = u @ flip @ vt
        grow = np.trace(np.diag(sv) @ flip) / ((src - mu_s) ** 2).sum(axis=1).mean()
        if SKIN_BY_COLOUR.get('scale'):
            grow = 1.0      # the size is given; left free, glasses and a fringe let the template shrink under the face
        scale *= grow
        tpl = grow * (tpl - mu_s) @ rot.T + mu_d
    print('template fitted: scale', round(float(scale), 3))
    print('template fitted: mean distance', round(float(dist[keep].mean() / span), 3), 'eye distances')

    count = len(shape)
    rows = [a for face in faces for a, b in zip(face, face[1:] + face[:1])]
    cols = [b for face in faces for a, b in zip(face, face[1:] + face[:1])]
    link = sparse.coo_matrix((np.ones(len(rows)), (rows, cols)), shape=(count, count)).tocsr()
    link = link + link.T + sparse.identity(count)
    link.data[:] = 1

    before = shape.copy()
    shape = shape.copy()
    if coloured:
        # Under the chin the neck lies in shadow and has no skin colour; down to the scarf it is neck all the same.
        t_down = (level - tpl[:, 1]) / span
        t_skin = t_skin | ((t_down > 1.6) & (t_down < 2.6) & (np.abs(tpl[:, 0]) < 0.8 * span) & (tpl[:, 2] > depth - 1.6 * span))
    tree = cKDTree(tpl[t_skin])
    target_points = tpl[t_skin]
    tris = np.array([(f[0], f[i], f[i + 1]) for f in faces for i in range(1, len(f) - 1)])
    # Lids and lips are not drawn onto the template (its eyes and mouth are closed lumps): they follow the skin
    # around them and keep the form they need to move.
    opening = 1 - spare
    for smoothing in rounds:
        dist, hit = tree.query(shape)
        pull = target_points[hit] - shape
        # Only towards or away from the surface: sliding along it would crumple lips and lids.
        normal = np.zeros_like(shape)
        cross = np.cross(shape[tris[:, 1]] - shape[tris[:, 0]], shape[tris[:, 2]] - shape[tris[:, 0]])
        for corner in range(3):
            np.add.at(normal, tris[:, corner], cross)
        normal /= np.maximum(np.linalg.norm(normal, axis=1, keepdims=True), 1e-9)
        pull = normal * (pull * normal).sum(axis=1, keepdims=True)
        # What lies well behind the surface (inside of the mouth, eye sockets) is not drawn onto it.
        trust = reach * opening * np.clip(1.5 - dist / ((0.22 if smoothing > 6 else 0.12) * span), 0, 1)
        # Inside of the lips, nostrils and lids looks away from the viewer: it is not drawn onto the outer form.
        trust = trust * np.where((np.abs(shape[:, 0]) < 0.75 * span) & (down > -0.3) & (down < 1.45), smoothstep(-0.1, 0.25, normal[:, 2]), 1)
        moved, mass = pull * trust[:, None], trust.copy()
        for _ in range(smoothing):
            moved, mass = link @ moved, link @ mass
            norm = np.maximum(mass.max(), 1e-9)
            moved, mass = moved / norm, mass / norm
        field = moved / np.maximum(mass, 1e-6)[:, None]
        shape += field * np.clip(reach * 8, 0, 1)[:, None] * 0.7
    if coloured and not os.environ.get('NO_NRICP'):
        # The fine form: a proper non-rigid registration (Amberg et al. 2007) of the face onto the template's skin.
        from trimesh import registration
        sel = np.flatnonzero(reach > 0.05)
        sel = np.intersect1d(sel, np.unique(tris))
        index = np.full(count, -1)
        index[sel] = np.arange(len(sel))
        s_tris = index[tris]
        s_tris = s_tris[(s_tris >= 0).all(axis=1)]
        # A point with no whole triangle in the selection would leave the registration without a solution.
        sel = sel[np.unique(s_tris)]
        index = np.full(count, -1)
        index[sel] = np.arange(len(sel))
        s_tris = index[tris]
        s_tris = s_tris[(s_tris >= 0).all(axis=1)]
        source = trimesh.Trimesh(shape[sel], s_tris, process=False)
        skin_faces = t_faces[t_skin[t_faces].all(axis=1)]
        target = trimesh.Trimesh(tpl, skin_faces, process=False)
        target.remove_unreferenced_vertices()
        steps = [[0.02, 0, 0.5, 10], [0.007, 0, 0.5, 10], [0.002, 0, 0.5, 10]]
        fitted = registration.nricp_amberg(source, target, steps=steps, distance_threshold=0.05)
        moved = np.asarray(fitted) - shape[sel]
        print('fine registration moved the face by', round(float(np.median(np.linalg.norm(moved, axis=1)) / span), 3), 'eye distances (median)')
        # Round the eyes the template shows the eyeball, not lids that can close: there the face keeps its own form.
        # ... but the brows above them do follow the template, or a hard ridge stays over the eyes.
        from_eye = np.min([np.linalg.norm((before[sel] - eye)[:, :2] * np.where((before[sel] - eye)[:, 1:2] > 0, (1, 2.6), (1, 1.5)), axis=1)
                           for eye in eyes], axis=0) / span
        blend = np.clip(weight[sel] * 2, 0, 1) * (1 - smoothstep(2.3, 2.6, down[sel])) * smoothstep(0.36, 0.6, from_eye)
        shape[sel] += moved * blend[:, None]
    if coloured:
        # Lids and the inside of the lips keep their own form: there the move is evened out over the neighbourhood and
        # made the same on both sides, so that the eyes stay a pair and no lid or lip is torn.
        moved = shape - before
        _, twin = cKDTree(before).query(before * (-1, 1, 1))
        from_eye = np.min([np.linalg.norm((before - eye)[:, :2] * np.where((before - eye)[:, 1:2] > 0, (1, 2.6), (1, 1.5)), axis=1)
                           for eye in eyes], axis=0) / span
        at_eye = 1 - smoothstep(0.5, 0.85, from_eye)
        moved = moved + at_eye[:, None] * ((moved + moved[twin] * (-1, 1, 1)) / 2 - moved)
        inner = (np.abs(before[:, 0]) < 0.75 * span) & (down > 0.75) & (down < 1.45) & (normal[:, 2] < 0.2)
        # Between the brows the template carries the brow hair and a frown as form: taken over, it reads stern.
        between = (1 - smoothstep(0.35, 0.6, np.abs(before[:, 0]) / span)) * smoothstep(-0.95, -0.7, down) * (1 - smoothstep(0.15, 0.4, down)) * (reach > 0)
        calm = np.maximum(np.maximum(1 - smoothstep(0.3, 0.6, from_eye), inner), between)[:, None]
        degree = np.asarray(link.sum(axis=1))
        for _ in range(40):
            moved = moved + ((link @ moved) / degree - moved) * calm
        shape = before + moved
    if coloured:
        # Under the chin the template lies in the scarf's shadow and is rough: the skin is evened out there.
        even = (smoothstep(2.3, 2.6, down) * (reach > 0))[:, None]
        degree = np.asarray(link.sum(axis=1))
        for _ in range(6):
            shape = shape + ((link @ shape) / degree - shape) * even
        for _ in range(10):
            shape = shape + ((link @ shape) / degree - shape) * (0.7 * between[:, None])
        # Under the nose the fit leaves fine creases at the nostrils.
        below_nose = ((1 - smoothstep(0.3, 0.45, np.abs(before[:, 0]) / span)) * smoothstep(0.45, 0.55, down) * (1 - smoothstep(0.8, 0.95, down)) * (reach > 0))[:, None]
        for _ in range(6):
            shape = shape + ((link @ shape) / degree - shape) * (0.6 * below_nose)
    normal = np.zeros_like(shape)
    cross = np.cross(shape[tris[:, 1]] - shape[tris[:, 0]], shape[tris[:, 2]] - shape[tris[:, 0]])
    for corner in range(3):
        np.add.at(normal, tris[:, corner], cross)
    normal /= np.maximum(np.linalg.norm(normal, axis=1, keepdims=True), 1e-9)
    skin = np.unique(tris)
    # What is not skin (the points that carry eyes, teeth and lashes) goes with the skin next to it.
    others = np.setdiff1d(np.flatnonzero(before[:, 1] > neck_y), skin)
    _, nearest = cKDTree(before[skin]).query(before[others], k=12)
    carried = (shape[skin] - before[skin])[nearest].mean(axis=1)
    # The teeth move as one piece (the eyes do not: they follow their lids point by point).
    low = before[others][:, 1] < level - 0.5 * span
    if low.any():
        carried[low] = carried[low].mean(axis=0) + np.array(TEETH_SHIFT) * span
        # A slimmer face needs a slimmer row of teeth, or the back teeth stand in the corners of the mouth.
        carried[low, 0] -= TEETH_NARROW * (before[others][low][:, 0] - before[others][low][:, 0].mean())
        FITTED['teeth_ids'] = others[low]
    shape[others] += carried
    # Where the template's neck ends above the clothes (a low neckline), the skin may go on a little further down
    # behind them (recipe TEMPLATE_SKIN 'neck_down', in the base's units): it is not drawn onto the template there,
    # it follows the skin above it. Else the hollow inside of the clothes shows as a black slit under the neck.
    kept = reach > 0.5
    if coloured and SKIN_BY_COLOUR.get('neck_down'):
        on_skin = np.zeros(len(shape), bool)
        on_skin[skin] = True
        front_kept = kept & (before[:, 1] < neck_y + 0.3)
        further = on_skin & ~kept & (zone > 0.5) & (before[:, 1] < neck_y) & (np.abs(before[:, 0]) < SKIN_BY_COLOUR.get('neck_down_width', 1.2) * span) & (before[:, 1] > before[front_kept][:, 1].min() - SKIN_BY_COLOUR['neck_down'])
        ids = np.flatnonzero(front_kept)
        _, nearest = cKDTree(before[ids]).query(before[further], k=12)
        shape[further] += (shape[ids] - before[ids])[nearest].mean(axis=1)
        kept = kept | further
        print('neck goes on behind the clothes: points', int(further.sum()))
    # Round its border the face dives a little under the template, which stays there: no gap, no edge on show.
    if not coloured:
        sink = (weight > 0.02) * (1 - smoothstep(0.45, 0.8, weight)) * 0.035 * span
        shape[skin] -= normal[skin] * sink[skin, None]
    skin = skin[shape[skin][:, 1] > neck_y - 0.3]
    FITTED.update(skin_ids=skin, tint=tint, points=tpl, faces=t_faces, t_skin=t_skin, t_warm=t_warm, coloured=coloured, skin=shape[skin],
                  normals=normal[skin], span=span, face=weight[skin], zone=reach[skin], down=down[skin], depth=depth, level=level, weight=weight,
                  keep=kept if coloured else (weight > 0.12) | ((down < -0.2) & (down > -1.5) & (frontal > 0.6)))
    dist, _ = cKDTree(tpl).query(shape[region])
    print('face lies on the template within', round(float(np.median(dist) / span), 3), 'eye distances (median)')
    return shape


def paint_shell(points, tris, tone, is_hair, look, out_dir, eyes, mouth, fitted, from_rim=None):
    """Unwraps the template's shell and paints its picture: the colours of its points, on the hair seen from the front
    the reference view itself, and over all hair fine strands that run down from the crown in waves."""
    import xatlas, hashlib, trimesh
    size = look.get('picture_size', 2048)
    key = hashlib.sha1(points.astype(np.float32).tobytes() + tris.astype(np.int32).tobytes() + str(size).encode()).hexdigest()[:16]
    cache = os.path.join(out_dir, 'unwrap-' + key + '.npz')
    if os.path.exists(cache):
        kept = np.load(cache)
        uvs, uv_tris = kept['uvs'], kept['uv_tris']
    else:
        atlas = xatlas.Atlas()
        atlas.add_mesh(points.astype(np.float32), tris.astype(np.uint32))
        chart = xatlas.ChartOptions()
        chart.max_iterations = 1
        pack = xatlas.PackOptions()
        pack.padding, pack.resolution = 3, size
        atlas.generate(chart_options=chart, pack_options=pack)
        mapping, uv_tris, uvs = atlas[0]
        assert (mapping[uv_tris] == tris).all()
        np.savez_compressed(cache, uvs=uvs, uv_tris=uv_tris)
    # Which triangle and where in it each dot of the picture lies.
    owner = np.full((size, size), -1)
    place = np.zeros((size, size, 3), np.float32)
    pix = uvs * size
    for index, tri in enumerate(uv_tris):
        a, b, c = pix[tri]
        x0, x1 = int(max(0, np.floor(min(a[0], b[0], c[0])))), int(min(size - 1, np.ceil(max(a[0], b[0], c[0]))))
        y0, y1 = int(max(0, np.floor(min(a[1], b[1], c[1])))), int(min(size - 1, np.ceil(max(a[1], b[1], c[1]))))
        det = (b[1] - c[1]) * (a[0] - c[0]) + (c[0] - b[0]) * (a[1] - c[1])
        if abs(det) < 1e-9 or x1 < x0 or y1 < y0:
            continue
        gx, gy = np.meshgrid(np.arange(x0, x1 + 1) + 0.5, np.arange(y0, y1 + 1) + 0.5)
        w0 = ((b[1] - c[1]) * (gx - c[0]) + (c[0] - b[0]) * (gy - c[1])) / det
        w1 = ((c[1] - a[1]) * (gx - c[0]) + (a[0] - c[0]) * (gy - c[1])) / det
        w2 = 1 - w0 - w1
        inside = (w0 >= -0.03) & (w1 >= -0.03) & (w2 >= -0.03)
        ys, xs = (gy[inside] - 0.5).astype(int), (gx[inside] - 0.5).astype(int)
        owner[ys, xs] = index
        place[ys, xs] = np.stack([w0[inside], w1[inside], w2[inside]], axis=-1)
    ys, xs = np.nonzero(owner >= 0)
    corners = tris[owner[ys, xs]]
    bary = place[ys, xs]
    where = (points[corners] * bary[..., None]).sum(axis=1)
    colour = (tone[corners] * bary[..., None]).sum(axis=1)
    hairy = (is_hair[corners].astype(float) * bary).sum(axis=1)
    span = fitted['span']
    drawn = np.zeros(len(where))
    if look.get('hair_picture'):
        # From the front the hair takes its light sweep from the reference view itself.
        view = look['hair_picture']
        seen_from = np.asarray(Image.open(view['image']).convert('RGB')).astype(float) / 255
        (ax, ay), (bx, by) = view['eyes']
        px0, py0 = (ax + bx) / 2, (ay + by) / 2
        sx = abs(ax - bx) / abs(eyes[0][0] - eyes[1][0])
        sy = (view['mouth'][1] - py0) / (eyes[:, 1].mean() - (mouth[1] + view.get('mouth_raise', 0.09)))
        normals = trimesh.Trimesh(points, tris, process=False).vertex_normals[:, 2]
        facing = (normals[corners] * bary).sum(axis=1)
        fx = np.clip(px0 + (where[:, 0] - eyes[:, 0].mean()) * sx, 0, seen_from.shape[1] - 1.001)
        fy = np.clip(py0 - (where[:, 1] - eyes[:, 1].mean()) * sy, 0, seen_from.shape[0] - 1.001)
        ix, iy = fx.astype(int), fy.astype(int)
        tx, ty = (fx - ix)[:, None], (fy - iy)[:, None]
        seen = seen_from[iy, ix] * (1 - tx) * (1 - ty) + seen_from[iy, ix + 1] * tx * (1 - ty) + seen_from[iy + 1, ix] * (1 - tx) * ty \
            + seen_from[iy + 1, ix + 1] * tx * ty
        ground = np.median(seen_from[:12].reshape(-1, 3), axis=0)
        real = (np.abs(seen - ground).max(axis=1) > 0.08) & ((seen.max(axis=1) - seen.min(axis=1)) < 0.25 * seen.max(axis=1))
        # Near the outline of the hair in the picture the backdrop shines through: nothing is taken from there.
        from scipy import ndimage
        plain, _ = ndimage.label(np.abs(seen_from - ground).max(axis=2) < 0.08)
        outside = np.unique(np.concatenate([plain[0], plain[-1], plain[:, 0], plain[:, -1]]))
        backdrop = ndimage.maximum_filter(np.isin(plain, outside[outside > 0]).astype(float), size=7)
        real = real & (backdrop[iy, ix] < 0.5)
        front = where[:, 2] > fitted['depth'] - 1.2 * span
        share = (smoothstep(0.0, 0.5, facing) * real * front * smoothstep(0.5, 0.9, hairy))[:, None]
        colour = colour * (1 - share) + seen * share
        drawn = share[:, 0]
    # Strands.
    crown = np.array([eyes[:, 0].mean(), fitted['level'] + 0.9 * span, fitted['depth'] - 1.5 * span])
    away = (where - crown) / span
    round_ = np.arctan2(away[:, 0], away[:, 2])
    down_ = np.arctan2(np.hypot(away[:, 0], away[:, 2]), away[:, 1])
    wave = round_ + 0.30 * np.sin(3.0 * down_ + 2.0 * round_) + 0.12 * np.sin(7.0 * down_ + round_)
    fine = 0.40 * np.sin(71 * wave + 1.5 * np.sin(9 * down_)) + 0.30 * np.sin(163 * wave + 1.7 + 2.0 * np.sin(5 * down_)) \
        + 0.30 * np.sin(29 * wave + 0.5 + 2.5 * np.sin(4 * down_ + 3 * round_))
    # Thick and thin by turns, and none where the reference view already shows the real strands.
    fine = fine * (0.55 + 0.45 * np.sin(13 * wave + 6 * down_)) * (1 - drawn)
    # The template guesses the hair it was not shown too light: away from the front it takes the depth of the reference.
    colour = colour * (1 - (1 - look.get('hair_back', 0.72)) * smoothstep(0.5, 0.9, hairy) * (1 - drawn))[:, None]
    colour = colour * (1 + look.get('strands', 0.3) * fine * smoothstep(0.5, 0.9, hairy) * smoothstep(0.1, 0.35, down_))[:, None]
    picture = np.zeros((size, size, 3), np.float32)
    picture[ys, xs] = np.clip(colour, 0, 1)
    from scipy import ndimage
    _, nearest = ndimage.distance_transform_edt(owner < 0, return_indices=True)
    picture = picture[nearest[0], nearest[1]]
    thins = look.get('hair_thins_out')
    if thins and from_rim is not None:
        # A hair line is no cut edge: towards its rim the hair thins out into single strands and lets the skin through.
        reach = (np.minimum(from_rim, 1.0)[corners] * bary).sum(axis=1) / thins
        # Only hair above the ears and in front: the nape and the clothes keep their edge.
        up = (where[:, 1] - (fitted['level'] - look.get('hair_thins_below', 0.7) * span)) / span
        lets = smoothstep(0.5, 0.9, hairy) * smoothstep(0.0, 0.3, up)
        # Strand by strand the hair ends at another length. The picture is cut at one half (no see-through layers:
        # whatever lies behind a gap is drawn as it is).
        strandy = 0.5 + 0.28 * np.sin(97 * wave + 2.0 * np.sin(6 * down_)) + 0.17 * np.sin(211 * wave + 1.1 + 1.5 * np.sin(11 * down_)) \
            + 0.1 * np.sin(31 * wave + 0.7)
        cover = np.clip(0.5 + (reach - strandy) * 4.0, 0, 1)
        cover = 1 - (1 - cover) * lets
        see = np.ones((size, size), np.float32)
        see[ys, xs] = cover
        see = see[nearest[0], nearest[1]]
        path = os.path.join(out_dir, 'shell.png')
        both = np.dstack([picture, see])
        Image.fromarray((both[::-1] * 255 + 0.5).astype(np.uint8)).save(path)
        return path, uvs, uv_tris.tolist()
    path = os.path.join(out_dir, 'shell.jpg')
    Image.fromarray((picture[::-1] * 255 + 0.5).astype(np.uint8)).save(path, quality=90)
    return path, uvs, uv_tris.tolist()



def add_object(name, points, faces, uvs, face_uvs, morphs, head, mat, armature):
    mesh = bpy.data.meshes.new(name)
    mesh.from_pydata(to_blender(points).tolist(), [], faces)
    mesh.update()
    layer = mesh.uv_layers.new(name='UVMap')
    flat = [uvs[i] for corners in face_uvs for i in corners]
    for loop, uv in zip(layer.data, flat):
        loop.uv = (uv[0], uv[1])
    for polygon in mesh.polygons:
        polygon.use_smooth = True
    obj = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(obj)
    mesh.materials.append(mat)
    if morphs:
        obj.shape_key_add(name='Basis')
        for key, delta in morphs.items():
            block = obj.shape_key_add(name=key)
            moved = to_blender(points + delta)
            block.data.foreach_set('co', moved.reshape(-1))
            block.value = 0
    head_group = obj.vertex_groups.new(name='HeadPivot')
    root_group = obj.vertex_groups.new(name='Root')
    for index, weight in enumerate(head):
        if weight > 0:
            head_group.add([index], float(weight), 'REPLACE')
        if weight < 1:
            root_group.add([index], float(1 - weight), 'REPLACE')
    obj.parent = armature
    modifier = obj.modifiers.new('Armature', 'ARMATURE')
    modifier.object = armature
    return obj


def compact(points, faces, face_uvs, keep_face):
    """Keeps the chosen faces and only the vertices they use."""
    kept = [i for i in range(len(faces)) if keep_face(faces[i])]
    used = sorted({v for i in kept for v in faces[i]})
    index = {old: new for new, old in enumerate(used)}
    return (np.array(used), [[index[v] for v in faces[i]] for i in kept], [face_uvs[i] for i in kept])


def main(recipe_path, out_path):
    recipe = load_recipe(recipe_path)
    global TEETH_SHIFT, TEETH_NARROW, STAGE, CLAY, SHELL
    if not os.environ.get('STAGE') and getattr(recipe, 'STAGE', ''):
        # The recipe names the way it is built; the environment only overrides it for intermediate stages.
        STAGE = recipe.STAGE
        CLAY, SHELL = STAGE in ('head', 'clay', 'shell'), STAGE in ('shell', 'figure')
    TEETH_SHIFT = getattr(recipe, 'TEETH_SHIFT', TEETH_SHIFT)
    TEETH_NARROW = getattr(recipe, 'TEETH_NARROW', TEETH_NARROW)
    if SHELL:
        # The bare head inside the template's own hair, scarf and blazer.
        recipe.PARTS = {k: v for k, v in recipe.PARTS.items() if k in ('eyes', 'teeth')}
        recipe.BUST_BELOW_NECK = getattr(recipe, 'SHELL_LOOK', {}).get('bust_below_neck', 0.4)      # less where the chest would show through the clothes
        recipe.BUST_HALF_WIDTH = getattr(recipe, 'SHELL_LOOK', {}).get('bust_half_width', 1.0)
        # Parts the template does not bring along, such as glasses, come from the recipe's shell_extras.
        recipe.extras = getattr(recipe, 'shell_extras', lambda *a: None)
        recipe.MOUTH_OPEN_BACK = False
    if STAGE == 'head':
        recipe.PARTS = {k: v for k, v in recipe.PARTS.items() if k in ('eyes', 'teeth')}
        recipe.BUST_BELOW_NECK = 0.75
        recipe.BUST_HALF_WIDTH = 1.2
        recipe.extras = lambda *a: None
        recipe.MOUTH_OPEN_BACK = False
    if CLAY:
        recipe.LOOK['skin'].pop('portrait', None)
    out_dir = os.path.join(WORK, 'out', recipe.NAME)
    os.makedirs(out_dir, exist_ok=True)
    bpy.ops.wm.read_factory_settings(use_empty=True)

    verts, uvs, faces, face_uvs, groups = mh.read_obj(os.path.join(DATA, '3dobjs/base.obj'))
    count = len(verts)
    shape = verts.copy()
    for name, weight in recipe.SHAPE:
        shape += weight * target(name, count)

    morphs, own = {}, {}
    for name, mix in recipe.MORPHS.items():
        morphs[name] = sum(weight * target(source, count) for source, weight in mix if not source.startswith('own/')) + np.zeros((count, 3))
        own[name] = {source: weight for source, weight in mix if source.startswith('own/')}
    if getattr(recipe, 'LID_FORWARD', 0) and 'eyeBlink' in morphs:
        travel = np.linalg.norm(morphs['eyeBlink'], axis=1)
        morphs['eyeBlink'][:, 2] += recipe.LID_FORWARD * np.sin(np.pi * np.clip(travel / travel.max(), 0, 1)) ** 0.5 * (travel > 0)

    def joint(group):
        ids = sorted({v for face, g in zip(faces, groups) if g == group for v in face})
        return shape[ids].mean(axis=0)

    neck = joint('joint-neck')
    head_top = joint('joint-head-2')
    widen = getattr(recipe, 'HEAD_WIDEN', 1.0)
    shape[:, 0] *= 1 + (widen - 1) * smoothstep(neck[1] + 0.2, neck[1] + 1.0, shape[:, 1])
    shape[:, 0] *= 1 - (1 - getattr(recipe, 'SHOULDERS', 1.0)) * (1 - smoothstep(neck[1] - 0.6, neck[1] + 0.1, shape[:, 1]))
    # The skin may go on further down than it may show: below BUST_BELOW_NECK it sinks back behind the clothes, so
    # that the opening of a collar shows skin in its depth instead of the hollow inside of the clothes.
    CHEST_TO = getattr(recipe, 'SHELL_LOOK', {}).get('chest_to', 0) if SHELL else 0
    CHEST_BACK = getattr(recipe, 'SHELL_LOOK', {}).get('chest_back', 0.5)
    chest_from = neck[1] - recipe.BUST_BELOW_NECK
    cut_y = neck[1] - max(recipe.BUST_BELOW_NECK, CHEST_TO)
    cut_x = recipe.BUST_HALF_WIDTH

    def head_weight(points):
        return smoothstep(neck[1] - recipe.NECK_BLEND[0], neck[1] + recipe.NECK_BLEND[1], points[:, 1])

    def in_bust(points):
        return lambda face: all(points[v][1] > cut_y and abs(points[v][0]) < cut_x for v in face)

    # The armature: the chest stands, the head turns at the neck.
    arm_data = bpy.data.armatures.new('Figure')
    armature = bpy.data.objects.new('Figure', arm_data)
    bpy.context.collection.objects.link(armature)
    bpy.context.view_layer.objects.active = armature
    bpy.ops.object.mode_set(mode='EDIT')
    root = arm_data.edit_bones.new('Root')
    root.head = to_blender(np.array([[0, cut_y, 0]]))[0]
    root.tail = to_blender(np.array([[0, neck[1], 0]]))[0]
    pivot = arm_data.edit_bones.new('HeadPivot')
    pivot.head = to_blender(np.array([[0, neck[1], neck[2]]]))[0]
    pivot.tail = to_blender(np.array([[0, head_top[1], neck[2]]]))[0]
    pivot.parent = root
    bpy.ops.object.mode_set(mode='OBJECT')

    parts = [mh.Part(os.path.join(PACKS, path)) for path in recipe.PARTS.values()]
    def find_eyes():
        eye_points = parts[list(recipe.PARTS).index('eyes')].fit(shape)
        return np.array([eye_points[eye_points[:, 0] > 0].mean(axis=0), eye_points[eye_points[:, 0] < 0].mean(axis=0)])

    def find_mouth():
        press = target('visemes/viseme_PP', count)
        moved = np.linalg.norm(press, axis=1)
        lips = moved > moved.max() * 0.5
        return (shape[lips] * moved[lips, None]).sum(axis=0) / moved[lips].sum()

    if hasattr(recipe, 'FACE'):
        shape, _ = fit_face(shape, find_eyes(), find_mouth(), neck[1], recipe.FACE)
    if hasattr(recipe, 'PROFILE'):
        shape = fit_profile(shape, find_eyes(), neck[1], recipe.PROFILE)
    if hasattr(recipe, 'TEMPLATE') and not os.environ.get('NO_TEMPLATE'):
        SKIN_BY_COLOUR.update(getattr(recipe, 'TEMPLATE_SKIN', {}))
        moving = np.zeros(count)
        for name, low, high in (('faceunits/eyeBlinkLeft', 0.0, 0.12), ('faceunits/eyeBlinkRight', 0.0, 0.12),
                                ('visemes/viseme_PP', 0.75, 0.95)):
            reach = np.linalg.norm(target(name, count), axis=1)
            moving = np.maximum(moving, np.clip((reach / reach.max() - low) / (high - low), 0, 1))
        shape = fit_template(shape, [f for f, g in zip(faces, groups) if g == 'body'], find_eyes(), neck[1], recipe.TEMPLATE, moving)
    eyes = find_eyes()
    mouth = find_mouth()
    print('face', {k: round(float(v), 3) for k, v in face_measures(shape, eyes, mouth, neck[1]).items()})
    # 'own/mouthNarrow': the corners of the mouth come together and the lips push forward, for a round O. The base's
    # own shapes purse the lips but leave the mouth at its full width.
    skin_ids = np.unique([v for f, g in zip(faces, groups) if g == 'body' for v in f])
    aside, above = shape[skin_ids][:, 0] - mouth[0], shape[skin_ids][:, 1] - mouth[1]
    near_lips = np.exp(-(aside / 0.42) ** 2 - (above / np.where(above < 0, 0.17, 0.28)) ** 2) * smoothstep(mouth[2] - 0.7, mouth[2] - 0.45, shape[skin_ids][:, 2])
    for name, mix in own.items():
        if mix.get('own/mouthNarrow'):
            morphs[name][skin_ids, 0] -= mix['own/mouthNarrow'] * 0.5 * aside * near_lips
            morphs[name][skin_ids, 2] += mix['own/mouthNarrow'] * 0.05 * near_lips
        if mix.get('own/mouthRound'):
            # 'own/mouthRound': the lips part by the same measure across their width, so the opening is round, not a lozenge.
            # Which points are lip, inner side included, is told by the base's own lip shapes.
            flat = 1 - smoothstep(0.12, 0.3, np.abs(aside))
            for names, way, far in ((('faceunits/mouthLowerDownLeft', 'faceunits/mouthLowerDownRight'), -1, 0.07),
                                    (('faceunits/mouthUpperUpLeft', 'faceunits/mouthUpperUpRight'), 1, 0.02)):
                lip = np.linalg.norm(sum(target(n, count) for n in names), axis=1)[skin_ids]
                morphs[name][skin_ids, 1] += way * mix['own/mouthRound'] * far * flat * np.clip(lip / (0.4 * lip.max()), 0, 1)
        if mix.get('own/molarsBack') and FITTED.get('teeth_ids') is not None:
            # 'own/molarsBack': the side teeth draw back out of sight, the front teeth stay.
            ids = FITTED['teeth_ids']
            morphs[name][ids, 2] -= mix['own/molarsBack'] * 0.9 * smoothstep(0.11, 0.15, np.abs(shape[ids][:, 0] - mouth[0]))
        if mix.get('own/teethDown') and FITTED.get('teeth_ids') is not None:
            morphs[name][FITTED['teeth_ids'], 1] -= mix['own/teethDown']
        if mix.get('own/teethBack') and FITTED.get('teeth_ids') is not None:
            # 'own/teethBack': the teeth draw back behind the dark of the mouth (1 = out of sight); negative brings them forward.
            morphs[name][FITTED['teeth_ids'], 2] -= mix['own/teethBack'] * 0.9

    hidden = set()
    for part, key in zip(parts, recipe.PARTS):
        if recipe.LOOK[key].get('hides_body'):
            # Only what the garment really covers: above its cut the skin stays.
            limit = neck[1] + recipe.LOOK[key].get('below_neck', 0.2) - 0.15
            hidden.update(v for v in part.delete if shape[v][1] < limit)

    # The body.
    body_faces = [i for i, g in enumerate(groups) if g == 'body']
    b_faces = [faces[i] for i in body_faces]
    b_uvs = [face_uvs[i] for i in body_faces]
    bust = in_bust(shape)
    inside = None
    if getattr(recipe, 'MOUTH_OPEN_BACK', False) or SHELL:
        # The base's own bag behind the lips hides the teeth; it goes, a dark back wall takes its place.
        facing = np.zeros_like(shape)
        for face in b_faces:
            pts = shape[face]
            facing[face] += np.cross(pts[1] - pts[0], pts[2] - pts[0])
        facing = facing[:, 2] / np.maximum(1e-9, np.linalg.norm(facing, axis=1))
        if facing[np.argmax(shape[:, 2])] < 0:
            facing = -facing

        def bag(face):
            pts = shape[face]
            return facing[face].mean() < 0.25 and (np.abs(pts[:, 0]) < 0.42).all() and (np.abs(pts[:, 1] - mouth[1]) < 0.45).all() and (pts[:, 1] > mouth[1] - 0.3).all() \
                and (pts[:, 2] < mouth[2] - 0.13).all() and (pts[:, 2] > mouth[2] - 1.1).all()
        plain = bust
        bust = lambda face: plain(face) and not bag(face)
        if SHELL:
            # Here the bag stays, as the dark inside of the mouth: an opening must read as one, in grey too.
            def bag(face):
                pts = shape[face]
                return (np.abs(pts[:, 0]) < 0.42).all() and (np.abs(pts[:, 1] - mouth[1]) < 0.45).all() \
                    and (pts[:, 2] < mouth[2] - 0.2).all() and (pts[:, 2] > mouth[2] - 1.1).all()
            # Not its throat end: the template's neck is slimmer, there it would come out under the jaw. The bowl below covers the view.
            half = getattr(recipe, 'SHELL_LOOK', {}).get('inside_half_width', 9.0)      # a slim jaw: the bag would come out through the cheeks
            inside = compact(shape, b_faces, b_uvs, lambda face: plain(face) and bag(face) and shape[face][:, 1].min() > mouth[1] - getattr(recipe, 'SHELL_LOOK', {}).get('inside_floor', 0.2) and shape[face][:, 2].min() > mouth[2] - 0.75
                             and np.abs(shape[face][:, 0] - mouth[0]).max() < half)
            # ... all of it: whatever lies behind the lips and has skin in front of it, seen from the front.
            import trimesh
            centre = np.array([shape[f].mean(axis=0) for f in b_faces])
            behind = (centre[:, 2] < mouth[2] - 0.1) & (centre[:, 2] > mouth[2] - 1.4) & (np.abs(centre[:, 0]) < 0.6) \
                & (centre[:, 1] < mouth[1] + 0.2) & (centre[:, 1] > mouth[1] - 0.4)
            tris = [[f[0], f[k], f[k + 1]] for f in b_faces for k in range(1, len(f) - 1)]
            hull = trimesh.Trimesh(shape, tris, process=False)
            seed = np.zeros(len(b_faces), bool)
            cand = np.flatnonzero(behind)
            shut = np.ones(len(cand), bool)
            for way in ((0, 0, 1.0), (1.0, 0, 0), (-1.0, 0, 0), (0, -1.0, 0), (0.6, 0, 0.8), (-0.6, 0, 0.8)):
                # Skin on the outside looks out freely one way or another; the inside of the mouth does not.
                shut &= hull.ray.intersects_any(centre[cand] + 0.02 * np.array(way), np.tile(way, (len(cand), 1)))
            # ... and it looks inwards, at the middle of the mouth; a cheek that the neck or an ear stands in front of looks out.
            turned = -1.0 if hull.face_normals[hull.nearest.on_surface([shape[np.argmax(shape[:, 2])]])[2][0]][2] < 0 else 1.0
            first = np.cumsum([0] + [len(f) - 2 for f in b_faces])[:-1]
            outward = turned * hull.face_normals[first[cand]]
            inward = (outward * (centre[cand] - np.array([mouth[0], mouth[1], mouth[2] - 0.4]))).sum(axis=1) < 0
            # A slim face: parts of the bag stand free beside the jaw and would show their raw red there. They go.
            loose = {tuple(b_faces[f]) for f in cand[inward & ~shut & (centre[cand][:, 2] < mouth[2] - 0.25)]} \
                if getattr(recipe, 'SHELL_LOOK', {}).get('loose_bag_goes') else set()
            shut &= inward
            seed[cand] = shut
            chosen = {tuple(b_faces[f]) for f in np.flatnonzero(seed)}
            bag = lambda face: tuple(face) in chosen
            if loose:
                print('mouth bag: loose faces dropped', len(loose))
                kept_plain = plain
                plain = lambda face: kept_plain(face) and tuple(face) not in loose
                bust = lambda face: plain(face) and not bag(face)
            print('mouth inside:', len(chosen), 'faces')
            global INNER_FACES
            INNER_FACES = chosen
    if SHELL and FITTED:
        # Only the face is the animatable skin; skull, ears and neck are the template's.
        whole = bust
        bust = lambda face: whole(face) and any(FITTED['keep'][v] for v in face)
        if getattr(recipe, 'SHELL_LOOK', {}).get('skull_top'):
            # Flat hair: the base's skull would stand out through it. Above the forehead and behind it the head ends.
            top_, back_ = FITTED['level'] + recipe.SHELL_LOOK['skull_top'] * FITTED['span'], FITTED['depth'] - recipe.SHELL_LOOK.get('skull_back', 1.5) * FITTED['span']
            capped = bust
            bust = lambda face: capped(face) and shape[face][:, 1].max() < top_ and not (shape[face][:, 1].max() > FITTED['level'] + 0.25 * FITTED['span'] and shape[face][:, 2].min() < back_)
        # What the base's own suit would hide does not count here: the neck runs on into the template's collar.
        hidden = {v for v in hidden if shape[v][1] < FITTED['level'] - 3.6 * FITTED['span'] or shape[v][2] < FITTED['depth'] - 2.2 * FITTED['span']}      # the nape stays under the collar
    if SHELL and FITTED and FITTED.get('tint') is not None and getattr(recipe, 'SHELL_LOOK', {}).get('side_hair_stays'):
        # At the side of the head the template's hair lies flat on the temple and falls over the ear. The animatable
        # head's own side (the base's temple and ear) would stand out through it as a bulge: there it is tucked in
        # under the hair. Below the hair (the lobe) it stays as it is.
        import trimesh
        from scipy.spatial import cKDTree
        sp_, mid_ = FITTED['span'], eyes[:, 0].mean()
        tp_ = FITTED['points']
        tn_ = np.array(trimesh.Trimesh(tp_, FITTED['faces'], process=False).vertex_normals)
        rel_ = (tp_ - (mid_, FITTED['level'], FITTED['depth'])) / sp_
        tn_ *= np.where(tn_[:, 0] * rel_[:, 0] < 0, -1, 1)[:, None]
        tint_ = FITTED['tint'] / 255.0
        colour_ = (tint_.max(axis=1) - tint_.min(axis=1)) / (tint_.max(axis=1) + 1e-6)
        hairy = (np.abs(rel_[:, 0]) > 0.75) & (rel_[:, 1] > -0.7) & (rel_[:, 2] < -0.35) & ((colour_ < recipe.SHELL_LOOK['side_hair_stays']) | ~FITTED['t_skin'])
        ids_ = FITTED['skin_ids']
        q_ = shape[ids_]
        far_, hit_ = cKDTree(tp_[hairy]).query(q_)
        n_ = tn_[hairy][hit_]
        off_ = ((q_ - tp_[hairy][hit_]) * n_).sum(axis=1)
        sink_ = recipe.SHELL_LOOK.get('side_hair_sink', 0.04) * sp_
        at_side = (np.abs(q_[:, 0] - mid_) > 0.7 * sp_) & (q_[:, 2] < FITTED['depth'] - 0.3 * sp_)
        move_ = np.where(at_side & (far_ < 0.35 * sp_) & (off_ > -sink_), -(off_ + sink_), 0.0)
        # Between the cheek and the ear the template's surface is the side of the face itself (bare or with hair lying
        # flat on it). The base's own side lies partly under it, partly bulges out before the ear: there the head
        # takes the template's run, in and out, so that cheek, temple and the root of the ear are one even surface.
        side_all = (np.abs(rel_[:, 0]) > 0.6) & (rel_[:, 1] > -1.4) & (rel_[:, 1] < 0.6) & (rel_[:, 2] < -0.25)
        far2_, hit2_ = cKDTree(tp_[side_all]).query(q_)
        n2_ = tn_[side_all][hit2_]
        off2_ = ((q_ - tp_[side_all][hit2_]) * n2_).sum(axis=1)
        out_ = np.abs(q_[:, 0] - mid_)
        band_ = (q_[:, 1] < FITTED['level'] + 0.4 * sp_) & (q_[:, 1] > FITTED['level'] - 1.5 * sp_) & (q_[:, 2] < FITTED['depth'] - 1.0 * sp_)
        ear_front = q_[band_ & (out_ > np.percentile(out_[band_], 97))][:, 2].max() if band_.any() else FITTED['depth'] - 1.3 * sp_
        height_ = (q_[:, 1] - FITTED['level']) / sp_
        cheek_side = smoothstep(ear_front, ear_front + 0.12 * sp_, q_[:, 2]) * (1 - smoothstep(FITTED['depth'] - 0.55 * sp_, FITTED['depth'] - 0.3 * sp_, q_[:, 2])) \
            * smoothstep(0.65, 0.8, out_ / sp_) * smoothstep(-1.3, -1.0, height_) * (1 - smoothstep(0.2, 0.5, height_))
        run_ = np.where(far2_ < 0.3 * sp_, -(off2_ + 0.25 * sink_), 0.0) * cheek_side
        print('side of the face laid onto the template: points', int((np.abs(run_) > 0.005 * sp_).sum()), 'in by up to', round(float(-run_.min() / sp_), 3),
              'out by up to', round(float(run_.max() / sp_), 3), 'eye distances; ear begins at depth', round(float((ear_front - FITTED['depth']) / sp_), 2))
        tucked_ = move_ < -1e-6
        move_ = np.where(tucked_, np.minimum(move_, run_), run_)
        n_ = np.where((tucked_ | (cheek_side < 1e-6))[:, None], n_, n2_)
        # Evened over the neighbours, so that no crease stands where the tucking begins.
        _, around_ = cKDTree(q_).query(q_, k=9)
        even_ = move_.copy()
        for _ in range(4):
            even_ = even_[around_].mean(axis=1)
        move_ = np.where(tucked_, np.minimum(move_, even_), even_)
        shape[ids_] += n_ * move_[:, None]
        # The base's ears stand off further than a portrait shows them: they are laid closer to the head.
        closer_ = recipe.SHELL_LOOK.get('ears_closer', 0)
        if closer_:
            q_ = shape[ids_]
            out_ = q_[:, 0] - mid_
            in_band = smoothstep(-1.6, -1.4, (q_[:, 1] - FITTED['level']) / sp_) * (1 - smoothstep(0.4, 0.6, (q_[:, 1] - FITTED['level']) / sp_)) \
                * (1 - smoothstep(ear_front - 0.05 * sp_, ear_front + 0.1 * sp_, q_[:, 2]))
            for side_ in (1, -1):
                here_ = (out_ * side_ > 0) & (in_band > 0.5)
                wall_ = np.percentile(out_[here_] * side_, 50)
                over_ = np.maximum(out_ * side_ - wall_, 0)
                shape[ids_, 0] -= side_ * over_ * closer_ * in_band * (out_ * side_ > 0)
        if recipe.SHELL_LOOK.get('cheek_side_even'):
            # Between cheek and ear the laid-on skin can stand in facets: it is evened there (not the ear itself).
            for _ in range(int(recipe.SHELL_LOOK['cheek_side_even'])):
                q_ = shape[ids_]
                rel_ = (q_ - np.array([mid_, FITTED['level'], FITTED['depth']])) / sp_
                there_ = smoothstep(0.6, 0.8, np.abs(rel_[:, 0])) * smoothstep(-1.7, -1.4, rel_[:, 1]) * (1 - smoothstep(0.2, 0.5, rel_[:, 1])) \
                    * (1 - smoothstep(-0.6, -0.4, rel_[:, 2])) * smoothstep(ear_front - 0.1 * sp_, ear_front + 0.1 * sp_, q_[:, 2])
                shape[ids_] += (q_[around_].mean(axis=1) - q_) * (0.6 * there_)[:, None]
        FITTED['skin'] = shape[ids_].copy()
        print('side of the head tucked under the hair: points', int((move_ < -0.005 * sp_).sum()), 'deepest', round(float(-move_.min() / sp_), 3), 'eye distances')
    used, c_faces, c_uvs = compact(shape, b_faces, b_uvs, lambda face: bust(face) and not any(v in hidden for v in face))
    look = recipe.LOOK['skin']
    skin = prepare_texture(os.path.join(PACKS, look['texture']), 'skin', out_dir, look.get('size', 2048),
                           adjust=look.get('adjust'))
    if look.get('portrait'):
        skin = bake_portrait(skin, shape, b_faces, uvs, b_uvs, eyes, mouth, look['portrait'], out_dir)
    under_hair = None
    if SHELL and not CLAY and FITTED.get('tint') is not None:
        # Where the template's hair lies on the head the skin below is dark, like a scalp under hair: holes and
        # thin places in the hair then show hair colour, not bare skin.
        from scipy.spatial import cKDTree
        tone = FITTED['tint'] / 255.0
        high = (FITTED['level'] - FITTED['points'][:, 1]) / FITTED['span']
        t_hair = ((tone.max(axis=1) - tone.min(axis=1)) < 0.3 * tone.max(axis=1)) & (high < 2.2) & ~FITTED['t_skin']
        # A point of the head is scalp where the nearest thing on the template is hair; under a fringe that stands off
        # the forehead the nearest thing is the forehead itself, so it stays skin.
        _, nearest = cKDTree(FITTED['points']).query(shape[used])
        under_hair = t_hair[nearest].astype(float)
        # ... and where hair hangs in front of it: under the fringe the forehead is in the hair's shade, seen from the front.
        import trimesh
        fringe = trimesh.Trimesh(FITTED['points'], FITTED['faces'][t_hair[FITTED['faces']].all(axis=1)], process=False)
        upper = np.flatnonzero((shape[used][:, 1] > FITTED['level'] + 0.3 * FITTED['span']) & (shape[used][:, 2] > FITTED['depth'] - 1.6 * FITTED['span']))
        covered = np.zeros(len(upper))
        for way in ((0, 0, 1.0), (0, 0.25, 0.97), (0.2, 0.1, 0.97), (-0.2, 0.1, 0.97)):
            covered += fringe.ray.intersects_any(shape[used][upper] + 0.01 * np.array(way), np.tile(way, (len(upper), 1)))
        under_hair[upper] = np.maximum(under_hair[upper], covered >= 3)
        # The back of the skull is never seen bare: through a gap in the hair it shows dark.
        deep = smoothstep(FITTED['depth'] - 1.1 * FITTED['span'], FITTED['depth'] - 1.5 * FITTED['span'], shape[used][:, 2]) * (shape[used][:, 1] > FITTED['level'] - 0.3 * FITTED['span'])
        under_hair = np.maximum(under_hair, deep)
        index = {v: i for i, v in enumerate(used)}
        for _ in range(2):
            total, n = under_hair.copy(), np.ones(len(used))
            for face in c_faces:
                mean = under_hair[face].mean()
                total[face] += mean
                n[face] += 1
            under_hair = total / n
        under_hair = smoothstep(0.3, 0.7, under_hair) * (1 - smoothstep(0.4, 0.8, FITTED['weight'][used]))
        if getattr(recipe, 'SHELL_LOOK', {}).get('ears_clear'):
            # An ear stands out of the hair and is skin all over: the shade of the scalp would lie on its rim as dark spikes.
            q_ = shape[used]
            band_ = (q_[:, 1] < FITTED['level'] + 0.4 * FITTED['span']) & (q_[:, 1] > FITTED['level'] - 1.5 * FITTED['span']) \
                & (q_[:, 2] < FITTED['depth'] - 1.0 * FITTED['span'])
            out_ = np.abs(q_[:, 0] - eyes[:, 0].mean())
            is_ear = band_ & (out_ > np.percentile(out_[band_], 80))
            under_hair = under_hair * (1 - is_ear)
            print('ears kept free of the scalp shade: points', int(is_ear.sum()))
    b_points = shape[used].copy()
    if SHELL and FITTED and getattr(recipe, 'SHELL_LOOK', {}).get('neck_half_width'):
        # Below the neck the base's skin runs out into the shoulders; under a collar that lies close it would come
        # out beside it. There it is held as slim as the neck (recipe 'neck_half_width', in eye distances).
        mid_x = eyes[:, 0].mean()
        slim_ = smoothstep(0.0, 0.5, (FITTED['level'] - 2.0 * FITTED['span'] - b_points[:, 1]) / FITTED['span'])
        off_x = b_points[:, 0] - mid_x
        held = np.sign(off_x) * np.minimum(np.abs(off_x), recipe.SHELL_LOOK['neck_half_width'] * FITTED['span'])
        b_points[:, 0] = mid_x + off_x + (held - off_x) * slim_
    if CHEST_TO:
        sunk = 1 - smoothstep(chest_from - 0.45, chest_from + 0.05, b_points[:, 1])
        b_points[:, 2] -= CHEST_BACK * sunk
        b_points[:, 0] *= 1 - 0.3 * sunk
        print('chest sunk behind the clothes: points', int((sunk > 0.5).sum()))
    body = add_object('Body', b_points, c_faces, uvs, c_uvs, {k: d[used] for k, d in morphs.items()},
                      head_weight(shape[used]), material('Skin', skin, roughness=look.get('roughness', 0.55), vertex_colours=under_hair is not None), armature)
    if under_hair is not None:
        paint = body.data.color_attributes.new('Col', 'FLOAT_COLOR', 'POINT')
        scalp = 1 - under_hair[:, None] * (1 - np.array(getattr(recipe, 'SHELL_LOOK', {}).get('scalp', (0.42, 0.55, 0.76))))
        scalp = scalp * (1 - 0.65 * deep[:, None] * under_hair[:, None])
        # At the temples the hair lies flat on the head and falls in front of the ear: there it is painted on the skin.
        sp_, lv_, dp_ = FITTED['span'], FITTED['level'], FITTED['depth']
        q = shape[used]
        ragged = 0.06 * sp_ * np.sin(q[:, 1] * 40 / sp_ * 0.5 + q[:, 2] * 9)
        temple = smoothstep(0.98 * sp_, 1.08 * sp_, np.abs(q[:, 0] - eyes[:, 0].mean())) \
            * smoothstep(dp_ - 0.75 * sp_, dp_ - 0.95 * sp_, q[:, 2] + ragged) * smoothstep(dp_ - 1.75 * sp_, dp_ - 1.55 * sp_, q[:, 2]) \
            * smoothstep(lv_ - 0.45 * sp_, lv_ - 0.15 * sp_, q[:, 1] + ragged + 0.55 * sp_ * smoothstep(dp_ - 1.1 * sp_, dp_ - 1.35 * sp_, q[:, 2]))
        print('temple hair painted on: points', int((temple > 0.5).sum()))
        scalp = scalp * (1 - temple[:, None] * (1 - np.array(getattr(recipe, 'SHELL_LOOK', {}).get('temple', (0.0, 1.0, 0.0) if os.environ.get('TEMPLE_GREEN') else (0.30, 0.34, 0.42)))))
        if getattr(recipe, 'SHELL_LOOK', {}).get('beard'):
            # The portrait paints the beard on the front of the face; along the jaw to the ears it is shaded on.
            q = shape[used]
            dn = (FITTED['level'] - q[:, 1]) / FITTED['span']
            sd = np.abs(q[:, 0] - eyes[:, 0].mean()) / FITTED['span']
            grain = 0.08 * np.sin(q[:, 1] * 31 + q[:, 2] * 17)
            jaw = smoothstep(0.55, 0.8, sd) * smoothstep(0.75, 1.15, dn + grain + 0.5 * (sd - 0.8)) * (1 - smoothstep(1.95, 2.2, dn + grain)) \
                * smoothstep(FITTED['depth'] - 1.75 * FITTED['span'], FITTED['depth'] - 1.5 * FITTED['span'], q[:, 2])
            scalp = scalp * (1 - 0.55 * jaw[:, None] * (1 - np.array((0.42, 0.40, 0.42))))
        if 'eyeBlink' in morphs:
            # The rim of the upper lid is dark like a row of lashes, the lid above it lightly shaded.
            travel = np.linalg.norm(morphs['eyeBlink'][used], axis=1)
            travel = travel / travel.max()
            lash = smoothstep(0.57, 0.72, travel)[:, None]
            print('lash line: points', int((lash > 0.5).sum()), 'shade', int((travel > 0.4).sum()), 'of', len(used))
            shade = (smoothstep(0.08, 0.35, travel) * 0.12)[:, None]
            print('blink travel', np.round(np.percentile(travel[travel > 0.02], [50, 75, 90, 97, 100]), 2))
            scalp = scalp * (1 - shade * (1 - np.array((0.55, 0.42, 0.40)))) * (1 - lash * (1 - np.array((0.10, 0.07, 0.06))))
        paint.data.foreach_set('color', np.concatenate([scalp, np.ones((len(used), 1))], axis=1).reshape(-1))
        body.data.color_attributes.active_color = paint
    if inside is not None and len(inside[0]):
        add_object('MouthInside', shape[inside[0]], inside[1], uvs, inside[2], {k: d[inside[0]] for k, d in morphs.items()},
                   head_weight(shape[inside[0]]), material('MouthInside', colour=(0.05, 0.015, 0.015), roughness=1.0, two_sided=True), armature)

    for part, key in zip(parts, recipe.PARTS):
        look = recipe.LOOK[key]
        fitted = part.fit(shape)
        keep = in_bust(fitted)
        if look.get('below_neck') is not None:
            plain_keep, limit = keep, neck[1] + look['below_neck']
            keep = lambda face, plain_keep=plain_keep, limit=limit, fitted=fitted: plain_keep(face) and all(fitted[v][1] < limit for v in face)
        if key == 'teeth' and SHELL and getattr(recipe, 'TEETH_CUT_BELOW', None):
            # With a short chin the base of the lower gums would come out under the jaw: it is never seen and goes.
            plain_teeth, cut = keep, recipe.TEETH_CUT_BELOW
            keep = lambda face, plain_teeth=plain_teeth, cut=cut, fitted=fitted: plain_teeth(face) and fitted[face][:, 1].mean() > mouth[1] - cut \
                and not fitted[face][:, 2].mean() < mouth[2] - 0.5
        p_faces, p_uvs = part.faces, part.face_uvs
        if look.get('solid_only'):
            # Drops the faces that lie on see-through parts of the picture (the glass layer over an eye): the
            # engine would let them cover what lies behind.
            cover = np.asarray(Image.open(os.path.join(PACKS, look['texture'])).convert('RGBA'))[:, :, 3]
            def solid(face_uv):
                u, v = np.mean([part.uvs[i] for i in face_uv], axis=0)
                x = min(cover.shape[1] - 1, max(0, int(u * cover.shape[1])))
                y = min(cover.shape[0] - 1, max(0, int((1 - v) * cover.shape[0])))
                return cover[y, x] > 128
            chosen = [i for i in range(len(p_faces)) if solid(p_uvs[i])]
            p_faces, p_uvs = [p_faces[i] for i in chosen], [p_uvs[i] for i in chosen]
        used, c_faces, c_uvs = compact(fitted, p_faces, p_uvs, keep)
        if key == 'teeth' and len(used) and SHELL:
            import trimesh
            skin_hull = trimesh.Trimesh(shape, [[f[0], f[k], f[k + 1]] for f in b_faces for k in range(1, len(f) - 1)], process=False)
            pts = fitted[used]
            free = ~skin_hull.ray.intersects_any(pts, np.tile((0.0, 0.0, 1.0), (len(pts), 1)))
            print('teeth: points seen from the front at rest', int(free.sum()), 'of', len(pts), 'x', np.round(np.percentile(pts[free][:, 0], [0, 50, 100]), 3) if free.any() else '',
                  'y - mouth', np.round(np.percentile(pts[free][:, 1] - mouth[1], [0, 50, 100]), 3) if free.any() else '', 'z - mouth', np.round(np.percentile(pts[free][:, 2] - mouth[2], [0, 50, 100]), 3) if free.any() else '',
                  'all y', np.round(np.percentile(pts[:, 1] - mouth[1], [0, 50, 100]), 3), 'all z', np.round(np.percentile(pts[:, 2] - mouth[2], [0, 50, 100]), 3))
        if key == 'eyes' and len(used):
            print('eyes: front of the balls at', round(float(fitted[used][:, 2].max()), 3), 'lids at', np.round(eyes[:, 2], 3), 'kept points', len(used))
        if not len(used):
            continue
        part_morphs = {}
        for name, delta in ({} if look.get('rigid') else morphs).items():
            moved = part.fit(shape + delta) - fitted
            if np.abs(moved[used]).max() > 1e-4:
                part_morphs[name] = moved[used]
        source = look.get('texture') and os.path.join(PACKS, look['texture']) or part.texture()
        texture = prepare_texture(source, key, out_dir, look.get('size', 1024), tint=look.get('tint'),
                                  keep_alpha=bool(look.get('alpha')), adjust=look.get('adjust')) if source else None
        mat = material(key.capitalize(), texture, colour=look.get('colour', (0.8, 0.8, 0.8)),
                       roughness=look.get('roughness', 0.6), alpha=look.get('alpha'),
                       two_sided=look.get('two_sided', False), vertex_colours=key == 'teeth' and SHELL and not CLAY and bool(texture))
        weights = np.zeros(len(used)) if look.get('stands') else head_weight(fitted[used])
        made = add_object(key.capitalize(), fitted[used], c_faces, part.uvs, c_uvs, part_morphs, weights, mat, armature)
        if key == 'teeth' and SHELL and not CLAY and texture:
            # Inside the mouth it is dark: only the front teeth catch light, the back teeth stand in shadow.
            aside_ = np.abs(fitted[used][:, 0] - mouth[0])
            lit = (1 - smoothstep(0.09, 0.16, aside_)) ** 2 * np.ones(len(used))
            lit = lit * (1 - 0.6 * smoothstep(mouth[2] - 0.2, mouth[2] - 0.45, fitted[used][:, 2]))
            print('teeth shade: aside', np.round(np.percentile(aside_, [0, 25, 50, 75, 100]), 3), 'lit', np.round(np.percentile(lit, [0, 25, 50, 75, 100]), 3), 'points', len(used), len(made.data.vertices))
            paint = made.data.color_attributes.new('Col', 'FLOAT_COLOR', 'POINT')
            paint.data.foreach_set('color', np.concatenate([np.repeat(lit[:, None], 3, axis=1), np.ones((len(used), 1))], axis=1).reshape(-1))
            made.data.color_attributes.active_color = paint

    if SHELL:
        # A dark bowl behind the teeth: the template is hollow, without it one looks through the open mouth into the head.
        rim, back = np.linspace(0, 2 * np.pi, 24, endpoint=False), np.linspace(0, np.pi / 2, 7)
        wide = getattr(recipe, 'SHELL_LOOK', {}).get('bowl', 0.28)       # narrower for a slim lower face
        bowl = np.array([[wide * np.cos(b) * np.cos(r), mouth[1] + 0.02 + 0.2 * np.cos(b) * np.sin(r), mouth[2] - 0.36 - 0.4 * np.sin(b)]
                         for b in back for r in rim])
        b_quads = [[i * 24 + j, i * 24 + (j + 1) % 24, (i + 1) * 24 + (j + 1) % 24, (i + 1) * 24 + j] for i in range(6) for j in range(24)]
        add_object('MouthBack', bowl, b_quads, np.zeros((1, 2)), [[0, 0, 0, 0]] * len(b_quads), {}, np.ones(len(bowl)),
                   material('MouthBack', colour=(0.05, 0.015, 0.015), roughness=1.0, two_sided=True), armature)

    if SHELL and FITTED and not os.environ.get('NO_SHELL'):
        from scipy.spatial import cKDTree
        # Everything of the template except its face: hair, ears, scarf, blazer. The face is the animatable one.
        near, hit = cKDTree(FITTED['skin']).query(FITTED['points'])
        # Skin of the template lies on the animatable skin or just under it; hair and cloth stand off it.
        off = ((FITTED['points'] - FITTED['skin'][hit]) * FITTED['normals'][hit]).sum(axis=1)
        is_face = (FITTED['face'][hit] > 0.8) & (near < 0.3 * FITTED['span']) & (off < 0.13 * FITTED['span'])
        keep = ~is_face[FITTED['faces']].all(axis=1)
        if FITTED['coloured']:
            # The template's skin goes wherever the animatable skin lies under it.
            there = FITTED['zone'][hit] > 0.6
            bare = FITTED['t_skin'] & (near < 0.12 * FITTED['span']) & there
            # Shadowed skin has no telling colour: what lies flat on the animatable skin goes as well.
            # (Not the grey hair that lies flat on the temples and falls in front of the ears.)
            tint_ = FITTED['tint'] / 255.0
            flat_hair = ((tint_.max(axis=1) - tint_.min(axis=1)) < 0.18 * tint_.max(axis=1)) & (FITTED['down'][hit] < 1.3) \
                & (np.abs(FITTED['points'][:, 0] - eyes[:, 0].mean()) > 0.85 * FITTED['span'])
            print('temple hair kept: points', int((flat_hair & there & ~FITTED['t_warm'] & (near < 0.08 * FITTED['span'])).sum()))
            bare |= there & ~FITTED['t_warm'] & ~flat_hair & (near < 0.08 * FITTED['span']) & (np.abs(off) < 0.045 * FITTED['span'])
            # On the neck there is no hair to spare: all of the template's neck goes.
            bare |= there & (~FITTED['t_warm'] | (np.abs(off) < 0.07 * FITTED['span'])) & (near < 0.2 * FITTED['span']) & (FITTED['down'][hit] > 1.65) & (FITTED['down'][hit] < getattr(recipe, 'SHELL_LOOK', {}).get('neck_to', 3.3)) \
                & (np.abs(FITTED['points'][:, 0]) < 1.2 * FITTED['span']) & (FITTED['points'][:, 2] > FITTED['depth'] - 3.0 * FITTED['span']) \
                & (FITTED['points'][:, 1] > FITTED['level'] - 3.5 * FITTED['span'])
            # The opening of the scarf under the chin: whatever of the template hangs there is neck in shadow.
            t_down = (FITTED['level'] - FITTED['points'][:, 1]) / FITTED['span']
            bare |= (t_down > 1.9) & (t_down < 2.65) & (np.abs(FITTED['points'][:, 0]) < 0.4 * FITTED['span']) \
                & (FITTED['points'][:, 2] > FITTED['depth'] - 1.5 * FITTED['span'])
            # With the skin going on behind the clothes, whatever skin the template still shows below the chin goes:
            # it would stand in front of the animatable skin with a ledge.
            if CHEST_TO:
                # (Also thin strips of it above a neckline, which the evened telling of skin misses.)
                share_ = FITTED['tint'] / np.maximum(FITTED['tint'].sum(axis=1, keepdims=True), 1)
                strip_ = (share_[:, 0] > 0.39) & (share_[:, 2] > 0.205) & (FITTED['tint'].max(axis=1) > 110) & (t_down > 2.6) \
                    & (np.abs(FITTED['points'][:, 0] - eyes[:, 0].mean()) < 0.9 * FITTED['span']) & bool(SKIN_BY_COLOUR.get('neck_down'))
                bare |= (FITTED['t_skin'] | strip_) & (t_down > 1.9) & (np.abs(FITTED['points'][:, 0] - eyes[:, 0].mean()) < 1.3 * FITTED['span']) \
                    & (FITTED['points'][:, 2] > FITTED['depth'] - 3.0 * FITTED['span'])
            # The template's forehead up to its hair: the animatable head lies under it and carries the portrait's hair line.
            bare |= FITTED['t_skin'] & (t_down < -0.3) & (np.abs(FITTED['points'][:, 0] - eyes[:, 0].mean()) < 1.0 * FITTED['span']) \
                & (FITTED['points'][:, 2] > FITTED['depth'] - 1.3 * FITTED['span'])
            # The middle of the face is the animatable head's alone: brows, lids and whatever else of the template stands
            # there dark (so not told as skin) would lie on it as a patch.
            x_off = np.abs(FITTED['points'][:, 0] - eyes[:, 0].mean()) / FITTED['span']
            # A fringe that falls beside the brows stays: there the box ends lower (recipe 'fringe_stays').
            box_top = np.where(x_off > 0.5, -getattr(recipe, 'SHELL_LOOK', {}).get('fringe_stays', 0.55), -0.55) if getattr(recipe, 'SHELL_LOOK', {}).get('fringe_stays') is not None else -0.55
            bare |= (t_down > box_top) & (t_down < 1.7) & (x_off < 0.9) & (FITTED['points'][:, 2] > FITTED['depth'] - 0.9 * FITTED['span'])
            if getattr(recipe, 'SHELL_LOOK', {}).get('beard'):
                # A beard is dark and lies on the skin: it is painted on the face, the template's goes.
                bare |= ~FITTED['t_skin'] & (near < 0.2 * FITTED['span']) & (t_down > 0.2) & (t_down < 2.3) & (x_off < 1.3) \
                    & (FITTED['points'][:, 2] > FITTED['depth'] - 1.7 * FITTED['span'])
            if getattr(recipe, 'SHELL_LOOK', {}).get('flat_goes'):
                # Below the eyes whatever lies flat on the animatable skin is skin, whatever its colour (shadow, a tan).
                bare |= there & (near < 0.1 * FITTED['span']) & (np.abs(off) < 0.06 * FITTED['span']) & (t_down > 0.3)
            # The template's own lips (red, so not told as skin) would stand behind the animatable ones and show in the open mouth.
            bare |= (t_down > 0.8) & (t_down < 1.5) & (np.abs(FITTED['points'][:, 0]) < 0.65 * FITTED['span']) \
                & (FITTED['points'][:, 2] > FITTED['depth'] - 1.2 * FITTED['span'])
            if getattr(recipe, 'SHELL_LOOK', {}).get('ears_clear'):
                # The ears are the animatable head's own. Whatever of the template stands on them, in front of them or
                # hangs down from them (its own ear, shards of hair, an earring that came out as a lump) goes. Hair
                # behind the ear stays.
                sk, sp_ = FITTED['skin'], FITTED['span']
                mid_ = eyes[:, 0].mean()
                band = (sk[:, 1] < FITTED['level'] + 0.4 * sp_) & (sk[:, 1] > FITTED['level'] - 1.5 * sp_) & (sk[:, 2] < FITTED['depth'] - 1.0 * sp_)
                pts_ = FITTED['points']
                for side in (1, -1):
                    out_ = (sk[:, 0] - mid_) * side
                    ear = band & (out_ > np.percentile(out_[band], 97))
                    e = sk[ear]
                    top_, lobe, front_, back_ = e[:, 1].max(), e[:, 1].min(), e[:, 2].max(), e[:, 2].min()
                    inner = np.percentile(out_[ear], 5)
                    look_ = getattr(recipe, 'SHELL_LOOK', {})
                    # How much of the ear is freed: all of it under short hair, the lower part where hair falls over it.
                    upto = lobe + (top_ - lobe) * look_.get('ears_clear_upto', 1.0) + 0.05 * sp_
                    gone = ((pts_[:, 0] - mid_) * side > inner - 0.12 * sp_) & (pts_[:, 1] < upto) \
                        & (pts_[:, 1] > lobe - look_.get('ears_clear_below', 0.7) * sp_) \
                        & (pts_[:, 2] < front_ + look_.get('ears_clear_front', 0.45) * sp_) & (pts_[:, 2] > back_ + 0.1 * sp_)
                    # An earring of the template comes out as a lump: it goes, the recipe hangs its own on the lobe.
                    high_ = (FITTED['level'] - pts_[:, 1]) / sp_
                    gone |= FITTED['t_warm'] & (high_ > 0.7) & (pts_[:, 1] > lobe - 0.55 * sp_) & ((pts_[:, 0] - mid_) * side > 0.9 * sp_) \
                        & (pts_[:, 2] < front_ + 0.5 * sp_) & (pts_[:, 2] > back_ - 0.2 * sp_)
                    # Skin of the template's neck that hangs down behind the ear: the animatable neck is there
                    # (recipe 'neck_skin_goes'; not where a scarf in a skin-like colour lies on the neck).
                    gone |= bool(look_.get('neck_skin_goes')) & FITTED['t_skin'] & ((pts_[:, 0] - mid_) * side > 0.3 * sp_) & (pts_[:, 1] < lobe + 0.2 * sp_) \
                        & (pts_[:, 1] > lobe - 1.6 * sp_) & (pts_[:, 2] < FITTED['depth'] - 0.8 * sp_)
                    # Short hair leaves the lower half of the ear free behind as well (recipe 'ears_clear_behind').
                    behind = getattr(recipe, 'SHELL_LOOK', {}).get('ears_clear_behind', 0)
                    if behind:
                        gone |= ((pts_[:, 0] - mid_) * side > inner - 0.12 * sp_) & (pts_[:, 1] < (top_ + lobe) / 2) \
                            & (pts_[:, 1] > lobe - 0.7 * sp_) & (pts_[:, 2] <= back_ + 0.1 * sp_) & (pts_[:, 2] > back_ - behind * sp_)
                    print('ear cleared: template points', int(gone.sum()), 'lobe at', np.round(e[e[:, 1].argmin()], 3))
                    bare |= gone
                    FITTED.setdefault('lobes', []).append(e[e[:, 1].argmin()] + (side * 0.02 * sp_, 0, 0))
            # Hair that lies flat on the temple and falls in front of the ear carries a little of the skin's colour and
            # lies on the head like skin, but it is hair: at the side of the head whatever is greyer than skin stays
            # (recipe 'side_hair_stays' = how grey, as the share of colour in the point's tone).
            greyer = getattr(recipe, 'SHELL_LOOK', {}).get('side_hair_stays')
            if greyer:
                tint_ = FITTED['tint'] / 255.0
                colour_ = (tint_.max(axis=1) - tint_.min(axis=1)) / (tint_.max(axis=1) + 1e-6)
                side_hair = (x_off > 0.75) & (t_down < 0.7) & (FITTED['points'][:, 2] < FITTED['depth'] - 0.1 * FITTED['span']) & (colour_ < greyer) \
                    & ~FITTED['t_warm'] & (tint_.max(axis=1) < 0.72)
                print('hair at the side of the head kept: points', int((bare & side_hair).sum()))
                bare &= ~side_hair
                keep |= side_hair[FITTED['faces']].all(axis=1)
            # The cut follows single points' colours and comes out ragged: evened over the neighbours it runs smooth.
            from scipy import sparse
            f_ = FITTED['faces']
            pairs = np.concatenate([f_[:, [0, 1]], f_[:, [1, 2]], f_[:, [2, 0]]])
            web = sparse.coo_matrix((np.ones(len(pairs)), (pairs[:, 0], pairs[:, 1])), shape=(len(bare), len(bare))).tocsr()
            web = web + web.T
            around = np.maximum(np.asarray(web.sum(axis=1)).ravel(), 1)
            soft = bare.astype(float)
            for _ in range(6):
                soft = 0.5 * soft + 0.5 * (web @ soft) / around
            bare = soft > 0.5
            if getattr(recipe, 'SHELL_LOOK', {}).get('side_hair_stays') and getattr(recipe, 'SHELL_LOOK', {}).get('ears_clear'):
                # The template's earring is a pale lump in the hair that stays: it goes, the recipe hangs its own.
                tint_ = FITTED['tint'] / 255.0
                bare |= (x_off > 0.8) & (t_down > 0.4) & (t_down < 1.5) & ((tint_.max(axis=1) > 0.7) | FITTED['t_warm']) \
                    & (FITTED['points'][:, 2] > FITTED['depth'] - 2.0 * FITTED['span'])
            # Hooks of hair that the cut leaves standing before an ear go by hand: boxes (side, depth from, depth to,
            # height from, height to) in eye distances from the middle of the eyes, depth and height counted from there.
            for side_, z0, z1, y0, y1 in getattr(recipe, 'SHELL_LOOK', {}).get('hair_goes', ()):
                rel_ = (FITTED['points'] - (eyes[:, 0].mean(), FITTED['level'], FITTED['depth'])) / FITTED['span']
                bare |= (rel_[:, 0] * side_ > 0.6) & (rel_[:, 2] > z0) & (rel_[:, 2] < z1) & (rel_[:, 1] > y0) & (rel_[:, 1] < y1)
            if os.environ.get('DUMP_SHELL'):
                np.savez(os.environ['DUMP_SHELL'].replace('.npz', '-cut.npz'), points=FITTED['points'], faces=FITTED['faces'], tint=FITTED['tint'], t_skin=FITTED['t_skin'],
                         bare=bare, is_face=is_face, near=near, off=off, level=FITTED['level'], span=FITTED['span'], depth=FITTED['depth'], mid=eyes[:, 0].mean())
            keep &= ~bare[FITTED['faces']].any(axis=1)
            # Crumbs that are left over between face and hair.
            import trimesh
            parts = trimesh.graph.connected_components(trimesh.graph.face_adjacency(FITTED['faces'][keep]), min_len=1)
            kept = np.flatnonzero(keep)
            for part in parts:
                if len(part) < 150 and there[FITTED['faces'][kept[part]]].all():
                    keep[kept[part]] = False
        if FITTED['coloured'] and FITTED['tint'] is not None:
            # An earring the template shows on one side only also hangs on the other.
            middle = eyes[:, 0].mean()
            t_high = (FITTED['level'] - FITTED['points'][:, 1]) / FITTED['span']
            ring = FITTED['t_warm'] & (t_high > 0.8) & (t_high < 1.7) & (np.abs(FITTED['points'][:, 0] - middle) > 0.95 * FITTED['span'])
            sides = [ring & (FITTED['points'][:, 0] > middle), ring & (FITTED['points'][:, 0] < middle)]
            sides.sort(key=lambda side: side.sum())
            print('earring points per side', int(sides[0].sum()), int(sides[1].sum()), 'kept faces', int((keep & sides[1][FITTED['faces']].all(axis=1)).sum()),
                  'warm near ears', int((FITTED['t_warm'] & (t_high > 0.5) & (t_high < 1.9) & (np.abs(FITTED['points'][:, 0] - middle) > 0.8 * FITTED['span'])).sum()))
            if sides[1].sum() > 20 and sides[0].sum() * 4 < sides[1].sum():
                chosen = keep & sides[1][FITTED['faces']].all(axis=1)
                ids = np.unique(FITTED['faces'][chosen])
                number = np.full(len(FITTED['points']), -1)
                number[ids] = len(FITTED['points']) + np.arange(len(ids))
                twin_points = FITTED['points'][ids] * (-1, 1, 1) + (2 * middle, 0, 0)
                FITTED['faces'] = np.concatenate([FITTED['faces'], number[FITTED['faces'][chosen]][:, ::-1]])
                keep = np.concatenate([keep, np.ones(int(chosen.sum()), bool)])
                FITTED['points'] = np.concatenate([FITTED['points'], twin_points])
                for key in ('tint', 't_skin', 't_warm'):
                    FITTED[key] = np.concatenate([FITTED[key], FITTED[key][ids]])
                print('earring mirrored:', len(ids), 'points')
        s_faces = FITTED['faces'][keep]
        used = np.unique(s_faces)
        renumber = np.full(len(FITTED['points']), -1)
        renumber[used] = np.arange(len(used))
        s_points = FITTED['points'][used].copy()
        strand = None
        if FITTED['coloured'] and FITTED['tint'] is not None and not CLAY:
            # The template's hair is one smooth lump. Strands: fine grooves that run down from the crown in waves.
            import trimesh
            tone0 = FITTED['tint'][used] / 255.0
            high0 = (FITTED['level'] - s_points[:, 1]) / FITTED['span']
            is_hair = (((tone0.max(axis=1) - tone0.min(axis=1)) < 0.3 * tone0.max(axis=1)) & (high0 < 2.2)) | (high0 < 0.8)
            crown = np.array([eyes[:, 0].mean(), FITTED['level'] + 0.9 * FITTED['span'], FITTED['depth'] - 1.5 * FITTED['span']])
            away = (s_points - crown) / FITTED['span']
            round_ = np.arctan2(away[:, 0], away[:, 2])
            down_ = np.arctan2(np.hypot(away[:, 0], away[:, 2]), away[:, 1])
            wave = round_ + 0.35 * np.sin(3.0 * down_ + 2.0 * round_) + 0.15 * np.sin(7.0 * down_)
            strand = (0.6 * np.sin(22 * wave) + 0.4 * np.sin(51 * wave + 1.3)) * is_hair * smoothstep(0.15, 0.5, down_)
            normals_ = trimesh.Trimesh(s_points, renumber[s_faces], process=False).vertex_normals
            s_points += normals_ * (strand * getattr(recipe, 'SHELL_LOOK', {}).get('strand_depth', 0.0) * FITTED['span'])[:, None]
        painted = FITTED['tint'] is not None and not CLAY
        s_tris = renumber[s_faces]
        # Small holes of the template (in the hair, at a shoulder) are closed; the big openings stay.
        rough = bpy.data.meshes.new('rough')
        rough.from_pydata(to_blender(s_points).tolist(), [], s_tris.tolist())
        rough_obj = bpy.data.objects.new('rough', rough)
        bpy.context.collection.objects.link(rough_obj)
        bpy.context.view_layer.objects.active = rough_obj
        bpy.ops.object.mode_set(mode='EDIT')
        bpy.ops.mesh.select_all(action='SELECT')
        bpy.ops.mesh.fill_holes(sides=getattr(recipe, 'SHELL_LOOK', {}).get('fill_holes', 150))
        bpy.ops.mesh.select_all(action='SELECT')
        # Parts of a generated mesh can face inwards; lit from outside they would stay black.
        bpy.ops.mesh.normals_make_consistent(inside=False)
        bpy.ops.mesh.select_all(action='SELECT')
        bpy.ops.mesh.quads_convert_to_tris()
        bpy.ops.object.mode_set(mode='OBJECT')
        s_tris = np.array([list(p.vertices) for p in rough.polygons])
        # A filled hole is small. Where the fill spanned a part of the opening for the face its triangles are long: they go.
        longest = np.max([np.linalg.norm(s_points[s_tris[:, i]] - s_points[s_tris[:, (i + 1) % 3]], axis=1) for i in range(3)], axis=0)
        was_there = {tuple(sorted(t)) for t in renumber[s_faces].tolist()}
        new_ = np.array([tuple(sorted(t)) not in was_there for t in s_tris.tolist()])
        # (Only in front of face and neck; a filled hole at a shoulder may be that big.)
        centre_ = s_points[s_tris].mean(axis=1)
        opening_ = (np.abs(centre_[:, 0] - eyes[:, 0].mean()) < 1.3 * FITTED['span']) & (centre_[:, 1] > FITTED['level'] - 3.8 * FITTED['span'])
        s_tris = s_tris[~(new_ & opening_ & (longest > 0.15 * FITTED['span']))]
        if getattr(recipe, 'SHELL_LOOK', {}).get('rim_inside_goes'):
            # Round the neck the rim of a scarf can curl in so far that it shows its back: lit from the front that
            # stays black and stands round the neck as a black line. Those faces go, the neck shows behind them.
            corners_ = s_points[s_tris]
            facing_ = np.cross(corners_[:, 1] - corners_[:, 0], corners_[:, 2] - corners_[:, 0])
            facing_ = facing_[:, 2] / np.maximum(np.linalg.norm(facing_, axis=1), 1e-12)
            mid_ = corners_.mean(axis=1)
            below_ = (FITTED['level'] - mid_[:, 1]) / FITTED['span']
            curled = (facing_ < 0.05) & (below_ > 1.7) & (below_ < 3.8) & (np.abs(mid_[:, 0] - eyes[:, 0].mean()) < 1.6 * FITTED['span']) \
                & (mid_[:, 2] > FITTED['depth'] - 1.6 * FITTED['span'])
            # Only where nothing of the template stands in front of them: the back of the scarf at the nape stays.
            import trimesh
            ids_ = np.flatnonzero(curled)
            if len(ids_):
                ahead = trimesh.Trimesh(s_points, s_tris, process=False).ray.intersects_any(
                    mid_[ids_] + np.array([0, 0, 0.02 * FITTED['span']]), np.tile([0.0, 0.0, 1.0], (len(ids_), 1)))
                curled[ids_[ahead]] = False
            s_tris = s_tris[~curled]
            print('rim round the neck that shows its back: faces gone', int(curled.sum()))
        bpy.data.objects.remove(rough_obj)
        bpy.data.meshes.remove(rough)
        # The open rims (hair line, scarf, lower end) are evened along their own run, so they do not fray.
        e_ = np.sort(np.concatenate([s_tris[:, [0, 1]], s_tris[:, [1, 2]], s_tris[:, [2, 0]]]), axis=1)
        e_, times = np.unique(e_, axis=0, return_counts=True)
        rim = e_[times == 1]
        if len(rim):
            from scipy import sparse
            run = sparse.coo_matrix((np.ones(len(rim)), (rim[:, 0], rim[:, 1])), shape=(len(s_points), len(s_points))).tocsr()
            run = run + run.T
            many = np.asarray(run.sum(axis=1)).ravel()
            on = many > 0
            for _ in range(12):
                s_points[on] = 0.5 * s_points[on] + 0.5 * (run @ s_points)[on] / many[on, None]
        # How far each point lies from the open rim, along the surface: towards its rim the hair thins out.
        def rim_distance():
            e_ = np.sort(np.concatenate([s_tris[:, [0, 1]], s_tris[:, [1, 2]], s_tris[:, [2, 0]]]), axis=1)
            e_, times = np.unique(e_, axis=0, return_counts=True)
            rim = e_[times == 1]
            far = np.full(len(s_points), np.inf)
            if not len(rim):
                return far, None
            from scipy import sparse
            from scipy.sparse import csgraph
            run = sparse.coo_matrix((np.ones(len(rim)), (rim[:, 0], rim[:, 1])), shape=(len(s_points), len(s_points))).tocsr()
            run = run + run.T
            on = np.asarray(run.sum(axis=1)).ravel() > 0
            both_ = np.concatenate([e_, e_[:, ::-1]])
            length = np.linalg.norm(s_points[both_[:, 0]] - s_points[both_[:, 1]], axis=1)
            walk = sparse.coo_matrix((length, (both_[:, 0], both_[:, 1])), shape=(len(s_points), len(s_points))).tocsr()
            # Only where the rim lies on the skin: a lock that stands off the head would let the backdrop through.
            # ... and only along the long rims: round a small hole in the hair nothing frays.
            _, loop = csgraph.connected_components(run, directed=False)
            lying = np.flatnonzero(on & (np.bincount(loop)[loop] > 120))
            lying = lying[cKDTree(FITTED['skin']).query(s_points[lying])[0] < getattr(recipe, 'SHELL_LOOK', {}).get('hair_thins_on_skin', 0.1) * FITTED['span']]
            beside_ = getattr(recipe, 'SHELL_LOOK', {}).get('hair_thins_not_beside')
            if beside_ and len(lying):
                # At the temples single strand ends read as stitches on the skin: there the hair ends in one clean line.
                lying = lying[~((np.abs(s_points[lying][:, 0] - eyes[:, 0].mean()) > beside_ * FITTED['span']) & (s_points[lying][:, 1] < FITTED['level'] + 0.8 * FITTED['span']))]
            if len(lying):
                far = csgraph.dijkstra(walk, indices=lying, min_only=True, limit=1.0 * FITTED['span']) / FITTED['span']
            return far, walk

        from_rim, walk_ = rim_distance()
        if os.environ.get('DUMP_SHELL'):
            np.savez(os.environ['DUMP_SHELL'], points=s_points, tris=s_tris, tint=FITTED['tint'][used] if FITTED['tint'] is not None else 0, from_rim=from_rim,
                     level=FITTED['level'], span=FITTED['span'], depth=FITTED['depth'], mid=eyes[:, 0].mean(), skin=FITTED['skin'])
        s_uvs, s_face_uvs, picture_path = np.zeros((1, 2)), [[0, 0, 0]] * len(s_tris), None
        if painted:
            # Hair, scarf and blazer wear the template's own colours.
            tone = FITTED['tint'] / 255.0
            high = (FITTED['level'] - FITTED['points'][:, 1]) / FITTED['span']
            pale = (tone.max(axis=1) - tone.min(axis=1)) < 0.3 * tone.max(axis=1)
            hair = (pale & (high < 2.2)) | (high < 0.8)      # above the tip of the nose the template shell is hair only
            look = getattr(recipe, 'SHELL_LOOK', {})
            if look.get('hair_dark'):
                # Dark hair of any hue, down to where the collar begins.
                hair |= ~FITTED['t_skin'] & (tone.max(axis=1) < look['hair_dark']) & (high < look.get('hair_below', 1.7))
            # Skin-coloured bits that stayed inside the hair are hair in the light.
            aside0 = np.abs(FITTED['points'][:, 0] - eyes[:, 0].mean()) / FITTED['span']
            gold = FITTED['t_warm'] & (high > 0.8) & (high < 1.45) & (aside0 > 1.0) & (FITTED['points'][:, 2] > FITTED['depth'] - 2.0 * FITTED['span'])
            stray = (FITTED['t_skin'] & (high < 1.2) & ~FITTED['t_warm']) | ((high < 0.8) & ~pale)
            # At the temples and round the ears the animatable head brings its own skin: the template's is hair in shadow.
            stray |= (FITTED['t_skin'] | FITTED['t_warm']) & ~gold & (high < 1.7) & (aside0 > 0.8)
            tone[stray] = np.median(tone[pale & (high < 0.8)], axis=0)
            if look.get('hair_tone'):
                # The hair's colour is given: the template's light and shade stay, its guessed hue goes.
                light = tone[hair | stray].mean(axis=1, keepdims=True)
                tone[hair | stray] = np.array(look['hair_tone']) * np.clip(light / np.median(light), 0.45, 2.2)
            # The template guesses what the picture does not show: its hair comes out too light at the back.
            grey = tone[hair | stray].mean(axis=1, keepdims=True)
            tone[hair | stray] = (grey + (tone[hair | stray] - grey) * look.get('hair_colour', 1.0)) ** look.get('hair_gamma', 1.0) * look.get('hair_gain', 1.0)
            tone[FITTED['t_warm'] & ~hair & ~stray] *= look.get('warm', (1, 1, 1))
            if look.get('cloth_back'):
                # The template was shown the front only and guesses the back of the clothes near black: it takes the front's colour.
                cloth = ~hair & ~stray & ~FITTED['t_skin'] & (high > 2.1)
                seen_cloth = tone[cloth & (FITTED['points'][:, 2] > FITTED['depth'] - 1.5 * FITTED['span']) & (tone.max(axis=1) < 0.6)]
                front_cloth = seen_cloth[np.argsort(seen_cloth.mean(axis=1))[int(0.75 * len(seen_cloth))]]
                behind = cloth & (FITTED['points'][:, 2] < FITTED['depth'] - 1.2 * FITTED['span']) & (tone.mean(axis=1) < 0.7 * front_cloth.mean())
                tone[behind] = front_cloth * look['cloth_back'] * (0.85 + 0.6 * tone[behind].mean(axis=1, keepdims=True) / front_cloth.mean())
                back_all = (FITTED['points'][:, 2] < FITTED['depth'] - 2.0 * FITTED['span']) & (high > 2.4)
                print('back below the chin: points', int(back_all.sum()), 'cloth', int((back_all & cloth).sum()), 'skin', int((back_all & FITTED['t_skin']).sum()), 'hair', int((back_all & (hair | stray)).sum()), 'mean tone', np.round(tone[back_all].mean(axis=0), 3), 'max high', round(float(high.max()), 2))
                print('cloth at the back lifted: points', int(behind.sum()), 'to', np.round(front_cloth, 2))
            if look.get('warm_heals'):
                # Dark flecks the template guessed into the scarf where the picture did not show it: they take the
                # colour of the scarf right beside them.
                from scipy.spatial import cKDTree as _tree
                scarf = FITTED['t_warm'] & ~hair & ~stray & ~gold & (tone.max(axis=1) > 0.35)
                fleck = ~hair & ~stray & ~FITTED['t_skin'] & ~scarf & (tone.max(axis=1) < 0.35) & (high > 1.6) \
                    & (FITTED['points'][:, 2] < FITTED['depth'] - look.get('warm_heals_behind', 0.9) * FITTED['span'])
                if scarf.any() and fleck.any():
                    far, beside = _tree(FITTED['points'][scarf]).query(FITTED['points'][fleck])
                    heal = far < look['warm_heals'] * FITTED['span']
                    tone[np.flatnonzero(fleck)[heal]] = tone[scarf][beside[heal]]
                    print('scarf flecks healed:', int(heal.sum()))
            if look.get('neck_inside_tone'):
                # Beside the neck one can look past the scarf at the inside of the template, which is black: there it
                # takes the tone of skin in shadow, so the gap reads as neck.
                inside_ = ~hair & ~stray & ~FITTED['t_warm'] & (tone.max(axis=1) < 0.2) & (high > 1.8) & (high < 3.6) \
                    & (np.abs(FITTED['points'][:, 0] - eyes[:, 0].mean()) < 1.5 * FITTED['span']) \
                    & (FITTED['points'][:, 2] > FITTED['depth'] - 3.2 * FITTED['span']) & (FITTED['points'][:, 2] < FITTED['depth'] - 0.9 * FITTED['span'])
                tone[inside_] = look['neck_inside_tone']
                print('inside of the template beside the neck toned:', int(inside_.sum()))
            # Gold at the ears keeps its own colour.
            tone[gold] = look.get('gold', (0.80, 0.58, 0.22))
            picture_path, s_uvs, s_face_uvs = paint_shell(s_points, s_tris, np.clip(tone[used], 0, 1), (hair | stray)[used], look, out_dir,
                                                          eyes, mouth, FITTED, from_rim)
        shell = add_object('Shell', s_points, s_tris.tolist(), s_uvs, s_face_uvs, {}, head_weight(s_points),
                           material('Shell', picture_path, roughness=0.8, two_sided=True,
                                    alpha='cut' if picture_path and picture_path.endswith('.png') else None), armature)

    if hasattr(recipe, 'extras'):
        recipe.extras(sys.modules[__name__], shape, armature, out_dir, locals())

    studs = getattr(recipe, 'SHELL_LOOK', {}).get('ear_studs') if SHELL else None
    if studs and FITTED.get('lobes'):
        # Earrings: a small drop on each lobe, turning with the head.
        import trimesh
        ball = trimesh.creation.icosphere(subdivisions=2, radius=1.0)
        gold_ = material('Earring', colour=studs.get('colour', (0.86, 0.62, 0.2)), roughness=0.35)
        for i, lobe_ in enumerate(FITTED['lobes']):
            size = studs.get('size', 0.1) * FITTED['span']
            drop = ball.vertices * (size * 0.8, size * 1.5, size * 0.8) + lobe_ + (0, -size * 1.2, 0)
            add_object('Earring%d' % i, drop, ball.faces.tolist(), np.zeros((1, 2)), [[0, 0, 0]] * len(ball.faces), {}, np.ones(len(drop)),
                       gold_, armature)
        print('earrings hung:', len(FITTED['lobes']))

    bust_to = getattr(recipe, 'SHELL_LOOK', {}).get('bust_to') if SHELL else None
    if bust_to and 'Shell' in bpy.data.objects:
        # The template's bust ends just beside the head and just below the collar. Outward of the collar it is drawn
        # apart to the width of real shoulders, and the chest goes on downwards, so that the picture can cut it off
        # like a portrait does; the neck and the collar keep their shape. bust_to = (half width, depth below the
        # collar) of the finished bust, in the units of the base mesh, the same for every figure.
        top, inner = (neck[1] - 0.1) * UNIT, getattr(recipe, 'SHELL_LOOK', {}).get('shoulders_from', 0.45) * UNIT
        co = np.array([v.co[:] for v in bpy.data.objects['Shell'].data.vertices])
        below = co[co[:, 2] < top]
        now_w, now_d = np.percentile(np.abs(below[:, 0]), 99.5), top - co[:, 2].min()
        wide = (bust_to[0] * UNIT - inner) / (now_w - inner)
        # depth after the stretch: d + (d - 0.25) * (long - 1) for the lowest point
        long = 1 + (bust_to[1] * UNIT - now_d) / (now_d - 0.25 * UNIT)
        print('bust: half width %.2f, depth %.2f; drawn apart by %.2f, lengthened by %.2f' % (now_w / UNIT, now_d / UNIT, wide, long))
        for thing in bpy.data.objects:
            if thing.type != 'MESH':
                continue
            blocks = thing.data.shape_keys.key_blocks if thing.data.shape_keys else [None]
            for block in blocks:
                rows = block.data if block else thing.data.vertices
                co = np.zeros(len(rows) * 3)
                rows.foreach_get('co', co)
                co = co.reshape(-1, 3)
                low = 1 - smoothstep(top - 0.7 * UNIT, top, co[:, 2])
                out = np.maximum(np.abs(co[:, 0]) - inner, 0)
                if thing.name == 'Body':
                    # The skin is neck, not shoulder: drawn apart with the clothes its rim came out beside the collar.
                    out = out * 0
                co[:, 0] += np.sign(co[:, 0]) * out * (wide - 1) * low
                # Drawn apart, the shoulders would stand out level like a box: outwards they fall off.
                co[:, 2] -= 0.18 * out * (wide - 1) * low
                # ... and the chest goes on downwards, so that the picture can cut it off like a portrait does. The
                # line of the shoulders keeps its slope: the stretch only sets in below it.
                under = np.maximum(top - 0.25 * UNIT - co[:, 2], 0)
                co[:, 2] -= under * (long - 1) * smoothstep(0, 0.5 * UNIT, under)
                rows.foreach_set('co', co.ravel())
            thing.data.update()

    bpy.ops.export_scene.gltf(filepath=out_path, export_format='GLB', export_morph=True, export_morph_normal=True, export_try_sparse_sk=False,
                              export_skins=True, export_animations=False, export_yup=True, export_apply=False,
                              export_image_format='AUTO')
    print('written', out_path, os.path.getsize(out_path))
    # The Blender file with all pictures inside, to go on working by hand.
    bpy.ops.file.pack_all()
    bpy.ops.wm.save_as_mainfile(filepath=os.path.splitext(os.path.abspath(out_path))[0] + '.blend')


if __name__ == '__main__':
    main(sys.argv[-2], sys.argv[-1])
