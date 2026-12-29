#!/bin/bash
# Builds a figure, puts it where the program finds it and draws it in the program's own engine next to the
# portrait: ./preview.sh politik ["rest turned blink mouth-AA"]   -> <name>/sheet.png
# Needs ./fetch_assets.sh once; on a machine without a screen run it under xvfb-run.
set -e
here="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$here/../.." && pwd)"
name=$1
mkdir -p "$here/$name"
if [ -f "$here/$name/HAND_FINISHED" ] && [ -z "$FORCE" ]; then
    echo "$name was finished by hand in Blender; building from the recipe would replace it. Set FORCE=1 to do so anyway." >&2
    exit 1
fi
"$here/work/venv/bin/python" "$here/build_figure.py" "$here/$name.py" "$here/$name/$name.glb" > "$here/work/build-$name.log" 2>&1 \
    || { tail -20 "$here/work/build-$name.log"; exit 1; }
cp "$here/$name/$name.glb" "$repo/ai-trader-adapter-avatar/src/main/resources/avatars/$name.glb"
rm -rf "$here/work/preview-$name"
(cd "$repo" && ./gradlew -q :ai-trader-adapter-avatar:figurePreview -Pfigure=avatars/$name.glb -Pout="$here/work/preview-$name")
"$here/work/venv/bin/python" - "$here" "$name" "${2:-rest turned blink mouth-AA}" <<'P'
import sys
from PIL import Image
here, name, which = sys.argv[1], sys.argv[2], sys.argv[3].split()
ims = [Image.open(f'{here}/work/preview-{name}/{w}.png') for w in which]
crop = {'politik': (60, 20, 680, 700), 'handel': (770, 20, 1390, 700), 'forschung': (1470, 20, 2090, 700)}[name]
ref = Image.open(f'{here}/portraits.png').convert('RGB').crop(crop).resize((729, 800))
sheet = Image.new('RGB', (ref.width + 640 * len(ims), 800), (27, 31, 39))
sheet.paste(ref, (0, 0))
for i, im in enumerate(ims):
    sheet.paste(im, (ref.width + i * 640, 0), im)
sheet.resize((sheet.width // 2, sheet.height // 2), Image.LANCZOS).save(f'{here}/{name}/sheet.png')
P
echo "$here/$name/sheet.png"
