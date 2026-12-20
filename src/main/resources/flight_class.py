"""A private Blender demonstration followed by a separate student-controlled scene."""
import base64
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


MINT = (.39, .97, .79)
GOLD = (1, .71, .35)
INK = (.045, .10, .16)


def box(x, y, w, h, color):
    polygon([(x,y),(x+w,y),(x+w,y+h),(x,y),(x+w,y+h),(x,y+h)], (*color, 1))


def ring(x, y, rx, ry, color):
    # Draw a band of triangles instead of relying on platform-specific line widths.
    points = []
    for i in range(48):
        a, b = (math.tau*j/48 for j in (i, i+1))
        def point(angle, inset):
            return x+(rx-inset)*math.cos(angle), y+(ry-inset)*math.sin(angle)
        points.extend((point(a,0),point(a,2.5),point(b,0),point(b,0),point(a,2.5),point(b,2.5)))
    polygon(points, (*color, 1))


def keycaps(keys):
    x = 34
    for i, text in enumerate(keys):
        blf.size(0, 17)
        width = max(36, blf.dimensions(0, text)[0]+22)
        box(x, 69, width, 29, MINT if i == 0 else GOLD if text == "Enter" else (.87,.92,.99))
        label(x + 11, 77, text, 17, INK)
        x += width + 10


