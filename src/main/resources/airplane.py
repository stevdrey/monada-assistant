"""Interactive, untextured trainer in a dedicated factory-startup Blender process."""
import math
import os
import sys

import blf
import bpy
from mathutils import Vector

# The title, menu hint and narration are local constants. Never forward scene data.
STEPS = [
    ("Fuselaje", "Add  ›  Mesh  ›  Cylinder", "R X 90    ·    S Y",
     "El fuselaje es el cuerpo del avión. En la cabecera de la vista 3D, entre Select y Object, buscá Add, Mesh, Cylinder. "
     "Shift A también abre Add. Girá 90 grados en X y alargá en Y. El ejemplo se estrecha hacia la cola."),
    ("Cabina", "Add  ›  Mesh  ›  UV Sphere", "S Y    ·    S Z    ·    G Z",
     "En la vista 3D, Shift A abre Add. En Mesh elegí UV Sphere. "
     "Estirala en Y, achatala en Z y subila con G Z sobre el fuselaje."),
    ("Alas", "Add  ›  Mesh  ›  Cube", "S X    ·    S Z    ·    Tab",
     "Buscá Cube en Add, Mesh. Estirá el cubo en X y aplanalo en Z. "
     "Con Tab entrás en Edit Mode para estrechar las puntas. La vista superior se activa con el 7 numérico."),
    ("Cola", "Add  ›  Mesh  ›  Cube", "Shift D    ·    G Y    ·    R Y 90",
     "La cola combina un estabilizador horizontal y una aleta vertical. Con Shift D duplicás una pieza, "
     "con G Y la llevás atrás y con R Y 90 la girás. Usá S para reducirla."),
    ("Tren de aterrizaje", "Add  ›  Mesh  ›  Cylinder", "R Y 90    ·    Shift D    ·    G X",
     "En Add, Mesh, elegí Cylinder. Para cada rueda girá el eje con R Y 90. "
     "Duplicá con Shift D y separá las ruedas con G X. Las barras unen los ejes al fuselaje."),
    ("Hélice", "Add  ›  Mesh  ›  UV Sphere", "S Z    ·    R Y    ·    Ctrl Shift S",
     "En Add, Mesh, elegí UV Sphere. Una esfera alargada y aplanada forma cada pala. "
     "Duplicá la pala y girala alrededor del eje Y del motor. El avión está completo. "
     "En File, arriba a la izquierda, usá Save As para guardar tu copia.")
]


def cylinder(name, location, radius, depth, axis="Z", bevel=0):
    rot = {"X": (0, math.pi / 2, 0), "Y": (math.pi / 2, 0, 0), "Z": (0, 0, 0)}
    bpy.ops.mesh.primitive_cylinder_add(vertices=24, radius=radius, depth=depth,
                                        location=location, rotation=rot[axis])
    return piece(name, bevel)


def piece(name, bevel=0):
    obj = bpy.context.object
    obj.name = name
    if bevel:
        mod = obj.modifiers.new("Rounded edges", "BEVEL")
        mod.width, mod.segments = bevel, 3
    return obj


def oval(name, location, scale, tilt=0):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=24, ring_count=12, location=location)
    obj = piece(name)
    obj.scale = scale
    obj.rotation_euler.y = tilt
    return obj


def loft(name, sections, bevel=0):
    n = len(sections[0])
    verts = [v for section in sections for v in section]
    faces = [tuple(range(n)), tuple(range(len(verts) - 1, len(verts) - n - 1, -1))]
    for k in range(len(sections) - 1):
        for i in range(n):
            a, b = k * n + i, k * n + (i + 1) % n
            faces.append((a, b, b + n, a + n))
    mesh = bpy.data.meshes.new(name)
    # Wind both end caps against the side quads, then orient the closed volume outward.
    faces[:2] = [tuple(reversed(f)) for f in faces[:2]]
    mesh.from_pydata(verts, [], faces)
    mesh.update()
    import bmesh
    bm = bmesh.new()
    bm.from_mesh(mesh)
    if bm.calc_volume(signed=True) < 0:
        bm.faces.ensure_lookup_table()
        bmesh.ops.reverse_faces(bm, faces=list(bm.faces))
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(obj)
    bpy.context.view_layer.objects.active = obj
    obj.select_set(True)
    # Keep the origin on the part so that S and R work around its own center.
    center = sum((v.co for v in mesh.vertices), Vector()) / len(verts)
    for v in mesh.vertices:
        v.co -= center
    obj.location = center
    return piece(name, bevel)


def body():
    sections = []
    for y, radius, z in [(-2.32,.49,0), (-2.05,.57,0), (-1.1,.61,0), (0,.55,.02),
                          (1.55,.34,.11), (2.95,.16,.24), (3.32,.07,.27)]:
        sections.append([(radius*math.cos(t*math.tau/16), y, z + radius*math.sin(t*math.tau/16))
                         for t in range(16)])
    return [loft("01 · Fuselaje", sections, .035), cylinder("01 · Motor", (0,-2.32,0), .52,.32,"Y",.06)]


def canopy():
    return [oval("02 · Cabina", (0,-.38,.43), (.45,1.03,.48)),
            oval("02 · Marco", (0,-.38,.438), (.465,.052,.49))]


def foil(name, span, y, chord, z, height, sweep, rise):
    rings = []
    for factor, width in [(-1,.49),(-.93,.72),(0,1),(.93,.72),(1,.49)]:
        x = span*factor
        cy = y + sweep*abs(factor)
        cz = z + rise*abs(factor)
        rings.append([(x,cy+dy*width*chord,cz+dz*width*height)
                      for dy,dz in [(-.5,-.5),(.5,-.5),(.5,.5),(-.5,.5)]])
    return loft(name, rings, .045)


