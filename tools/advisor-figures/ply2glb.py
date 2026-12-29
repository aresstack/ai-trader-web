import sys, bpy
src, dst = sys.argv[-2], sys.argv[-1]
bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.wm.ply_import(filepath=src)
ob = bpy.context.selected_objects[0]
mat = bpy.data.materials.new('Clay'); mat.use_nodes = True
b = mat.node_tree.nodes['Principled BSDF']; b.inputs['Base Color'].default_value = (0.30, 0.295, 0.285, 1); b.inputs['Roughness'].default_value = 0.75
ob.data.materials.append(mat)
for p in ob.data.polygons: p.use_smooth = True
bpy.ops.export_scene.gltf(filepath=dst, export_format='GLB')