class Classroom:
    def __init__(self, demo):
        self.demo = demo
        self.win = bpy.context.window
        self.original = self.win.scene
        self.area = next(a for a in self.win.screen.areas if a.type == "VIEW_3D")
        self.view = next(r for r in self.area.regions if r.type == "WINDOW")
        self.header = next(r for r in self.area.regions if r.type == "HEADER")
        self.student = None
        self.level = "BEGINNER"
        self.solo = False
        self.keys = ()
        self.adding = False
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

        self.headers = []
        if not demo:
            for space in (bpy.types.SpaceView3D, bpy.types.SpaceOutliner):
                self.headers.append((space, space.draw_handler_add(self.header_hint, (), "HEADER", "POST_PIXEL")))

    def snapshot(self, nonce):
        # The operation targets the lesson window even when another window has focus.
        # memfd never creates a persistent image file or a path in a shared directory.
        try:
            if self.win not in list(bpy.context.window_manager.windows):
                raise RuntimeError()
            bottom = max((a.y + a.height for a in self.win.screen.areas
                          if a.type == "DOPESHEET_EDITOR" and a.ui_type == "TIMELINE"
                          and a.y < 80 and a.height < self.win.height*.25), default=0)
            with os.fdopen(os.memfd_create("monada.png"), "rb") as stream:
                with bpy.context.temp_override(window=self.win):
                    status = bpy.ops.screen.screenshot(filepath=f"/proc/self/fd/{stream.fileno()}")
                stream.seek(0)
                raw = stream.read(8_000_001)
                if "FINISHED" not in status or len(raw) > 8_000_000 or not raw.startswith(b"\x89PNG"):
                    raise RuntimeError()
            signal(f"FRAME {nonce} {bottom} " + base64.b64encode(raw).decode("ascii"))
        except Exception:
            signal(f"FRAME {nonce} ERROR")

    def guided(self):
        return not self.demo and not self.solo and self.level == "BEGINNER" and not self.paused

    def header_hint(self):
        c = bpy.context
        if c.window != self.win or not self.guided():
            return
        r = c.region
        u = r.height / 26
        if c.area.type == "OUTLINER" and self.student is None and self.win.scene == self.original:
            # The native scene control sits immediately above this header.
            x = self.win.width - r.x - 191*u
            if 0 < x < r.width:
                box(x-12,0,24,r.height,INK)
                label(x-8,4,"↑",21,GOLD)
        elif c.area == self.area and self.adding and r.width > 630*u:
            ring(268*u, r.height/2, 23*u, 12*u, MINT)

    def menu_hints(self):
        # Label the edges of the native popups without capturing mouse input.
        u = self.header.height/26
        top = self.header.y + self.header.height/2 - self.view.y
        if not self.adding or self.view.width < 770*u or top < self.view.height - self.header.height:
            return
        part = PARTS[self.index]
        y = top - 23*u
        box(120*u,y-13,121*u,26,INK)
        label(131*u,y-5,"2   Mesh    →",14,MINT)
        ring(241*u,y,7,7,MINT)
        y = top - (42 if part.shape == CUBE else 102)*u
        box(605*u,y-13,155*u,26,INK)
        ring(600*u,y,7,7,GOLD)
        label(614*u,y-5,"←   3   " + part.shape,14,GOLD)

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
        if self.solo or self.level == "EXPERT" or not self.demo and self.win.scene not in (self.original, self.student) and self.done:
            return
        mode = "OBSERVÁ" if self.demo else "TU TURNO" if self.level == "BEGINNER" else "ATAJOS"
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
            if self.guided():
                self.menu_hints()
            if self.keys and not self.paused:
                keycaps(self.keys)
            else:
                label(34,77,self.cue,19,(1,.98,.94))
            label(34,48,self.detail,14,(.92,.76,.55))
            if self.demo and self.pointer:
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
        if not self.solo and self.level != "EXPERT":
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

    def guide(self, cue, detail, voice, keys=()):
        self.cue, self.detail, self.keys = cue, detail, keys
        if self.level == "EXPERT":
            self.last_voice = voice
        elif voice and voice != self.last_voice:
            if self.level == "BEGINNER" or self.adding or self.student is None or self.done:
                self.say(voice)
            else:
                self.last_voice = voice

    def practice(self):
        current = self.win.scene
        self.adding = False
        if self.solo:
            return
        if self.done:
            if current != self.student and current != self.original and not current.objects:
                self.solo = True
                self.last_voice = ""
            return
        if self.student is None:
            if current == self.original:
                self.guide("Nueva escena   ›   New", "Seguí la flecha arriba a la derecha   ·   Conservá la referencia",
                           "Tu turno. Pulsá las dos hojas junto a Monada Referencia arriba a la derecha. Elegí New para una escena vacía. Evitá File New.")
                return
            if len(current.objects):
                self.guide("Se necesita una escena vacía", "Dos hojas   ›   New", "Elegí New para una escena vacía, sin copiar objetos.")
                return
            self.student = current
            self.last_voice = ""
        if current != self.student:
            self.guide("Volvé a la escena de práctica", "Selector de escenas   ·   arriba a la derecha",
                       "Elegí tu escena de práctica en el selector de escenas de arriba a la derecha.")
            return
        if bpy.context.mode != "OBJECT":
            self.guide("Volvé a Object Mode", "Selector de modo   ·   arriba a la izquierda",
                       "En la esquina superior izquierda de la vista tres D, elegí Object Mode para seguir.")
            return
        if any(op.bl_idname.startswith("TRANSFORM_OT_") for op in self.win.modal_operators):
            return
        part = PARTS[self.index]
        obj = bpy.context.view_layer.objects.active
        if not same_shape(obj,part) or obj.as_pointer() in self.used:
            self.adding = True
            route = "Add  ›  Mesh  ›  " + part.shape
            voice = (f"{part.name}. Hacé clic en Add, pasá por Mesh y elegí {part.shape}. {part.purpose}"
                     if self.level == "BEGINNER" else f"{part.name}. Shift A, Mesh, {part.shape}.")
            self.guide(route, "1   Add     ›     2   Mesh     ›     3   " + part.shape + "     ·     o usá el atajo en la vista 3D",
                       voice, ("Shift", "+", "A"))
            return
        missing = remaining(obj,part)
        if missing:
            key = missing.split("   ")[0]
            if key.startswith("Alt"):
                self.guide(missing, "Reiniciá la transformación y seguí los atajos de nuevo.",
                           f"{part.name}. El valor no coincide. Pulsá {key} y repetí los ajustes de ese tipo.",
                           ("Alt", "+", key[-1]))
                return
            verb, axis, number = key.split()
            action = {"S":"Escalar", "G":"Mover", "R":"Girar"}[verb]
            i = part.keys.index(key)+1
            self.guide(missing, f"{i}/{len(part.keys)}    {action} en {axis}    ·    Una tecla a la vez, confirmá con Enter",
                       f"{part.name}. {action} en {axis}. Pulsá {verb}, después {axis}, escribí {number} y presioná Enter.",
                       (verb,axis,number,"Enter"))
            return
        self.used.add(obj.as_pointer())
        self.index += 1
        self.last_voice = ""
        self.keys = ()
        if self.index == len(PARTS):
            self.done = True
            self.guide("¡Listo!   File  ›  Save As", "Tercer intento sin pistas    ·    dos hojas  ›  New",
                       "Completaste las siete piezas. Guardá con File, Save As. Para el tercer intento creá otra escena con las dos hojas y New. Ahora trabajás sin pistas.")

    def set_level(self, level):
        self.level = level
        self.last_voice = ""
        if self.solo and self.win.scene not in (self.student, self.original) and not self.win.scene.objects:
            self.student = self.win.scene
            self.used.clear()
            self.done = False
            self.index = 0
        self.solo = False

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
                if command.startswith(b"VIEW ") and len(command) == 41:
                    self.snapshot(command[5:].decode("ascii"))
                elif command in (b"BEGINNER", b"INTERMEDIATE", b"EXPERT"):
                    self.set_level(command.decode("ascii"))
                elif command == b"SOLO" and not self.demo:
                    self.solo = True
                    self.last_voice = ""
                elif command == b"PAUSE":
                    self.paused = True
                elif command == b"RESUME":
                    self.paused = False
                elif command == b"REPEAT" and self.last_voice:
                    signal("SAY " + self.last_voice)
            if not self.demo:
                area = max((a for a in self.win.screen.areas if a.type == "VIEW_3D"),
                           key=lambda a: a.width*a.height, default=None)
                if not area:
                    return .2
                self.area = area
                self.view = next(r for r in area.regions if r.type == "WINDOW")
                self.header = next(r for r in area.regions if r.type == "HEADER")
                for a in self.win.screen.areas:
                    if a.type == "OUTLINER":
                        a.tag_redraw()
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
        for space, handle in self.headers:
            space.draw_handler_remove(handle,"HEADER")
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
