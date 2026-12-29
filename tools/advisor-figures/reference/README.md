# Reference views

One folder per advisor with eight views round the head, 45 degrees apart, named by the intended angle
(`000_frontal`, `045_dreiviertel`, `090_profil`, `135_hinten_dreiviertel`, `180_hinten`, `225_hinten_dreiviertel`,
`270_profil`, `315_dreiviertel`) and the sheet they were cut from (`turnaround.png`).

The views were generated from the advisor's portrait (`../portraits.png`), they are not calibrated photographs:
the angles are intended values, and hair, folds and details can differ slightly from view to view. They serve as the
character sheet for modelling: outline of the face in profile, shape of the hair from all sides, fall of the scarf.
The recipe's `FACE` and `PROFILE` values are measured in them.

The file names follow the view actually shown, the same for all three: in `045` and `090` the face points to the
right edge of the picture, in `270` and `315` to the left edge. The research advisor's sheet (`forschung/turnaround.png`)
turns the other way round than the other two, so its single views are named by what they show, not by their place
on the sheet; the three-quarter view that was generated separately is there in full size as well.

`<advisor>/mundformen/` (so far `politik` and `handel`) holds the same kind of sheet for the face in motion: every face shape of the model contract
(`viseme_AA`, `viseme_EE`, `viseme_OO`, `viseme_FV`, `viseme_MBP`, `viseme_UH`, `eyeBlink`) and `neutral`, each from
the front (`frontal/`) and in profile (`profil/`), named like the shape, plus the two sheets they were cut from.
They show the end position of each shape; in speech only a part of it is seen. They are generated pictures as well,
so they guide how the one head is deformed, they are not measurements.
