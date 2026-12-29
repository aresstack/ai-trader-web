"""Parts that several figures share and that are computed instead of taken from a pack."""
import numpy as np


def tube(path, across, up, wide, high, ring=14, fold=None, closed=False):
    """A soft tube along a path; wide and high give its cross-section at every step."""
    points, faces = [], []
    for step, centre in enumerate(path):
        for k in range(ring):
            angle = 2 * np.pi * k / ring
            bump = 1 + (fold(step, angle) if fold else 0)
            points.append(centre + across[step] * np.cos(angle) * wide[step] * bump
                          + up[step] * np.sin(angle) * high[step] * bump)
    for step in range(len(path) if closed else len(path) - 1):
        nxt = (step + 1) % len(path)
        for k in range(ring):
            a, b = step * ring + k, step * ring + (k + 1) % ring
            faces.append([a, b, nxt * ring + (k + 1) % ring, nxt * ring + k])
    return np.array(points), faces


def add(build, name, points, faces, weights, material, armature):
    build.add_object(name, points, faces, np.zeros((1, 2)), [[0] * len(f) for f in faces], {}, weights, material,
                     armature)


def head_points(shape, scope):
    body = sorted({v for face, g in zip(scope['faces'], scope['groups']) if g == 'body' for v in face})
    skin = shape[body]
    return skin[skin[:, 1] > scope['neck'][1] + 0.5]


def mouth_back(build, armature, scope):
    """A dark wall at the back of the mouth."""
    mouth = scope['mouth']
    turn = np.linspace(0, np.pi, 9)
    wall = np.stack([np.zeros(9), mouth[1] + 0.02 + 0.3 * np.cos(turn), mouth[2] - 0.75 + 0.25 * np.sin(turn)], axis=1)
    points, faces = tube(wall, np.tile(np.array([1.0, 0, 0]), (9, 1)), np.tile(np.array([0, 0, 1.0]), (9, 1)),
                         0.5 * np.sin(turn) + 0.05, np.full(9, 0.15), ring=12)
    add(build, 'MouthBack', points, faces, np.ones(len(points)),
        build.material('MouthBack', colour=(0.05, 0.015, 0.015), roughness=1.0, two_sided=True), armature)


def shape_hair(shape, scope, lift=0.1, wave=0.03, fringe=0.0, sides=0.0, refine=1):
    """Refines the hair cap, lifts it off the skull and lays waves into it that run from front to back."""
    import bpy
    hair = bpy.data.objects['Hair']
    if refine:
        modifier = hair.modifiers.new('Refine', 'SUBSURF')
        modifier.levels = refine
        bpy.context.view_layer.objects.active = hair
        hair.modifiers.move(len(hair.modifiers) - 1, 0)
        bpy.ops.object.modifier_apply(modifier='Refine')
    head = head_points(shape, scope)
    top = head[:, 1].max()
    crown = head[head[:, 1] > top - 0.8]
    mid = np.array([0.0, top - 1.0, (crown[:, 2].min() + crown[:, 2].max()) / 2])
    co = np.zeros(len(hair.data.vertices) * 3)
    hair.data.vertices.foreach_get('co', co)
    co = co.reshape(-1, 3)
    p = np.stack([co[:, 0], co[:, 2], -co[:, 1]], axis=1) * 10 - mid
    r = np.linalg.norm(p, axis=1)
    d = p / r[:, None]
    theta = np.arctan2(d[:, 1], d[:, 2])
    step = lambda lo, hi, v: np.clip((v - lo) / (hi - lo), 0, 1) ** 2 * (3 - 2 * np.clip((v - lo) / (hi - lo), 0, 1))
    high = step(-0.45, 0.35, d[:, 1])
    up = lift * high * (0.75 + 0.45 * np.sin(np.clip(theta, 0, np.pi)) + 0.25 * step(0.2, 0.9, d[:, 2]))
    up = up + sides * high * d[:, 0] ** 2
    sweep = d[:, 0] * 7.5 + 1.1 * np.sin(theta * 2.3 + d[:, 0] * 2.0) + 0.5 * np.sin(theta * 5.1)
    waves = wave * high * (np.sin(sweep * 2.6) * 0.6 + np.sin(sweep * 1.3 + 1.0) * 0.4)
    p = d * (r * (1 + up) + waves)[:, None]
    front = step(0.25, 0.8, d[:, 2]) * step(-0.1, 0.4, d[:, 1])
    p[:, 2] += 0.6 * fringe * front
    p[:, 1] -= fringe * front * (0.6 + 0.4 * np.sin(d[:, 0] * 4 + 0.8))
    p = p + mid
    co = np.stack([p[:, 0], -p[:, 2], p[:, 1]], axis=1) / 10
    hair.data.vertices.foreach_set('co', co.reshape(-1))
    hair.data.update()
    return hair, d, theta


