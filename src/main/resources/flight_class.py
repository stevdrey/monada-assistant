"""A private Blender demonstration followed by a separate student-controlled scene."""
import math
import os
import sys
import time
from dataclasses import dataclass

import blf
import bpy
import gpu
from gpu_extras.batch import batch_for_shader
from mathutils import Vector


@dataclass(frozen=True)
class Part:
    name: str
    shape: str
    keys: tuple
    purpose: str


# Each key sequence targets one axis. Both modes share exactly the same recipe.
SPHERE = "UV Sphere"
CUBE = "Cube"
PARTS = (
    Part("Fuselaje", SPHERE, ("S X 0.55", "S Y 2.8", "S Z 0.55"),
         "El cuerpo parte de una esfera. La alargamos en Y y estrechamos X y Z."),
    Part("Cabina", SPHERE, ("S X 0.44", "S Y 0.9", "S Z 0.42", "G Z 0.42", "G Y -0.5"),
         "Otra esfera forma la cabina. G la mueve hacia arriba y hacia el frente."),
    Part("Alas", CUBE, ("S X 4", "S Y 0.64", "S Z 0.1", "G Y -0.5", "G Z -0.12"),
         "Un cubo muy ancho y delgado forma las dos alas de una sola pieza."),
    Part("Estabilizador", CUBE, ("S X 1.55", "S Y 0.33", "S Z 0.07", "G Y 2.15"),
         "Esta ala pequeña al final de la cola ayuda a estabilizar el avión."),
    Part("Timón", CUBE, ("S X 0.08", "S Y 0.36", "S Z 0.56", "G Y 2.15", "G Z 0.49"),
         "El timón es una aleta vertical. Usamos poco ancho en X y más altura en Z."),
    Part("Hélice", SPHERE, ("S X 0.13", "S Y 0.08", "S Z 1.24", "G Y -2.78", "R Y -35"),
         "Una esfera plana y alargada forma las palas. R gira la hélice en grados."),
    Part("Buje", SPHERE, ("S X 0.21", "S Y 0.25", "S Z 0.21", "G Y -2.82"),
         "Una esfera pequeña une la hélice con la nariz. Ya tenemos un avión sin texturas."),
)


def signal(text):
    print("MONADA_CLASS " + text, flush=True)


def target(command):
    op, axis, number = command.split()
    return {"G": "location", "S": "scale", "R": "rotation_euler"}[op], "XYZ".index(axis), float(number)


def values(part):
    result = {"location": [0.0]*3, "rotation_euler": [0.0]*3, "scale": [1.0]*3}
    for key in part.keys:
        prop, axis, value = target(key)
        result[prop][axis] = math.radians(value) if prop == "rotation_euler" else value
    return result


def same_shape(obj, part):
    if not obj or obj.type != "MESH":
        return False
    mesh = obj.data
    return (len(mesh.vertices), len(mesh.polygons)) == ((8, 6) if part.shape == CUBE else (482, 512))


def remaining(obj, part):
    expected = values(part)
    for key in part.keys:
        prop, axis, _ = target(key)
        actual = getattr(obj, prop)[axis]
        if abs(actual - expected[prop][axis]) > .005:
            if abs(actual - (1 if prop == "scale" else 0)) > .005:
                return {"location": "Alt G", "rotation_euler": "Alt R", "scale": "Alt S"}[prop] + "   ·   Reiniciá y repetí este ajuste"
            return key + "   ↵"
    for prop, vector in expected.items():
        if (Vector(getattr(obj, prop)) - Vector(vector)).length > .01:
            return {"location": "Alt G", "rotation_euler": "Alt R", "scale": "Alt S"}[prop] + "   ·   Corregí este eje"
    return ""


def reference():
    for part in PARTS:
        if part.shape == CUBE:
            bpy.ops.mesh.primitive_cube_add()
        else:
            bpy.ops.mesh.primitive_uv_sphere_add()
        obj = bpy.context.object
        obj.name = part.name
        for prop, value in values(part).items():
            setattr(obj, prop, value)
    bpy.ops.object.select_all(action="DESELECT")


def polygon(points, color):
    shader = gpu.shader.from_builtin("UNIFORM_COLOR")
    shader.bind()
    shader.uniform_float("color", color)
    batch_for_shader(shader, "TRIS", {"pos": points}).draw(shader)


def label(x, y, text, size, color):
    blf.size(0, size)
    blf.color(0, *color, 1)
    blf.position(0, x, y, 0)
    blf.draw(0, text)


