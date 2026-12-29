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
    ('faceunits/cheekSquintLeft', 0.2), ('faceunits/cheekSquintRight', 0.2),
    ('faceunits/eyeBlinkLeft', 0.12), ('faceunits/eyeBlinkRight', 0.12),
]

# The figure's face shapes, mixed from MakeHuman's ARKit face units and Meta visemes.
MORPHS = {
    'eyeBlink': [('faceunits/eyeBlinkLeft', 1), ('faceunits/eyeBlinkRight', 1)],
    'viseme_AA': [('visemes/viseme_aa', 0.75)],
    'viseme_EE': [('visemes/viseme_E', 0.5), ('visemes/viseme_I', 0.5)],
    'viseme_OO': [('visemes/viseme_O', 0.5), ('visemes/viseme_U', 0.5)],
    'viseme_FV': [('visemes/viseme_FF', 1)],
    'viseme_MBP': [('visemes/viseme_PP', 1)],
    'viseme_UH': [('visemes/viseme_nn', 0.5), ('visemes/viseme_DD', 0.5)],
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
                          'tone_lift': 1.1, 'roots_from': 1.0, 'roots': (0.05, 0.045, 0.04)}},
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
