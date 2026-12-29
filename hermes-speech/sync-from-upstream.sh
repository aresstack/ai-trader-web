#!/usr/bin/env bash
# Copies the speech library (module hermes-speech of aresstack/hermes) unchanged into this folder and notes the
# upstream commit and the checksum of every file in UPSTREAM.sha256.
#
#   hermes-speech/sync-from-upstream.sh <commit|tag|branch>
#
# HERMES_DIR=<path> reads an existing checkout of aresstack/hermes (it is not changed; the commit is read with
# git archive). Without it the repository is cloned into a temporary folder.
set -euo pipefail

[ $# -eq 1 ] || { sed -n '2,8p' "$0" | sed 's/^# \{0,1\}//'; exit 2; }
here="$(cd "$(dirname "$0")" && pwd)"
workdir="$(mktemp -d)"
trap 'rm -rf "$workdir"' EXIT

if [ -n "${HERMES_DIR:-}" ]; then
  source_repo="$HERMES_DIR"
else
  source_repo="$workdir/hermes.git"
  git clone --quiet --bare --filter=blob:none https://github.com/aresstack/hermes.git "$source_repo"
fi
commit="$(git -C "$source_repo" rev-parse --verify "$1^{commit}")"
mkdir -p "$workdir/tree"
git -C "$source_repo" archive "$commit" hermes-speech/src | tar -x -C "$workdir/tree"

rm -rf "${here:?}/src"
cp -R "$workdir/tree/hermes-speech/src" "$here/src"
{
  echo "# upstream https://github.com/aresstack/hermes.git $commit"
  (cd "$here" && find src -type f | LC_ALL=C sort | while IFS= read -r file; do
    printf '%s  %s\n' "$(perl -0777 -pe 's/\r\n/\n/g' "$file" | sha256sum | cut -d' ' -f1)" "$file"
  done)
} > "$here/UPSTREAM.sha256"
echo "hermes-speech copied from $commit; UPSTREAM.sha256 updated."
