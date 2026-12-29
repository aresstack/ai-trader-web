"""The politics advisor: an experienced diplomat around sixty, grey wavy hair swept back, dark blazer, amber scarf."""
NAME = 'politik'

SHAPE = [
    ('macrodetails/universal-female-young-averagemuscle-averageweight', 0.85),
    ('macrodetails/universal-female-old-averagemuscle-averageweight', 0.15),
    ('macrodetails/caucasian-female-young', 0.85),
    ('macrodetails/caucasian-female-old', 0.15),
    # The portrait's forms: broad cheek bones over full cheeks, a straight nose with a broad tip, full lips in a
    # calm closed smile, a firm chin, marked brows.
    ('cheek/l-cheek-bones-incr', 0.45), ('cheek/r-cheek-bones-incr', 0.45),
    ('cheek/l-cheek-volume-incr', 0.6), ('cheek/r-cheek-volume-incr', 0.6),
    ('head/head-oval', 0.2), ('head/head-fat-incr', 0.2),
    ('eyes/l-eye-scale-incr', 0.25), ('eyes/r-eye-scale-incr', 0.25),
    ('eyes/l-eye-height2-incr', 0.4), ('eyes/r-eye-height2-incr', 0.4),
    ('nose/nose-point-width-incr', 0.4), ('nose/nose-width2-incr', 0.3), ('nose/nose-volume-incr', 0.2),
    ('mouth/mouth-upperlip-height-incr', 0.5), ('mouth/mouth-cupidsbow-incr', 0.4), ('mouth/mouth-upperlip-volume-incr', 0.5),
    ('mouth/mouth-lowerlip-volume-incr', 0.15), ('mouth/mouth-angles-up', 0.15),
    # The lips rest on each other: no slit that shows the teeth.
    ('faceunits/mouthLowerDownLeft', -0.3), ('faceunits/mouthLowerDownRight', -0.3), ('faceunits/mouthUpperUpLeft', -0.3), ('faceunits/mouthUpperUpRight', -0.3),
    ('chin/chin-width-decr', 0.2), ('head/head-round', 0.3), ('chin/chin-prominent-incr', 0.2),
    ('eyebrows/eyebrows-trans-forward', 0.0), ('eyebrows/eyebrows-angle-up', 0.35),
    ('neck/neck-scale-vert-decr', 0.6), ('neck/neck-scale-horiz-incr', 0.2),
    ('faceunits/mouthSmileLeft', 0.2), ('faceunits/mouthSmileRight', 0.2),
    ('faceunits/cheekSquintLeft', 0.0), ('faceunits/cheekSquintRight', 0.0),
    ('faceunits/eyeBlinkLeft', 0.16), ('faceunits/eyeBlinkRight', 0.16),
    ('faceunits/eyeSquintLeft', 0.05), ('faceunits/eyeSquintRight', 0.05),
]

# The figure's face shapes, mixed from MakeHuman's ARKit face units and Meta visemes.
MORPHS = {
    'eyeBlink': [('faceunits/eyeBlinkLeft', 1.0), ('faceunits/eyeBlinkRight', 1.0)],
    'viseme_AA': [('own/molarsBack', 1.0), ('visemes/viseme_aa', 1.0), ('faceunits/jawOpen', 0.25), ('faceunits/mouthUpperUpLeft', 0.3), ('faceunits/mouthUpperUpRight', 0.3)],
    'viseme_EE': [('visemes/viseme_E', 0.7), ('visemes/viseme_I', 0.7), ('faceunits/mouthStretchLeft', 0.3), ('faceunits/mouthStretchRight', 0.3)],
    'viseme_OO': [('own/mouthNarrow', 1.0), ('own/mouthRound', 0.8), ('own/teethBack', 1.0), ('faceunits/mouthPucker', 0.6), ('faceunits/jawOpen', 0.2)],
    'viseme_FV': [('own/teethBack', -0.04), ('faceunits/mouthRollLower', 0.2), ('faceunits/mouthLowerDownLeft', 0.15), ('faceunits/mouthLowerDownRight', 0.15), ('faceunits/mouthUpperUpLeft', 0.6), ('faceunits/mouthUpperUpRight', 0.6)],
    'viseme_MBP': [('visemes/viseme_PP', 1)],
    'viseme_UH': [('faceunits/jawOpen', 0.2), ('faceunits/mouthFunnel', 0.1), ('faceunits/mouthUpperUpLeft', -0.4), ('faceunits/mouthUpperUpRight', -0.4)],
}