def glasses(build, armature, scope, radius=0.4, colour=(0.05, 0.05, 0.06)):
    """Round wire glasses: two rims in front of the eyes, a bridge and two temples to the ears."""
    eyes = scope['eyes']
    span = abs(eyes[0][0] - eyes[1][0])
    r = radius * span
    wire = build.material('Glasses', colour=colour, roughness=0.35, metallic=1.0)
    z = eyes[:, 2].mean() + 0.24
    points, faces = [], []

    def piece(path, across, up, thick, closed=False):
        p, f = tube(path, across, up, np.full(len(path), thick), np.full(len(path), thick), ring=6, closed=closed)
        offset = sum(len(x) for x in points)
        points.append(p)
        faces.extend([[v + offset for v in face] for face in f])

    turn = np.linspace(0, 2 * np.pi, 33)[:-1]
    radial = np.stack([np.cos(turn), np.sin(turn), np.zeros_like(turn)], axis=1)
    forward = np.tile(np.array([0.0, 0.0, 1.0]), (len(turn), 1))
    for eye in eyes:
        centre = np.array([eye[0] * 1.04, eye[1] - 0.03, z])
        piece(centre + radial * r, radial, forward, 0.008, closed=True)
    inner = abs(eyes[0][0]) * 1.04 - r
    t = np.linspace(-1, 1, 9)
    bridge = np.stack([inner * t, eyes[0][1] + 0.05 + 0.04 * (1 - t ** 2), np.full(9, z)], axis=1)
    piece(bridge, np.tile(np.array([0.0, 1.0, 0.0]), (9, 1)), np.tile(np.array([0.0, 0.0, 1.0]), (9, 1)), 0.008)
    for side in (1, -1):
        s = np.linspace(0, 1, 10)
        outer = side * (abs(eyes[0][0]) * 1.04 + r)
        temple = np.stack([outer + side * 0.12 * s, eyes[0][1] + 0.02 + 0.03 * s, z - 1.15 * s], axis=1)
        piece(temple, np.tile(np.array([1.0, 0.0, 0.0]), (10, 1)), np.tile(np.array([0.0, 1.0, 0.0]), (10, 1)), 0.008)
    all_points = np.concatenate(points)
    add(build, 'Glasses', all_points, faces, np.ones(len(all_points)), wire, armature)


def earring_opposite(build, armature, scope, colour=(0.80, 0.58, 0.22)):
    """The template shows gold at one ear only: a small hoop at the same place on the other side, just outside the hair."""
    fitted, gold, eyes = build.FITTED, scope['gold'], scope['eyes']
    if not gold.any():
        return
    middle = eyes[:, 0].mean()
    have = fitted['points'][gold].mean(axis=0)
    there = np.array([2 * middle - have[0], have[1], have[2]])
    side = np.sign(there[0] - middle)
    near = fitted['points'][(np.abs(fitted['points'][:, 1] - there[1]) < 0.12) & (np.abs(fitted['points'][:, 2] - there[2]) < 0.12)
                            & ((fitted['points'][:, 0] - middle) * side > 0)]
    if len(near):
        there[0] = middle + side * (np.abs(near[:, 0] - middle).max() + 0.015)
    turn = np.linspace(0, 2 * np.pi, 17)[:-1]
    r = 0.075
    path = there + np.stack([np.zeros_like(turn), r * np.cos(turn) - r, r * np.sin(turn)], axis=1)
    out = np.stack([np.zeros_like(turn), np.cos(turn), np.sin(turn)], axis=1)
    across = np.tile(np.array([1.0, 0.0, 0.0]), (len(turn), 1))
    points, faces = tube(path, across, out, np.full(len(turn), 0.035), np.full(len(turn), 0.02), ring=8, closed=True)
    add(build, 'Earring', points, faces, np.ones(len(points)), build.material('Earring', colour=colour, roughness=0.3, metallic=1.0), armature)
