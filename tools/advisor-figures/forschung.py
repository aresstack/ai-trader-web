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
    ('faceunits/cheekSquintLeft', 0.0), ('faceunits/cheekSquintRight', 0.0),
    ('faceunits/eyeBlinkLeft', 0.14), ('faceunits/eyeBlinkRight', 0.14),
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
             # Taken from the frontal reference view: the portrait itself is turned a little, which put brows and
             # painted glasses in the wrong places.
             'portrait': {'image': os.path.join(os.path.dirname(PORTRAIT), 'reference/forschung/000_frontal.png'),
                          'eyes': ((249, 177), (165, 181)), 'mouth': (212, 264), 'eye_size': (23, 10), 'eye_fill_from': 22,
                          'thin_lines_out': 7,
                          'chin_below_mouth': 0.70, 'side': (0.75, 0.98), 'top': (0.45, 0.72), 'mouth_raise': 0.1, 'hair_beside': 0.74, 'hair_dark': 0.3, 'gain': 1.12,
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


def shell_extras(build, shape, armature, out_dir, scope):
    extra_parts.glasses(build, armature, scope, radius=0.33, colour=(0.16, 0.15, 0.15))


# The generated form template the face is laid onto (TRELLIS from the frontal reference view, thinned).
TEMPLATE = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'reference/forschung/vorlage-frontal-farbe.ply')
# Closing lids travel a little forward, so they slide over the eyeball instead of through it (decimetres).
LID_FORWARD = 0.04
# Colours of hair and clothes come from the template.
SHELL_LOOK = {'hair_thins_out': 0.15, 'hair_thins_on_skin': 0.2, 'ears_clear': True, 'neck_skin_goes': True, 'ears_clear_front': 0.2, 'chest_to': 1.4, 'neck_half_width': 0.95, 'bust_to': (2.45, 2.3), 'bust_below_neck': 0.3, 'gold': (0.12, 0.09, 0.08), 'inside_floor': 0.1, 'loose_bag_goes': True, 'fringe_stays': 0.2, 'inside_half_width': 0.2, 'skull_top': 1.1, 'skull_back': 1.5, 'flat_goes': True, 'fill_holes': 60, 'hair_dark': 0.5, 'hair_below': 1.45, 'hair_tone': (0.12, 0.09, 0.08), 'hair_back': 1.0, 'bowl': 0.2, 'hair_picture': {'image': os.path.join(os.path.dirname(os.path.abspath(__file__)), 'reference', 'forschung', '000_frontal.png'),
                               'eyes': ((249, 177), (165, 181)), 'mouth': (212, 264)}}
TEETH_NARROW = 0.4
TEETH_CUT_BELOW = 0.17
# Built as the animatable face inside the generated template's hair and clothes, in colour.
STAGE = 'figure'
# Her glasses hide the root of the nose, which the first guess of the template's size goes by.
# Her glasses and fringe mislead the fit of the template's size (left free it ends at 3.44, the face then is a quarter too big).
# Her neckline is low: the neck goes on behind the shirt, else a black slit shows above it.
TEMPLATE_SKIN = {'scale': 4.2, 'neck_down': 0.6}