# The outline of the face in the side view (referenz-kerstin/090_profil.png): below the eyes, forward of the root of
# the nose, in distances between the eyes.
PROFILE = [(-0.68, -0.13), (-0.44, -0.04), (-0.21, 0.065), (-0.05, 0.0), (0.10, 0.05), (0.34, 0.23), (0.49, 0.36),
           (0.57, 0.39), (0.65, 0.38), (0.73, 0.29), (0.81, 0.156), (0.96, 0.18), (1.04, 0.145), (1.19, 0.156),
           (1.35, 0.08), (1.53, 0.117), (1.66, 0.09), (1.74, 0.03)]
# The generated form template the face is laid onto (TRELLIS from the frontal reference view, thinned).
TEMPLATE = __import__('os').path.join(__import__('os').path.dirname(__file__), 'reference/politik/vorlage-frontal-farbe.ply')
BUST_BELOW_NECK = 1.7
BUST_HALF_WIDTH = 1.62
NECK_BLEND = (0.5, 0.5)
HEAD_WIDEN = 1.0
# The portrait's proportions, in distances between the eyes, measured down from the level of the eyes.
FACE = {'nose_tip': 0.58, 'mouth': 1.04, 'chin': 1.70, 'cheek_width': 2.29, 'jaw_width': 2.0}
SHOULDERS = 0.88
MOUTH_OPEN_BACK = True
HAIR_LIFT = 0.20
HAIR_WAVE = 0.06

SYSTEM = 'makehuman_system_assets_cc0/'
PORTRAIT = __import__('os').path.join(__import__('os').path.dirname(__import__('os').path.abspath(__file__)), 'portraits.png')
PARTS = {
    'eyes': SYSTEM + 'eyes/high-poly/high-poly.mhclo',
    'teeth': SYSTEM + 'teeth/teeth_base/teeth_base.mhclo',
    'lashes': SYSTEM + 'eyelashes/eyelashes01/eyelashes01.mhclo',
    'hair': __import__('os').environ.get('HAIR', 'hair01_cc0/hair/culturalibre_hair_02/culturalibre_hair_02.mhclo'),
    'suit': 'suits01_cc0/clothes/toigo_female_suit/toigo_female_suit.mhclo',
}

LOOK = {
    'skin': {'texture': SYSTEM + 'skins/middleage_caucasian_female/middleage_lightskinned_female_diffuse.png',
             'roughness': 0.62,
             # The portrait as the colour of the face. Points in the picture: her right eye, her left eye, mouth.
             'portrait': {'image': PORTRAIT, 'eyes': ((457.5, 264), (357.5, 260)), 'mouth': (407.5, 365),
                          'chin_below_mouth': 0.62, 'side': (0.78, 1.02), 'top': (0.75, 1.0), 'mouth_raise': 0.085, 'tone_lift': 1.12, 'roots_from': 1.22, 'hair_on_skin': True}},
    'eyes': {'texture': SYSTEM + 'eyes/materials/brown_eye.png', 'roughness': 0.3, 'size': 512, 'solid_only': True, 'adjust': lambda rgb: (rgb * 0.45 + rgb.mean(axis=2, keepdims=True) * 0.55) * (0.80, 0.73, 0.66)},
    'teeth': {'roughness': 0.5, 'size': 512, 'adjust': lambda rgb: rgb * (0.95, 0.92, 0.86)},
    'tongue': {'roughness': 0.4, 'size': 256},
    'brows': {'alpha': 'cut', 'size': 512, 'tint': {'dark': (0.10, 0.09, 0.09), 'light': (0.35, 0.33, 0.32)}},
    'lashes': {'alpha': 'cut', 'size': 512},
    'hair': {'alpha': 'cut', 'two_sided': True, 'roughness': 0.55, 'rigid': True,
             'tint': {'dark': (0.07, 0.07, 0.08), 'light': (0.52, 0.52, 0.55), 'gamma': 0.6, 'white': 0.5}},
    'suit': {'roughness': 0.85, 'hides_body': True, 'stands': True, 'below_neck': 0.2,
             'tint': {'dark': (0.035, 0.04, 0.07), 'light': (0.30, 0.32, 0.42)}},
}


def tube(path, across, up, wide, high, ring=14, fold=None, closed=False):
    """A soft band of cloth along a path; wide and high give its cross-section at every step."""
    import numpy as np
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


