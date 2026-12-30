#!/usr/bin/env python3
"""Takes the files the program ships out of an official Pyodide release.

    python3 -I update-pyodide.py pyodide-314.0.8.tar.bz2

The release is the file "pyodide-<version>.tar.bz2" (not "pyodide-core") of
https://github.com/pyodide/pyodide/releases. The files are copied unchanged. Only the list of packages is cut
down to the ones that are shipped, so an import of anything else fails at once and by name.
"""
import hashlib
import json
import pathlib
import sys
import tarfile

CORE = ["pyodide.mjs", "pyodide.asm.mjs", "pyodide.asm.wasm", "python_stdlib.zip"]
WANTED = ["numpy", "pandas", "tzdata", "scipy", "statsmodels", "scikit-learn", "lightgbm", "matplotlib"]
TARGET = pathlib.Path(__file__).resolve().parent / "src/main/resources/python/pyodide"


def main(release):
    with tarfile.open(release) as archive:
        names = {pathlib.PurePosixPath(member.name).name: member for member in archive if member.isfile()}

        def read(name):
            return archive.extractfile(names[name]).read()

        lock = json.loads(read("pyodide-lock.json"))
        needed = {}

        def need(name):
            if name in needed:
                return
            needed[name] = lock["packages"][name]
            for other in needed[name]["depends"]:
                need(other)

        for name in WANTED:
            need(name)
        TARGET.mkdir(parents=True, exist_ok=True)
        for old in TARGET.iterdir():
            old.unlink()
        sums = {}
        for name in CORE + sorted(package["file_name"] for package in needed.values()):
            content = read(name)
            sums[name] = hashlib.sha256(content).hexdigest()
            (TARGET / name).write_bytes(content)
        for package in needed.values():
            if sums[package["file_name"]] != package["sha256"]:
                sys.exit(package["file_name"] + " does not match the release's own list")
        lock["packages"] = {name: needed[name] for name in sorted(needed)}
        (TARGET / "pyodide-lock.json").write_text(json.dumps(lock, indent=1, sort_keys=True) + "\n", encoding="utf-8")
        (TARGET / "SHA256SUMS").write_text("".join(f"{value}  {name}\n" for name, value in sorted(sums.items())), encoding="utf-8")
    total = sum(path.stat().st_size for path in TARGET.iterdir())
    print(f"{len(sums)} files, {total / 1e6:.1f} MB, Python {lock['info']['python']}")


if __name__ == "__main__":
    main(sys.argv[1])
