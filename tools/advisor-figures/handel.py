"""The trade advisor: a market analyst in his forties, short dark curly hair, short beard, dark green jacket."""
import os

import extra_parts

NAME = 'handel'

SHAPE = [
    ('macrodetails/universal-male-young-averagemuscle-averageweight', 0.65),
    ('macrodetails/universal-male-old-averagemuscle-averageweight', 0.35),
    ('macrodetails/caucasian-male-young', 0.65),
    ('macrodetails/caucasian-male-old', 0.35),
    ('faceunits/mouthSmileLeft', 0.32), ('faceunits/mouthSmileRight', 0.32),
    ('faceunits/cheekSquintLeft', 0.0), ('faceunits/cheekSquintRight', 0.0),
    ('eyes/l-eye-scale-incr', 0.25), ('eyes/r-eye-scale-incr', 0.25),
    ('eyes/l-eye-height2-incr', 0.4), ('eyes/r-eye-height2-incr', 0.4),
    # The lips rest on each other: no slit that shows the teeth.
    ('faceunits/mouthLowerDownLeft', -0.3), ('faceunits/mouthLowerDownRight', -0.3), ('faceunits/mouthUpperUpLeft', -0.3), ('faceunits/mouthUpperUpRight', -0.3),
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

BUST_BELOW_NECK = 1.7
BUST_HALF_WIDTH = 1.75
NECK_BLEND = (0.5, 0.5)
HEAD_WIDEN = 1.04
SHOULDERS = 0.9
MOUTH_OPEN_BACK = True

SYSTEM = 'makehuman_system_assets_cc0/'
PORTRAIT = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'portraits.png')
PARTS = {
    'eyes': SYSTEM + 'eyes/high-poly/high-poly.mhclo',
    'teeth': SYSTEM + 'teeth/teeth_base/teeth_base.mhclo',
    'lashes': SYSTEM + 'eyelashes/eyelashes01/eyelashes01.mhclo',
    'hair': SYSTEM + 'hair/short01/short01.mhclo',
    'suit': 'suits01_cc0/clothes/toigo_male_suit_3/toigo_male_suit_3.mhclo',
}

LOOK = {
    'skin': {'texture': SYSTEM + 'skins/middleage_caucasian_male/middleage_lightskinned_male_diffuse.png',
             'roughness': 0.62,
             # The portrait as the colour of the face. Points in the picture: his left eye, his right eye, mouth.
             'portrait': {'image': PORTRAIT, 'eyes': ((1145, 256), (1035, 261)), 'mouth': (1100, 372),
                          'chin_below_mouth': 0.73, 'side': (0.8, 1.02), 'top': (0.68, 0.92), 'mouth_raise': 0.085, 'hair_dark': 0.3, 'gain': 1.3,
                          'tone_lift': 1.2, 'roots_from': 1.15, 'roots_strength': 0.35, 'roots': (0.05, 0.045, 0.04)}},
    'eyes': {'texture': SYSTEM + 'eyes/materials/brown_eye.png', 'roughness': 0.3, 'size': 512, 'solid_only': True,
             'adjust': lambda rgb: (rgb * 0.45 + rgb.mean(axis=2, keepdims=True) * 0.55) * (0.98, 0.9, 0.8)},
    'teeth': {'roughness': 0.5, 'size': 512, 'adjust': lambda rgb: rgb * (0.95, 0.92, 0.86)},
    'lashes': {'alpha': 'cut', 'size': 512},
    'hair': {'alpha': 'cut', 'two_sided': True, 'roughness': 0.6, 'rigid': True,
             'tint': {'dark': (0.015, 0.013, 0.012), 'light': (0.22, 0.20, 0.19), 'gamma': 0.8}},
    'suit': {'roughness': 0.85, 'hides_body': True, 'stands': True,
             'tint': {'dark': (0.02, 0.05, 0.045), 'light': (0.22, 0.36, 0.33)}},
}


def extras(build, shape, armature, out_dir, scope):
    extra_parts.mouth_back(build, armature, scope)
    extra_parts.shape_hair(shape, scope, lift=0.09, wave=0.05, sides=0.03)


# The generated form template the face is laid onto (TRELLIS from the frontal reference view, thinned).
TEMPLATE = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'reference/handel/vorlage-frontal-farbe.ply')
# Closing lids travel a little forward, so they slide over the eyeball instead of through it (decimetres).
LID_FORWARD = 0.04
# Colours of hair and clothes come from the template.
SHELL_LOOK = {'hair_thins_out': 0.1, 'hair_thins_on_skin': 0.2, 'ears_clear': True, 'ears_clear_behind': 0.4, 'chest_to': 1.4, 'bust_to': (2.85, 2.6), 'temple': (0.72, 0.68, 0.64), 'scalp': (0.8, 0.78, 0.76), 'inside_floor': 0.1, 'neck_to': 2.6, 'cloth_back': 1.0, 'inside_half_width': 0.2, 'flat_goes': True, 'hair_dark': 0.45, 'hair_below': 1.2, 'hair_tone': (0.085, 0.08, 0.08), 'bowl': 0.2, 'beard': True, 'hair_back': 1.0, 'hair_picture': {'image': os.path.join(os.path.dirname(os.path.abspath(__file__)), 'reference', 'handel', '000_frontal.png'),
                               'eyes': ((262, 154), (186, 155)), 'mouth': (225, 237)}}
TEETH_NARROW = 0.12
# His skin is darker than the default tells from hair and cloth.
TEMPLATE_SKIN = {'blue_min': 0.17, 'neck_reach': 0.9}
TEETH_CUT_BELOW = 0.17
# Built as the animatable face inside the generated template's hair and clothes, in colour.
STAGE = 'figure'