def extras(build, shape, armature, out_dir, scope):
    import numpy as np
    neck = scope['neck']
    body = sorted({v for face, g in zip(scope['faces'], scope['groups']) if g == 'body' for v in face})
    skin = shape[body]

    # The scarf: wound once round the neck, crossed in front, one end tucked into the blazer.
    band = skin[(skin[:, 1] > neck[1] + 0.15) & (skin[:, 1] < neck[1] + 0.6) & (np.abs(skin[:, 0]) < 0.9)]
    centre = np.array([0, neck[1] + 0.34, (band[:, 2].min() + band[:, 2].max()) / 2])
    rx = np.abs(band[:, 0]).max() + 0.13
    rz = (band[:, 2].max() - band[:, 2].min()) / 2 + 0.15
    print('scarf', centre, rx, rz)
    steps = 48
    turn = np.linspace(0, 2 * np.pi, steps + 1)[:-1]
    path = np.stack([centre[0] + rx * np.sin(turn),
                     centre[1] - 0.30 * np.cos(turn) + 0.05 * np.sin(3 * turn),
                     centre[2] + rz * np.cos(turn)], axis=1)
    outward = np.stack([np.sin(turn), np.zeros_like(turn), np.cos(turn)], axis=1)
    upward = np.tile(np.array([0.0, 1.0, 0.0]), (steps, 1))
    cloth = build.material('Scarf', colour=(0.74, 0.29, 0.03), roughness=0.9, two_sided=True)
    fold = lambda step, angle: 0.07 * np.sin(3 * angle + step * 2 * np.pi / 48 * 2) + 0.04 * np.sin(5 * angle - step * 2 * np.pi / 48)
    points, faces = tube(path, outward, upward, np.full(steps, 0.30), np.full(steps, 0.40), ring=20, fold=fold, closed=True)
    flat = lambda faces: (np.zeros((1, 2)), [[0] * len(f) for f in faces])
    uv, face_uv = flat(faces)
    build.add_object('Scarf', points, faces, uv, face_uv, {}, np.zeros(len(points)), cloth, armature)
    path2 = path + np.stack([0.06 * np.sin(turn + 0.6), -0.16 + 0.07 * np.sin(2 * turn + 1.0), 0.07 * np.cos(turn)], axis=1) \
        + outward * 0.10
    fold2 = lambda step, angle: 0.09 * np.sin(2 * angle + step * 2 * np.pi / 48 * 3 + 1.3) + 0.05 * np.sin(4 * angle + step * 2 * np.pi / 48 * 2)
    points, faces = tube(path2, outward, upward, np.full(steps, 0.26), np.full(steps, 0.30), ring=20, fold=fold2, closed=True)
    uv, face_uv = flat(faces)
    build.add_object('ScarfLower', points, faces, uv, face_uv, {}, np.zeros(len(points)), cloth, armature)
    # A dark wall at the back of the mouth.
    mouth = scope['mouth']
    wall_turn = np.linspace(0, np.pi, 9)
    wall = np.stack([np.zeros(9), mouth[1] + 0.02 + 0.3 * np.cos(wall_turn), mouth[2] - 0.75 + 0.25 * np.sin(wall_turn)], axis=1)
    points, faces = tube(wall, np.tile(np.array([1.0, 0, 0]), (9, 1)), np.tile(np.array([0, 0, 1.0]), (9, 1)),
                         0.5 * np.sin(wall_turn) + 0.05, np.full(9, 0.15), ring=12)
    uv, face_uv = flat(faces)
    build.add_object('MouthBack', points, faces, uv, face_uv, {}, np.ones(len(points)),
                     build.material('MouthBack', colour=(0.05, 0.015, 0.015), roughness=1.0, two_sided=True), armature)
    # The two ends cross below the chin and fall into the blazer.
    front = centre[2] + rz
    for name, side in (('ScarfEndA', 1), ('ScarfEndB', -1)):
        t = np.linspace(0, 1, 26)
        path = np.stack([side * (0.42 - 0.75 * t) * (1 - 0.35 * t), centre[1] - 0.30 - 1.25 * t,
                         front + 0.12 - 0.22 * t ** 2 + (0.05 if side > 0 else 0)], axis=1)
        along = np.gradient(path, axis=0)
        along /= np.linalg.norm(along, axis=1, keepdims=True)
        out = np.tile(np.array([0.0, 0.0, 1.0]), (len(t), 1))
        across = np.cross(along, out)
        across /= np.linalg.norm(across, axis=1, keepdims=True)
        points, faces = tube(path, across, out, 0.34 - 0.10 * t + 0.03 * np.sin(t * 9 + side), 0.17 - 0.05 * t,
                             ring=20, fold=lambda step, angle: 0.08 * np.sin(4 * angle + step * 0.2 + side))
        uv, face_uv = flat(faces)
        build.add_object(name, points, faces, uv, face_uv, {}, np.zeros(len(points)), cloth, armature)

    # Gold ear rings: a small broad hoop at each ear lobe.
    head = skin[skin[:, 1] > neck[1] + 0.5]
    gold = build.material('Gold', colour=(0.95, 0.66, 0.22), roughness=0.3, metallic=1.0)
    for name, side in (('EarringL', 1), ('EarringR', -1)):
        x = head[:, 0] * side
        ear = head[x > x.max() - 0.16]
        lobe = ear[np.argsort(ear[:, 1])[:6]].mean(axis=0)
        print('lobe', lobe)
        turn = np.linspace(0, 2 * np.pi, 17)
        path = np.stack([np.full_like(turn, lobe[0] - side * 0.03), lobe[1] - 0.05 + 0.06 * np.cos(turn),
                         lobe[2] + 0.06 * np.sin(turn)], axis=1)
        radial = np.stack([np.zeros_like(turn), np.cos(turn), np.sin(turn)], axis=1)
        sideways = np.tile(np.array([1.0, 0.0, 0.0]), (len(turn), 1))
        points, faces = tube(path, sideways, radial, np.full(len(turn), 0.045), np.full(len(turn), 0.022), ring=8)
        uv, face_uv = flat(faces)
        build.add_object(name, points, faces, uv, face_uv, {}, np.ones(len(points)), gold, armature)


    # The hair: the portrait's full, wavy hair swept up and back has no ready-made counterpart. The close-fitting
    # cap keeps its hair line, is refined, lifted away from the skull and given waves that run from front to back.
    import bpy
    hair = bpy.data.objects['Hair']
    refine = hair.modifiers.new('Refine', 'SUBSURF')
    refine.levels = 2
    bpy.context.view_layer.objects.active = hair
    hair.modifiers.move(len(hair.modifiers) - 1, 0)
    bpy.ops.object.modifier_apply(modifier='Refine')
    top = head[:, 1].max()
    crown = head[head[:, 1] > top - 0.8]
    back, front = crown[:, 2].min(), crown[:, 2].max()
    mid = np.array([0.0, top - 1.0, (front + back) / 2])
    co = np.zeros(len(hair.data.vertices) * 3)
    hair.data.vertices.foreach_get('co', co)
    co = co.reshape(-1, 3)
    p = np.stack([co[:, 0], co[:, 2], -co[:, 1]], axis=1) * 10 - mid        # back in the figure's own measure
    r = np.linalg.norm(p, axis=1)
    d = p / r[:, None]
    theta = np.arctan2(d[:, 1], d[:, 2])                                      # 0 in front, 90 degrees on top
    step = lambda lo, hi, v: np.clip((v - lo) / (hi - lo), 0, 1) ** 2 * (3 - 2 * np.clip((v - lo) / (hi - lo), 0, 1))
    high = step(-0.45, 0.35, d[:, 1])                                         # nothing at the ears and the nape
    lift = HAIR_LIFT * high * (0.75 + 0.45 * np.sin(np.clip(theta, 0, np.pi)) + 0.25 * step(0.2, 0.9, d[:, 2]))
    lift = lift + 0.16 * high * d[:, 0] ** 2
    sweep = d[:, 0] * 7.5 + 1.1 * np.sin(theta * 2.3 + d[:, 0] * 2.0) + 0.5 * np.sin(theta * 5.1)
    waves = HAIR_WAVE * high * (np.sin(sweep * 2.6) * 0.6 + np.sin(sweep * 1.3 + 1.0) * 0.4)
    p = d * (r * (1 + lift) + waves)[:, None] + mid
    fringe = step(0.25, 0.8, d[:, 2]) * step(-0.1, 0.4, d[:, 1])           # the front falls a little over the forehead
    p[:, 2] += 0.10 * fringe
    p[:, 1] -= 0.16 * fringe * (0.6 + 0.4 * np.sin(d[:, 0] * 4 + 0.8))
    co = np.stack([p[:, 0], -p[:, 2], p[:, 1]], axis=1) / 10
    hair.data.vertices.foreach_set('co', co.reshape(-1))
    hair.data.update()
    # The light strand: from the forehead on her right up and back, its edges following the waves.
    hair_part = scope['parts'][list(PARTS).index('hair')]
    light = build.prepare_texture(hair_part.texture(), 'hair-light', out_dir, 1024, keep_alpha=True,
                                  tint={'dark': (0.11, 0.11, 0.12), 'light': (0.70, 0.70, 0.73), 'gamma': 0.58, 'white': 0.5})
    hair.data.materials.append(build.material('HairLight', light, roughness=0.5, alpha='cut', two_sided=True))
    strand = d[:, 0] + 0.07 * np.sin(theta * 3.0) + 0.05 * np.sin(theta * 11.0 + d[:, 0] * 30)
    for polygon in hair.data.polygons:
        ids = list(polygon.vertices)
        if -0.34 < strand[ids].mean() < -0.10 and d[ids, 2].mean() > -0.25 and d[ids, 1].mean() > 0.15:
            polygon.material_index = 1

    # Over the base volume: layers of strand cards that run with the sweep of the hair.
    import hair_cards
    tones = [(0.13, 0.13, 0.15), (0.20, 0.20, 0.22), (0.28, 0.28, 0.30), (0.36, 0.36, 0.38), (0.45, 0.45, 0.47),
             (0.60, 0.60, 0.62), (0.74, 0.74, 0.76), (0.86, 0.86, 0.88)]

    def pick(direction, rng):
        # The light strand runs from her right forehead up and back; elsewhere soft bands of grey, darker below.
        across = direction[0] + 0.07 * np.sin(direction[1] * 6)
        if -0.40 < across < -0.06 and direction[1] > 0.1 and direction[2] > -0.5:
            return int(rng.choice([5, 6, 7], p=[0.3, 0.45, 0.25]))
        band = 2.0 + 1.2 * np.sin(across * 9 + 1.0) + 0.6 * np.sin(direction[2] * 4) - 1.2 * max(0.0, 0.25 - direction[1])
        return int(np.clip(round(band + rng.normal(0, 0.25)), 0, 5))

    def flow(direction):
        # Up and back from the forehead and over to her left; down and back at the sides and in the nape.
        down = 1 - min(1.0, max(0.0, (direction[1] + 0.1) / 0.6))
        return (0.45 * (1 - down) + 0.15 * np.sin(direction[2] * 5), 0.25 - 1.1 * down, -1.0 + 0.3 * down)

    hair_cards.lay(build, shape, armature, scope, out_dir, tones, pick, flow)


