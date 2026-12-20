"""Exercise the student phase in a disposable Blender background process."""
import runpy
import bpy

assert bpy.app.background and not bpy.data.filepath
lesson = runpy.run_path("src/main/resources/flight_class.py")
parts = lesson["PARTS"]
assert len(parts) == 7
room = lesson["Classroom"](False)
room.practice()
assert len(room.original.objects) == 7
assert room.student is None
assert "New" in room.last_voice
bpy.ops.scene.new(type="NEW")
room.practice()
assert room.student == bpy.context.scene
assert len(room.student.objects) == 0

for i, part in enumerate(parts):
    room.practice()
    assert room.index == i
    assert part.name in room.last_voice
    if part.shape == "Cube":
        bpy.ops.mesh.primitive_cube_add()
    else:
        bpy.ops.mesh.primitive_uv_sphere_add()
    obj = bpy.context.object
    room.practice()
    assert room.index == i
    assert part.keys[0] in room.cue
    assert tuple(obj.scale) == (1,1,1)
    for key in part.keys:
        prop, axis, _ = lesson["target"](key)
        getattr(obj, prop)[axis] = lesson["values"](part)[prop][axis]
        room.practice()
    assert room.index == i + 1
    assert len(room.student.objects) == i + 1
    assert len(room.original.objects) == 7

assert room.done and "Save As" in room.cue
room.finish()
print("Flight class practice verified")