class Classroom:
    def __init__(self, demo):
        self.demo = demo
        self.win = bpy.context.window
        self.original = self.win.scene
        self.area = next(a for a in self.win.screen.areas if a.type == "VIEW_3D")
        self.view = next(r for r in self.area.regions if r.type == "WINDOW")
        self.header = next(r for r in self.area.regions if r.type == "HEADER")
        self.student = None
        self.index = 0
        self.pointer = None
        self.paused = False
        self.buffer = b""
        self.cue = "Preparando la vista 3D"
        self.detail = ""
        self.last_voice = ""
        self.used = set()
        self.due = 0
        self.events = self.demonstrate() if demo else None
        self.done = False
        self.original.name = "Monada · Demostración" if demo else "Monada · Referencia"
        for obj in list(self.original.objects):
            bpy.data.objects.remove(obj, do_unlink=True)
        if not demo:
            reference()
        self.frame()
        self.handler = bpy.types.SpaceView3D.draw_handler_add(self.draw, (), "WINDOW", "POST_PIXEL")

    def frame(self):
        space = self.area.spaces.active
        space.overlay.show_floor = False
        space.overlay.show_cursor = False
        space.overlay.show_axis_x = space.overlay.show_axis_y = False
        space.shading.show_cavity = True
        region = space.region_3d
        region.view_perspective = "ORTHO"
        region.view_location = (0,0,-.35)
        region.view_rotation = Vector((6,-9,6)).to_track_quat("Z","Y")
        region.view_distance = 9.5

    def draw(self):
        if bpy.context.window != self.win or bpy.context.area != self.area:
            return
        if not self.demo and self.win.scene not in (self.original, self.student):
            return
        mode = "OBSERVÁ" if self.demo else "TU TURNO"
        title = PARTS[self.index].name if self.index < len(PARTS) else "Avión listo"
        if self.paused:
            mode = "EN PAUSA"
        count = min(self.index+1,len(PARTS))
        width = min(bpy.context.region.width-36, 610)
        if width < 240:
            return
        gpu.state.blend_set("ALPHA")
        try:
            polygon([(18,28),(width,28),(width,139),(18,28),(width,139),(18,139)],(.015,.033,.067,.96))
            label(34,110,f"MONADA    /    {mode}    {count} de {len(PARTS)}     ·     {title}",15,(.44,.92,.82))
            label(34,77,self.cue,19,(1,.98,.94))
            label(34,48,self.detail,14,(.92,.76,.55))
            if self.pointer:
                x,y,click = self.pointer
                x -= self.view.x
                y = min(self.view.height - 3,y-self.view.y)
                color = (1,.52,.16,1) if click else (.36,1,.84,1)
                polygon([(x,y),(x+26,y-5),(x+6,y-26)],color)
                if click:
                    ring = [(x+math.cos(i*math.tau/32)*27,y+math.sin(i*math.tau/32)*27) for i in range(32)]
                    shader = gpu.shader.from_builtin("UNIFORM_COLOR")
                    shader.bind()
                    shader.uniform_float("color",color)
                    batch_for_shader(shader,"LINE_LOOP",{"pos":ring}).draw(shader)
        finally:
            gpu.state.blend_set("NONE")

    def say(self, text):
        self.last_voice = text
        signal("SAY " + text)

    def event(self, kind, x, y, text=""):
        for value in ("PRESS","RELEASE"):
            self.win.event_simulate(type=kind,value=value,x=int(x),y=int(y),**({"unicode":text} if text and value=="PRESS" else {}))

    def point(self, x, y, arrow_x, click=False):
        self.win.event_simulate(type="MOUSEMOVE",value="NOTHING",x=int(x),y=int(y))
        self.pointer = (arrow_x,y,False)
        yield .85
        if click:
            self.pointer = (arrow_x,y,True)
            self.event("LEFTMOUSE",x,y)
            yield .45

    def menu(self, part):
        unit = self.header.height / 26
        x = lambda offset: self.header.x + round(offset * unit)
        top = self.header.y + self.header.height // 2
        self.detail = "Cabecera superior   ·   Add  ›  Mesh  ›  " + part.shape
        self.cue = "1    Clic en Add"
        yield from self.point(x(268),top,x(268),True)
        self.cue = "2    Pasá por Mesh"
        yield from self.point(x(315),top-22*unit,x(426))
        yield from self.point(x(495),top-22*unit,x(602))
        self.cue = "3    Elegí " + part.shape
        y = top - (41 if part.shape == CUBE else 101)*unit
        yield from self.point(x(505),y,x(601),True)
        self.pointer = None

    def transform(self, key):
        x,y = self.view.x+self.view.width*.55, self.view.y+self.view.height*.48
        self.win.event_simulate(type="MOUSEMOVE",value="NOTHING",x=int(x),y=int(y))
        self.cue = key + "    ↵"
        self.detail = {"S":"Escalar","G":"Mover","R":"Girar"}[key[0]] + "    ·    eje " + key[2] + "    ·    Enter para confirmar"
        yield .28
        digits = "ZERO ONE TWO THREE FOUR FIVE SIX SEVEN EIGHT NINE".split()
        for char in key.replace(" ", ""):
            kind = digits[int(char)] if char.isdigit() else {".":"PERIOD","-":"MINUS"}.get(char,char)
            self.event(kind,x,y,char if char.isdigit() else "")
            yield .12
        yield .38
        self.event("RET",x,y)
        yield .64

    def demonstrate(self):
        self.say("Primero observá sin tocar Blender. Voy a mostrarte cómo crear un avión. El puntero indica dónde hacer clic. Después te toca a vos.")
        self.cue = "Primero observá cómo se hace"
        self.detail = "Puntero verde   ·   clic naranja   ·   podés pausar en Monada"
        yield 7
        for self.index, part in enumerate(PARTS):
            self.say(f"Paso {self.index+1}, {part.name}. Arriba, Add, Mesh, {part.shape}. "
                     f"{part.purpose} Atajos en orden: {', '.join(part.keys)}. Enter tras cada uno.")
            yield 1
            before = len(self.original.objects)
            yield from self.menu(part)
            obj = bpy.context.object
            if len(self.original.objects) != before+1 or not same_shape(obj,part):
                raise RuntimeError("Unexpected primitive")
            for key in part.keys:
                yield from self.transform(key)
                prop, axis, _ = target(key)
                if abs(getattr(obj,prop)[axis]-values(part)[prop][axis]) > .005:
                    raise RuntimeError("Transform not confirmed: " + key + " " + str(getattr(obj,prop)[axis]))
            if remaining(obj,part):
                raise RuntimeError("Unexpected geometry")
            obj.name = part.name
            self.cue = part.name + "   ✓"
            self.detail = "    ·    ".join(part.keys)
            yield 2
        self.cue = "Demostración lista"
        self.detail = "Ahora vas a crear tu propia escena."
        yield 4
        signal("PRACTICE")

    def practice(self):
        if self.done:
            return
        current = self.win.scene
        if self.student is None:
            if current == self.original:
                self.cue = "Nueva escena   ›   New"
                self.detail = "Arriba a la derecha  ·  icono de dos hojas junto al nombre de la escena"
                if not self.last_voice:
                    self.say("Tu turno. Conservá este avión como referencia. Arriba a la derecha, junto al nombre de la escena, pulsá el icono de dos hojas y elegí New para una escena vacía. No uses File New.")
                return
            if len(current.objects):
                if self.last_voice != "Elegí New para una escena vacía, sin copiar objetos.":
                    self.say("Elegí New para una escena vacía, sin copiar objetos.")
                return
            self.student = current
            self.last_voice = ""
        if current != self.student or bpy.context.mode != "OBJECT":
            return
        if any(op.bl_idname.startswith("TRANSFORM_OT_") for op in self.win.modal_operators):
            return
        part = PARTS[self.index]
        self.detail = "Shift A   ›   Mesh   ›   " + part.shape + "    ·    Enter después de cada atajo"
        if not self.last_voice:
            self.say(f"Ahora hacé vos {part.name}. Shift A, Mesh, {part.shape}. {part.purpose} "
                     f"Usá {', '.join(part.keys)}, con Enter después de cada atajo. Esperá a que se complete.")
        obj = bpy.context.view_layer.objects.active
        if not same_shape(obj,part) or obj.as_pointer() in self.used:
            self.cue = "Add  ›  Mesh  ›  " + part.shape
            return
        missing = remaining(obj,part)
        if missing:
            self.cue = missing
            return
        self.used.add(obj.as_pointer())
        self.index += 1
        self.last_voice = ""
        if self.index == len(PARTS):
            self.done = True
            self.cue = "¡Lo lograste!   File  ›  Save As"
            self.detail = "Ctrl Shift S    ·    Guardá tu propio archivo"
            self.say("Completaste las siete piezas. Usá File, Save As para guardar tu trabajo.")

    def tick(self):
        try:
            try:
                data = os.read(0,256)
                if not data:
                    return self.finish()
                self.buffer += data
            except BlockingIOError:
                pass
            while b"\n" in self.buffer:
                command, self.buffer = self.buffer.split(b"\n",1)
                if command == b"PAUSE":
                    self.paused = True
                elif command == b"RESUME":
                    self.paused = False
                elif command == b"REPEAT" and self.last_voice:
                    self.say(self.last_voice)
            if self.paused:
                self.area.tag_redraw()
                return .2
            if self.demo:
                if time.monotonic() >= self.due:
                    delay = next(self.events,None)
                    if delay is None:
                        return self.finish()
                    self.due = time.monotonic()+delay
            else:
                self.practice()
            self.area.tag_redraw()
            return .04 if self.demo else .2
        except Exception:
            import traceback
            traceback.print_exc()
            signal("ERROR")
            return self.finish()

    def finish(self):
        bpy.types.SpaceView3D.draw_handler_remove(self.handler,"WINDOW")
        if self.demo:
            # This process has simulated input only and cannot contain the student's work.
            os._exit(0)
        return None


if __name__ == "__main__" and not bpy.data.filepath and sys.argv[-1] in ("--monada-watch","--monada-practice"):
    bpy.context.preferences.use_preferences_save = False
    bpy.context.preferences.view.show_splash = False
    bpy.context.preferences.view.language = "en_US"
    os.set_blocking(0,False)
    classroom = Classroom(sys.argv[-1] == "--monada-watch")
    bpy.app.timers.register(classroom.tick,first_interval=.85)