# Closing lids travel a little forward, so they slide over the eyeball instead of through it (decimetres).
LID_FORWARD = 0.04
# Colours of hair and clothes come from the template; these bring them to the portrait: darker hair, an orange scarf.
SHELL_LOOK = {'hair_goes': ((-1, -1.1, -0.3, -0.7, -0.2), (1, -1.0, -0.2, -0.7, -0.28)), 'ears_closer': 0.6, 'neck_inside_tone': (0.42, 0.29, 0.21), 'cheek_side_even': 6, 'hair_thins_not_beside': 0.7, 'side_hair_sink': 0.06, 'hair_thins_below': 0.0, 'side_hair_stays': 0.38, 'hair_thins_out': 0.15, 'hair_thins_on_skin': 0.2, 'chest_back': 0.1, 'ears_clear': True, 'ears_clear_upto': 0.5, 'ears_clear_front': 0.15, 'ear_studs': {'size': 0.085, 'colour': (0.62, 0.4, 0.09)}, 'chest_to': 1.4, 'bust_to': (2.45, 2.3), 'warm_heals': 0.14, 'rim_inside_goes': True, 'warm_heals_behind': 0.35, 'fill_holes': 400, 'hair_gamma': 1.35, 'hair_gain': 0.95, 'hair_colour': 0.3, 'warm': (0.95, 0.74, 0.6),
              # The frontal reference view the template was made from; in it: her two eyes and her mouth.
              'hair_picture': {'image': __import__('os').path.join(__import__('os').path.dirname(__import__('os').path.abspath(__file__)), 'reference', 'politik', '000_frontal.png'),
                               'eyes': ((253, 176), (170, 176)), 'mouth': (209, 258)}}
TEETH_NARROW = 0.12
# Moves the teeth (right, up, forward), in eye distances; none needed here.
TEETH_SHIFT = (0.0, 0.0, 0.0)

# Built as the animatable face inside the generated template's hair and clothes, in colour.
# The opening of her scarf is wider than the neck's end: the neck goes on behind the scarf, else a black rim shows.
TEMPLATE_SKIN = {'neck_down': 0.8}
STAGE = 'figure'
