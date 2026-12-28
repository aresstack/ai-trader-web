"""The research advisor: a scientist around forty-five, short dark hair swept to one side, round glasses, navy jacket."""
import os

import extra_parts

NAME = 'forschung'

SHAPE = [
    ('macrodetails/universal-female-young-averagemuscle-averageweight', 0.68),
    ('macrodetails/universal-female-old-averagemuscle-averageweight', 0.32),
    ('macrodetails/caucasian-female-young', 0.68),
    ('macrodetails/caucasian-female-old', 0.32),
    ('cheek/l-cheek-bones-incr', 0.5), ('cheek/r-cheek-bones-incr', 0.5),
    ('faceunits/mouthSmileLeft', 0.36), ('faceunits/mouthSmileRight', 0.36),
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
BUST_HALF_WIDTH = 1.62
NECK_BLEND = (0.5, 0.5)
HEAD_WIDEN = 1.06
SHOULDERS = 0.88
MOUTH_OPEN_BACK = True

SYSTEM = 'makehuman_system_assets_cc0/'
PORTRAIT = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'portraits.png')
PARTS = {
    'eyes': SYSTEM + 'eyes/high-poly/high-poly.mhclo',
    'teeth': SYSTEM + 'teeth/teeth_base/teeth_base.mhclo',
    'lashes': SYSTEM + 'eyelashes/eyelashes01/eyelashes01.mhclo',
    'hair': SYSTEM + 'hair/short04/short04.mhclo',
    'suit': 'suits01_cc0/clothes/toigo_female_suit/toigo_female_suit.mhclo',
}

LOOK = {
    'skin': {'texture': SYSTEM + 'skins/middleage_caucasian_female/middleage_lightskinned_female_diffuse.png',
             'roughness': 0.62,
             # The portrait as the colour of the face. Points in the picture: her left eye, her right eye, mouth.
             'portrait': {'image': PORTRAIT, 'eyes': ((1857.5, 260), (1747.5, 269)), 'mouth': (1812.5, 371),
                          'chin_below_mouth': 0.70, 'side': (0.75, 0.98), 'top': (0.45, 0.72), 'mouth_raise': 0.085, 'hair_dark': 0.3, 'gain': 1.12,
                          'tone_lift': 1.0, 'roots_from': 0.95, 'roots': (0.06, 0.05, 0.045)}},
    'eyes': {'texture': SYSTEM + 'eyes/materials/brown_eye.png', 'roughness': 0.3, 'size': 512, 'solid_only': True,
             'adjust': lambda rgb: (rgb * 0.45 + rgb.mean(axis=2, keepdims=True) * 0.55) * (0.98, 0.9, 0.8)},
    'teeth': {'roughness': 0.5, 'size': 512, 'adjust': lambda rgb: rgb * (0.95, 0.92, 0.86)},
    'lashes': {'alpha': 'cut', 'size': 512},
    'hair': {'alpha': 'cut', 'two_sided': True, 'roughness': 0.55, 'rigid': True,
             'tint': {'dark': (0.02, 0.017, 0.015), 'light': (0.30, 0.26, 0.24), 'gamma': 0.8}},
    'suit': {'roughness': 0.85, 'hides_body': True, 'stands': True,
             'tint': {'dark': (0.03, 0.04, 0.075), 'light': (0.28, 0.33, 0.45)}},
}


def extras(build, shape, armature, out_dir, scope):
    extra_parts.mouth_back(build, armature, scope)
    extra_parts.shape_hair(shape, scope, lift=0.13, wave=0.04, sides=0.06, fringe=0.14)
    extra_parts.glasses(build, armature, scope, radius=0.36)
