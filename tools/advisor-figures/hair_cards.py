"""Hair as geometry: layers of narrow cards with single strands cut out of them, laid over the hair's base volume."""
import os

import numpy as np
from PIL import Image, ImageDraw


def strand_atlas(path, tones, size=1024, seed=3):
    """A picture of strands: one column per tone, dense at the root (bottom), thinning into single hairs at the tip."""
    rng = np.random.default_rng(seed)
    columns = len(tones)
    width = size // columns
    image = Image.new('RGBA', (size, size), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)
    for c, tone in enumerate(tones):
        left = c * width
        tone = np.array(tone)
        for _ in range(260):
            x0 = left + rng.uniform(4, width - 4)
            reach = rng.uniform(0.3, 1.0) ** 0.8
            sway, phase = rng.uniform(1, 5), rng.uniform(0, 6.28)
            shade = np.clip(tone * rng.uniform(0.78, 1.22), 0, 1)
            thick = int(rng.integers(1, 4))
            points = []
            for t in np.linspace(0, reach, 40):
                x = x0 + sway * np.sin(t * 5 + phase) + (x0 - left - width / 2) * -0.25 * t
                x = min(left + width - 3, max(left + 3, x))
                points.append((x, size - 1 - t * (size - 8)))
            draw.line(points, fill=tuple(int(v * 255) for v in shade) + (255,), width=thick)
        # The root is closed, so no skin shows between the cards.
        root = int(size * 0.14)
        for y in range(root):
            if y % 2 == 0:
                continue
            shade = np.clip(tone * (0.75 + 0.2 * np.sin(y * 0.7)), 0, 1)
            draw.line([(left + 3, size - 1 - y), (left + width - 3, size - 1 - y)],
                      fill=tuple(int(v * 255) for v in shade) + (255,), width=2)
    image.save(path)
    return path


def lay(build, shape, armature, scope, out_dir, tones, pick, flow, count=(420, 420, 340), length=1.7, width=0.12,
        lift=(0.012, 0.035, 0.06), curl=0.05, seed=5, name='HairCards', length_at=None):
    """Lays the cards over the object 'Hair'.

    tones: colours of the atlas columns. pick(direction, rng) -> column for a card rooted there.
    flow(direction) -> the way the hair runs there (a vector; only its part along the head counts).
    """
    import bpy
    import extra_parts
    rng = np.random.default_rng(seed)
    hair = bpy.data.objects['Hair']
    head = extra_parts.head_points(shape, scope)
    top = head[:, 1].max()
    crown = head[head[:, 1] > top - 0.8]
    mid = np.array([0.0, top - 1.0, (crown[:, 2].min() + crown[:, 2].max()) / 2])
    co = np.zeros(len(hair.data.vertices) * 3)
    hair.data.vertices.foreach_get('co', co)
    co = co.reshape(-1, 3)
    p = np.stack([co[:, 0], co[:, 2], -co[:, 1]], axis=1) * 10 - mid
    radius = np.linalg.norm(p, axis=1)
    direction = p / radius[:, None]

    def surface(q):
        near = direction @ q
        i = int(np.argmax(near))
        return radius[i], near[i]

    atlas = strand_atlas(os.path.join(out_dir, name.lower() + '.png'), tones)
    columns = len(tones)
    points, faces, uvs, face_uvs, normals = [], [], [], [], []
    steps, across_n = 12, 3
    for layer, n in enumerate(count):
        for root in rng.choice(len(direction), size=n, replace=False):
            d = direction[root].copy()
            column = pick(d, rng)
            reach = length * rng.uniform(0.7, 1.25) * (length_at(d) if length_at else 1.0)
            half = width * rng.uniform(0.7, 1.3) / 2
            phase = rng.uniform(0, 6.28)
            last_r = radius[root]
            centre_line, outward, sideways = [], [], []
            for k in range(steps):
                t = k / (steps - 1)
                r, near = surface(d)
                if near > 0.985:
                    last_r = r
                off = lift[layer] + curl * t * t + 0.012 * np.sin(t * 7 + phase)
                centre_line.append(d * (last_r * (1 + off)))
                outward.append(d.copy())
                f = np.asarray(flow(d), dtype=float)
                f = f - d * (f @ d)
                f /= max(1e-6, np.linalg.norm(f))
                side = np.cross(f, d)
                sideways.append(side / max(1e-6, np.linalg.norm(side)))
                d = d + f * (reach / (steps - 1)) / max(0.6, last_r) + side * 0.02 * np.sin(t * 6 + phase)
                d /= np.linalg.norm(d)
            base = len(points)
            u0, u1 = (column + 0.06) / columns, (column + 0.94) / columns
            for k in range(steps):
                t = k / (steps - 1)
                for a in range(across_n):
                    s = a / (across_n - 1)
                    arch = 0.012 * (1 - (2 * s - 1) ** 2)
                    narrow = 1 - 0.65 * t ** 2
                    points.append(centre_line[k] + sideways[k] * (2 * s - 1) * half * narrow + outward[k] * arch + mid)
                    normals.append(outward[k] + sideways[k] * (2 * s - 1) * 0.35)
                    uvs.append((u0 + (u1 - u0) * s, 0.01 + 0.98 * t))
            for k in range(steps - 1):
                for a in range(across_n - 1):
                    i = base + k * across_n + a
                    face = [i, i + 1, i + across_n + 1, i + across_n]
                    faces.append(face)
                    face_uvs.append(face)
    points = np.array(points)
    material = build.material(name, atlas, roughness=0.5, alpha='cut', two_sided=True)
    obj = build.add_object(name, points, faces, uvs, face_uvs, {}, np.ones(len(points)), material, armature)
    normals = np.array(normals)
    normals /= np.linalg.norm(normals, axis=1, keepdims=True)
    blender = np.stack([normals[:, 0], -normals[:, 2], normals[:, 1]], axis=1)
    obj.data.normals_split_custom_set_from_vertices(blender.tolist())
    print(name, len(points), 'points')
    return obj