def wings():
    return [foil("03 · Alas",4.35,-.66,1.65,-.24,.23,.38,.32)]


def tail():
    fin = [[(x,y,z) for y,z in [(2.05,.25),(3.28,.25),(3.14,1.34),(2.84,1.34)]]
           for x in (-.065,.065)]
    return [foil("04 · Estabilizador",1.67,2.6,.93,.27,.14,.23,.06),loft("04 · Timón",fin,.04)]


def strut(name, a, b):
    delta = Vector(b) - Vector(a)
    rod = cylinder(name,(Vector(a)+Vector(b))/2,.055,delta.length)
    rod.rotation_euler = delta.to_track_quat("Z","Y").to_euler()
    return rod


def wheels():
    parts = []
    for side in (-1,1):
        center = (side*.89,-1.22,-1.09)
        parts.extend([strut("05 · Soporte",(side*.26,-.86,-.29),center),
                      cylinder("05 · Rueda",center,.31,.2,"X",.06),
                      cylinder("05 · Eje",center,.13,.24,"X",.025)])
    return parts + [strut("05 · Patín",(0,2.56,.18),(0,2.8,-.28)),
                    cylinder("05 · Rueda de cola",(0,2.8,-.28),.15,.14,"X",.028)]


def propeller():
    angle = math.radians(-43)
    parts = [cylinder("06 · Buje",(0,-2.56,0),.235,.2,"Y",.04),
             oval("06 · Cono",(0,-2.69,0),(.22,.29,.22))]
    for sign in (-1,1):
        center = (sign*.72*math.sin(angle),-2.58,sign*.72*math.cos(angle))
        parts.append(oval("06 · Pala",center,(.155,.065,.63),angle))
    return parts


BUILDERS = [body, canopy, wings, tail, wheels, propeller]
VIEWS = [(5,-7,3), (6,-4,3), (3,-4,9), (5,7,3), (5,-7,-3), (6,-9,4)]
step = -1
parts = []
scene = None
handler = None


def initialize():
    global scene
    scene = bpy.context.scene
    scene.name = "Monada · Avión"
    # Only called at startup in our own factory window, never on a loaded project.
    for obj in list(scene.objects):
        bpy.data.objects.remove(obj, do_unlink=True)
    bpy.context.preferences.use_preferences_save = False
    bpy.context.preferences.view.show_splash = False
    bpy.context.preferences.view.language = "en_US"
    scene.cursor.location = (0,0,0)


def show_step(advance):
    global step, parts
    if bpy.context.scene != scene or bpy.context.mode != "OBJECT":
        return "Volvé a la escena de práctica y a Object Mode antes de continuar."
    if not any(area.type == "VIEW_3D" for area in bpy.context.screen.areas):
        return "Volvé al espacio Layout para ver el modelo antes de continuar."
    if advance and step < len(STEPS)-1:
        parts = BUILDERS[step+1]()
        step += 1
    for obj in list(bpy.context.selected_objects):
        obj.select_set(False)
    for obj in parts:
        obj.select_set(True)
    bpy.context.view_layer.objects.active = parts[0]
    bpy.context.view_layer.update()
    for area in bpy.context.screen.areas:
        if area.type != "VIEW_3D":
            continue
        space = area.spaces.active
        space.show_region_toolbar = True
        space.overlay.show_floor = False
        space.overlay.show_axis_x = space.overlay.show_axis_y = False
        space.overlay.show_cursor = False
        space.overlay.show_outline_selected = True
        space.shading.type = "SOLID"
        space.shading.show_cavity = True
        space.shading.color_type = "SINGLE"
        space.shading.single_color = (.72,.76,.82)
        region = space.region_3d
        region.view_perspective = "ORTHO"
        region.view_location = (0,.28,0)
        region.view_rotation = Vector(VIEWS[step]).to_track_quat("Z","Y")
        region.view_distance = (6.6,6.4,9.6,10,9.6,9.6)[step]
        area.tag_redraw()
    name, _, _, explanation = STEPS[step]
    return f"Blender · {step+1}/{len(STEPS)} · {name}. {explanation}"


def overlay():
    if step < 0 or bpy.context.scene != scene:
        return
    name, path, keys, _ = STEPS[step]
    x = 26
    y = 96
    blf.shadow(0, 5, 0, 0, 0, 1)
    blf.enable(0, blf.SHADOW)
    for text, size, color in [
        (f"MONADA    {step+1} / {len(STEPS)}     {name}",20,(1,.66,.35)),
        (path,16,(1,1,1)), (keys,15,(.55,.94,.88))]:
        blf.size(0,size)
        blf.color(0,*color,1)
        blf.position(0,x,y,0)
        blf.draw(0,text)
        y -= 27
    blf.disable(0, blf.SHADOW)


def listen():
    global handler
    try:
        raw = os.read(0, 64)
    except BlockingIOError:
        return .1
    if not raw or bpy.context.scene != scene:
        if handler:
            bpy.types.SpaceView3D.draw_handler_remove(handler, "WINDOW")
        return None
    verb = raw.strip()
    if verb not in (b"START", b"NEXT", b"REPEAT"):
        return None
    try:
        result = show_step(step < 0 or verb == b"NEXT")
    except Exception:
        print("MONADA_LESSON Error en la práctica. Cerrá esta ventana y reiniciá el tutorial.",flush=True)
        return None
    print("MONADA_LESSON " + result, flush=True)
    return .1


if __name__ == "__main__" and sys.argv[-1:] == ["--monada-airplane"] and not bpy.data.filepath:
    initialize()
    if not bpy.app.background:
        os.set_blocking(0,False)
        handler = bpy.types.SpaceView3D.draw_handler_add(overlay, (), "WINDOW", "POST_PIXEL")
        bpy.app.timers.register(listen, first_interval=.25)
