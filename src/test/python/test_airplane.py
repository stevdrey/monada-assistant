"""Run in a disposable, background Blender using factory settings."""
from pathlib import Path
import runpy
import bmesh
import bpy

assert bpy.app.background and not bpy.data.filepath
lesson = runpy.run_path("src/main/resources/airplane.py")
lesson["initialize"]()
show = lesson["show_step"]
scene = bpy.context.scene


def verify():
    assert len(scene.objects) == 19
    for obj in scene.objects:
        assert obj.type == "MESH"
        assert not obj.data.materials
        mesh = bmesh.new()
        mesh.from_mesh(obj.data)
        assert all(edge.is_manifold for edge in mesh.edges)
        assert mesh.calc_volume(signed=True) > 0
        mesh.free()


for step, expected in enumerate([2,4,5,7,15,19], start=1):
    result = show(True)
    assert f"{step}/6" in result
    assert bpy.context.object.name.startswith(f"{step:02}")
    assert len(scene.objects) == expected
    assert show(False) == result
    assert len(scene.objects) == expected
    if step == 1:
        bpy.ops.object.mode_set(mode="EDIT")
        assert "Object Mode" in show(True)
        assert len(scene.objects) == expected
        bpy.ops.object.mode_set(mode="OBJECT")
assert show(True) == result
verify()
bpy.ops.wm.open_mainfile(filepath=str(Path("examples/Monada-Airplane.blend").resolve()),use_scripts=False)
scene = bpy.context.scene
verify()
assert not bpy.data.texts
print("Airplane lesson and reference file verified")
