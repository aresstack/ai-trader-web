# Thins a generated mesh so it can be kept as a form template; the colours of the points go along:
#   python thin.py <generated.ply> <template.ply> 120000
import sys, numpy as np, open3d as o3d
src, dst, faces = sys.argv[1], sys.argv[2], int(sys.argv[3])
m = o3d.io.read_triangle_mesh(src)
m.remove_duplicated_vertices(); m.remove_degenerate_triangles()
m = m.simplify_quadric_decimation(faces)
m.remove_unreferenced_vertices()
m.compute_vertex_normals()
v = np.asarray(m.vertices); print(src, len(v), len(m.triangles), v.min(0).round(3), v.max(0).round(3))
o3d.io.write_triangle_mesh(dst, m, write_ascii=False, write_vertex_normals=False)
