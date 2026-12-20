"""Exercise the student phase in a disposable Blender background process."""
import runpy
from unittest.mock import patch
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
assert room.guided() and room.adding
assert room.keys == ("Shift", "+", "A")
room.set_level("INTERMEDIATE")
room.practice()
assert not room.guided() and room.keys
room.set_level("EXPERT")
with patch.dict(room.practice.__globals__, signal=lambda _: 1/0):
    room.practice()
    assert not room.guided()
room.set_level("BEGINNER")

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
        assert room.keys == (*key.split(), "Enter")
        assert "Enter" in room.last_voice
        prop, axis, _ = lesson["target"](key)
        getattr(obj, prop)[axis] = lesson["values"](part)[prop][axis]
        room.practice()
    assert room.index == i + 1
    assert len(room.student.objects) == i + 1
    assert len(room.original.objects) == 7

assert room.done and "Save As" in room.cue
student = room.student
bpy.ops.scene.new(type="NEW")
room.practice()
assert room.solo and not room.guided() and not room.last_voice
assert len(bpy.context.scene.objects) == 0 and len(student.objects) == 7
room.set_level("BEGINNER")
room.practice()
assert room.guided() and room.index == 0 and room.student != student
room.finish()
print("Flight class practice verified")
