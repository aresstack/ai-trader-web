"""Reads MakeHuman's open formats: the base mesh, targets (shapes) and fitted parts such as hair and clothes."""
import gzip
import os
import numpy as np


def read_obj(path):
    """Vertices, texture coordinates, faces (vertex indices, texture indices) and the group of every face."""
    verts, uvs, faces, face_uvs, groups = [], [], [], [], []
    group = ''
    with open(path, encoding='utf-8', errors='replace') as lines:
        for line in lines:
            parts = line.split()
            if not parts:
                continue
            if parts[0] == 'v':
                verts.append([float(v) for v in parts[1:4]])
            elif parts[0] == 'vt':
                uvs.append([float(v) for v in parts[1:3]])
            elif parts[0] == 'g':
                group = parts[1] if len(parts) > 1 else ''
            elif parts[0] == 'f':
                corners = [c.split('/') for c in parts[1:]]
                faces.append([int(c[0]) - 1 for c in corners])
                face_uvs.append([int(c[1]) - 1 if len(c) > 1 and c[1] else 0 for c in corners])
                groups.append(group)
    return np.array(verts), np.array(uvs) if uvs else np.zeros((1, 2)), faces, face_uvs, groups


def read_target(path, count):
    """A shape as one offset per vertex of the base mesh."""
    offsets = np.zeros((count, 3))
    opener = gzip.open if path.endswith('.gz') else open
    with opener(path, 'rt', encoding='utf-8', errors='replace') as lines:
        for line in lines:
            parts = line.split()
            if len(parts) == 4 and not parts[0].startswith('#'):
                offsets[int(parts[0])] = [float(v) for v in parts[1:]]
    return offsets


class Part:
    """A part fitted to the body: every vertex hangs on three vertices of the base mesh."""

    def __init__(self, mhclo):
        self.folder = os.path.dirname(mhclo)
        self.name = os.path.basename(mhclo)[:-6]
        self.scales = {}
        self.delete = []
        self.material = None
        refs, weights, offsets = [], [], []
        mode = 'head'
        obj = None
        with open(mhclo, encoding='utf-8', errors='replace') as lines:
            for line in lines:
                parts = line.split()
                if not parts or parts[0].startswith('#'):
                    continue
                key = parts[0]
                if key == 'verts':
                    mode = 'verts'
                elif key == 'delete_verts':
                    mode = 'delete'
                elif key in ('x_scale', 'y_scale', 'z_scale'):
                    self.scales[key[0]] = (int(parts[1]), int(parts[2]), float(parts[3]))
                elif key == 'obj_file':
                    obj = parts[1]
                elif key == 'material':
                    self.material = parts[1]
                elif mode == 'verts' and (key.lstrip('-').isdigit()):
                    if len(parts) == 1:
                        refs.append([int(parts[0])] * 3)
                        weights.append([1, 0, 0])
                        offsets.append([0, 0, 0])
                    else:
                        refs.append([int(v) for v in parts[0:3]])
                        weights.append([float(v) for v in parts[3:6]])
                        offsets.append([float(v) for v in parts[6:9]])
                elif mode == 'delete':
                    tokens = parts
                    i = 0
                    while i < len(tokens):
                        if i + 2 < len(tokens) and tokens[i + 1] == '-':
                            self.delete.extend(range(int(tokens[i]), int(tokens[i + 2]) + 1))
                            i += 3
                        else:
                            self.delete.append(int(tokens[i]))
                            i += 1
                elif mode != 'head':
                    mode = 'other'
        self.refs = np.array(refs)
        self.weights = np.array(weights)
        self.offsets = np.array(offsets)
        self.verts, self.uvs, self.faces, self.face_uvs, _ = read_obj(os.path.join(self.folder, obj))
        assert len(self.verts) == len(self.refs), (self.name, len(self.verts), len(self.refs))

    def fit(self, base):
        """Where the part's vertices lie on a body of the given shape."""
        scale = np.ones(3)
        for axis, (a, b, size) in self.scales.items():
            i = 'xyz'.index(axis)
            scale[i] = abs(base[a][i] - base[b][i]) / size
        hung = (base[self.refs] * self.weights[:, :, None]).sum(axis=1)
        return hung + self.offsets * scale

    def texture(self, key='diffuseTexture'):
        if not self.material:
            return None
        return material_value(os.path.join(self.folder, self.material), key)


def material_value(mhmat, key):
    with open(mhmat, encoding='utf-8', errors='replace') as lines:
        for line in lines:
            parts = line.split()
            if len(parts) >= 2 and parts[0] == key:
                return os.path.normpath(os.path.join(os.path.dirname(mhmat), parts[1]))
    return None
