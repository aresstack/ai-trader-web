#!/bin/bash
# Fetches what the figures are built from into ./work (not part of the repository, about 650 MB):
# the MakeHuman base mesh with its shapes (from the MPFB source) and the CC0 asset packs.
set -e
cd "$(dirname "$0")"
mkdir -p work/src work/packs/x
cd work
[ -d src/mpfb2-master ] || curl -L https://codeload.github.com/makehumancommunity/mpfb2/tar.gz/refs/heads/master | tar xz -C src
base=https://files.makehumancommunity.org
for pack in functional/faceunits01 functional/visemes02 asset_packs/makehuman_system_assets/makehuman_system_assets_cc0 \
            asset_packs/skins01/skins01_cc0 asset_packs/suits01/suits01_cc0 asset_packs/hair01/hair01_cc0; do
    name=$(basename $pack)
    [ -f packs/$name.zip ] || curl -L -o packs/$name.zip $base/$pack.zip
    [ -d packs/x/$name ] || (mkdir -p packs/x/$name && cd packs/x/$name && unzip -q ../../$name.zip)
done
[ -d venv ] || (python3 -m venv venv && ./venv/bin/pip install -q bpy pillow numpy scipy trimesh rtree xatlas)
echo ready
