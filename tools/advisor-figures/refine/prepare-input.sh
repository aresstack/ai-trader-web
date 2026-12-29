#!/usr/bin/env bash
# Extract the exact original models and crop the provided portrait sheet.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
root="$(git -C "$here" rev-parse --show-toplevel)"
base=29eca057fe0a3e64c66f855b44485c7f5ee79c73
mkdir -p "$here/input" "$here/output"
for name in politik handel forschung; do
 git -C "$root" show "$base:ai-trader-adapter-avatar/src/main/resources/avatars/$name.glb" > "$here/input/$name.glb"
done
git -C "$root" show "$base:tools/advisor-figures/portraits.png" > "$here/input/portraits.png"
python - "$here" <<'PY'
from pathlib import Path
import sys
from PIL import Image
d=Path(sys.argv[1])/'input'
im=Image.open(d/'portraits.png')
for i,name in enumerate(('politik','handel','forschung')):
    im.crop((724*i,0,724*(i+1),724)).save(d/f'{name}-portrait.png')
PY
