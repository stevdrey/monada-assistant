"""One XDG portal window. Only locally cleared PNGs may leave this process."""
import ctypes as c
import ctypes.util
import io
import os
import re
import resource
import struct
import sys
import time
import unicodedata

from PIL import Image, ImageOps

# Negative codes carry a reason only. Never write recognized text to either stream.
PRIVATE, UNCERTAIN, UNAVAILABLE, CLOSED = -1, -2, -3, -4
MAX_BYTES = 5_000_000


def sensitive(text):
    folded = unicodedata.normalize("NFKD", text.casefold())
    plain = "".join(ch for ch in folded if not unicodedata.combining(ch))
    compact = re.sub("[^a-z0-9]", "", plain)
    if re.search(r"c[o0]ntra[s5][e3]|pa[s5][s5]w[o0]|passcode|passphrase|passkey|clave|acceso|"
                 r"recuperaci[o0]|[i1l]n[i1l]c[i1l]ar?s[e3][s5][i1l]|ingresar?alacuenta|acceder|"
                 r"identificate|correoelectronico|enter(your)?email|username|nombredeusuario|"
                 r"autentic|authenticat|verificaci|verificati|iniciodesesi|"
                 r"sign[i1l]n|signup|l[o0]gin|logon|unlock|desbloque|resetcode|"
                 r"secret|ap[i1l]key|accesskey|privatekey|llaveprivada|"
                 r"recovery(code|phrase|key)|seedphrase|bearer|authorization|token|"
                 r"onetime|twofactor|2fa|codigo(de)?seguridad|securitycode|creditcard|tarjeta|"
                 r"bankaccount|cuentabancaria|datosbancarios|socialsecurity|"
                 r"sk(proj|live|admin|svcacct)|githubpat", compact):
        return True
    return bool(re.search(r"\b(pin|otp|totp|mfa|cvv|cvc|iban|ssh|sudo|oauth|passwords?|"
                          r"credential\w*|credencial\w*|cookies?|captcha|pass)\b|\.env\b|"
                          r"(?:\d[ -]?){6,}|[•●*]{3,}|(?:sk|gh[pousr])[-_]\w{6,}|"
                          r"[\w.+-]{1,64}@[\w.-]+\.\w{2,}|[a-z0-9_+/=-]{24,}", plain))


def decision(text, confidence):
    if sensitive(text):
        return PRIVATE
    if confidence < 55 or len(re.sub(r"\W", "", text)) < 4:
        return UNCERTAIN
    return 0


class LocalOcr:
    def __init__(self):
        name = c.util.find_library("tesseract")
        if not name:
            raise RuntimeError()
        lib = self.lib = c.CDLL(name)
        ptr, num = c.c_void_p, c.c_int
        for suffix, result, args in (
            ("BaseAPICreate", ptr, []),
            ("BaseAPIInit3", num, [ptr, c.c_char_p, c.c_char_p]),
            ("BaseAPISetPageSegMode", None, [ptr, num]),
            ("BaseAPISetImage", None, [ptr, ptr, num, num, num, num]),
            ("BaseAPISetSourceResolution", None, [ptr, num]),
            ("BaseAPIGetUTF8Text", ptr, [ptr]),
            ("BaseAPIMeanTextConf", num, [ptr]),
            ("DeleteText", None, [ptr]),
            ("BaseAPIClear", None, [ptr]),
            ("BaseAPIDelete", None, [ptr]),
        ):
            fn = getattr(lib, "Tess" + suffix)
            fn.restype, fn.argtypes = result, args
        self.api = lib.TessBaseAPICreate()
        directory = "/usr/share/tesseract/tessdata"
        languages = b"eng+spa" if os.path.isfile(directory + "/spa.traineddata") else b"eng"
        if not self.api or lib.TessBaseAPIInit3(self.api, directory.encode(), languages):
            raise RuntimeError()

    def read(self, image, mode):
        pixels = image.tobytes()
        lib, api = self.lib, self.api
        lib.TessBaseAPISetPageSegMode(api, mode)
        lib.TessBaseAPISetImage(api, pixels, image.width, image.height, 1, image.width)
        lib.TessBaseAPISetSourceResolution(api, 96)
        result = lib.TessBaseAPIGetUTF8Text(api)
        try:
            if not result:
                return "", 0
            return c.string_at(result).decode("utf-8"), lib.TessBaseAPIMeanTextConf(api)
        finally:
            if result:
                lib.TessDeleteText(result)
            lib.TessBaseAPIClear(api)

    def check(self, image):
        gray = image.convert("L")
        # Sparse UI labels first. A second layout can recover words missed in a form.
        verdict = decision(*self.read(gray, 11))
        if verdict:
            return verdict
        block, _ = self.read(ImageOps.autocontrast(gray), 6)
        return PRIVATE if sensitive(block) else 0

    def close(self):
        self.lib.TessBaseAPIDelete(self.api)


def inspect_image(image, ocr):
    # Analyze the very same pixels that we encode, with no second capture or lossy transform.
    image.thumbnail((1600, 1000))
    verdict = ocr.check(image)
    if verdict:
        return verdict, None
    with io.BytesIO() as buffer:
        image.save(buffer, "PNG", compress_level=2)
        if buffer.tell() > MAX_BYTES:
            return UNCERTAIN, None
        return 0, buffer.getvalue()


def send(code, png=None):
    stream = sys.stdout.buffer
    stream.write(struct.pack(">i", len(png) if png else code))
    if png:
        stream.write(png)
    stream.flush()


def capture_pipeline(source):
    # Rate-limit on the consumer side. A dropping videorate can discard the final
    # update of a burst before it reaches the one-slot sink.
    return (f"{source} ! queue leaky=downstream max-size-buffers=1 ! "
            "videoconvert ! video/x-raw,format=RGB ! "
            "appsink name=frames max-buffers=1 drop=true sync=false")


class WindowGuard:
    def __init__(self):
        self.session = self.pipeline = self.sink = None
        self.listener = None
        self.loop = GLib.MainLoop()
        self.reason = None
        self.last = time.monotonic()
        self.ocr = LocalOcr()

    def stop(self, code):
        if self.reason is None:
            self.reason = code
            self.loop.quit()
        return False

    def focus(self, event, *unused):
        try:
            if not event.detail1 and event.type != "window:activate":
                return
            source = event.source
            # Never request the value of an input field.
            role = source.get_role()
            if role == Atspi.Role.PASSWORD_TEXT:
                self.stop(PRIVATE)
            elif event.type == "window:activate" or role in (
                    Atspi.Role.ENTRY, Atspi.Role.TEXT, Atspi.Role.DIALOG, Atspi.Role.ALERT,
                    Atspi.Role.LABEL):
                if sensitive(source.get_name() or ""):
                    self.stop(PRIVATE)
        except Exception:
            self.stop(UNCERTAIN)

    def created(self, portal, result, *unused):
        try:
            self.session = portal.create_screencast_session_finish(result)
            self.session.connect("closed", lambda *_: self.stop(CLOSED))
            self.session.start(None, None, self.started, None)
        except Exception:
            self.stop(CLOSED)

    def started(self, session, result, *unused):
        try:
            if not session.start_finish(result):
                return self.stop(CLOSED)
            streams = session.get_streams().unpack()
            if len(streams) != 1 or streams[0][1].get("source_type") != int(Xdp.OutputType.WINDOW):
                return self.stop(UNCERTAIN)
            # The portal destroys its temporary controls when selection finishes.
            # Start observing the desktop only after the grant, before opening the stream.
            self.listener = Atspi.EventListener.new(self.focus, None)
            for event in ("object:state-changed:focused", "object:state-changed:showing", "window:activate"):
                if not self.listener.register(event):
                    return self.stop(UNAVAILABLE)
            node = int(streams[0][0])
            fd = session.open_pipewire_remote()
            if node <= 0 or fd < 0:
                return self.stop(UNAVAILABLE)
            serial = int(streams[0][1].get("pipewire-serial", 0))
            target = f"target-object={serial}" if serial > 0 else f"path={node}"
            self.pipeline = Gst.parse_launch(capture_pipeline(f"pipewiresrc fd={fd} {target} keepalive-time=1000"))
            self.sink = self.pipeline.get_by_name("frames")
            if self.pipeline.set_state(Gst.State.PLAYING) == Gst.StateChangeReturn.FAILURE:
                return self.stop(UNAVAILABLE)
            self.last = time.monotonic()
            GLib.timeout_add(250, self.sample)
        except Exception:
            self.stop(UNAVAILABLE)

    def sample(self):
        if self.reason is not None:
            return False
        try:
            if self.pipeline.get_bus().pop_filtered(Gst.MessageType.ERROR | Gst.MessageType.EOS):
                return self.stop(CLOSED)
            sample = self.sink.emit("try-pull-sample", 0)
            if not sample:
                if time.monotonic() - self.last > 3:
                    return self.stop(UNCERTAIN)
                return True
            self.last = time.monotonic()
            info = GstVideo.VideoInfo.new_from_caps(sample.get_caps())
            if not (0 < info.width * info.height <= 16_000_000):
                return self.stop(UNCERTAIN)
            buf = sample.get_buffer()
            meta = GstVideo.buffer_get_video_meta(buf)
            layout = meta if meta is not None else info
            stride = layout.stride[0]
            offset = layout.offset[0]
            size = stride * info.height
            if not (info.width * 3 <= stride <= info.width * 3 + 4096 and offset + size <= buf.get_size()):
                return self.stop(UNCERTAIN)
            data = buf.extract_dup(offset, size)
            image = Image.frombytes("RGB", (info.width, info.height), data, "raw", "RGB", stride)
            code, png = inspect_image(image, self.ocr)
            if code or time.monotonic() - self.last > 3:
                return self.stop(code or UNCERTAIN)
            # Give queued focus and portal events priority before releasing this exact frame.
            GLib.idle_add(self.release, png)
            return False
        except Exception:
            return self.stop(UNAVAILABLE)

    def release(self, png):
        if self.reason is None:
            try:
                send(0, png)
                GLib.timeout_add(350, self.sample)
            except OSError:
                return self.stop(CLOSED)
        return False

    def run(self):
        if Atspi.init() not in (0, 1):
            return UNAVAILABLE
        GLib.io_add_watch(0, GLib.PRIORITY_HIGH, GLib.IO_HUP | GLib.IO_ERR,
                          lambda *_: self.stop(CLOSED))
        self.portal = Xdp.Portal.new()
        self.portal.create_screencast_session(
            Xdp.OutputType.WINDOW, Xdp.ScreencastFlags.NONE, Xdp.CursorMode.HIDDEN,
            Xdp.PersistMode.NONE, None, None, self.created, None)
        try:
            self.loop.run()
            # Tell Java to revoke transmission before waiting for native teardown.
            send(self.reason or UNAVAILABLE)
        finally:
            if self.pipeline:
                self.pipeline.set_state(Gst.State.NULL)
            if self.session:
                self.session.close()
            self.ocr.close()


def blender_frame(stream, bottom):
    # Blender supplies a single PNG of its own window, never a desktop or portal stream.
    with Image.open(stream, formats=("PNG",)) as image:
        if not (0 < image.width * image.height <= 16_000_000 and 0 <= bottom < image.height - 25):
            return UNCERTAIN, None
        # Exclude window decorations, timeline and status bar. Enlarge small UI labels
        # before OCR. The preview and submission use exactly the inspected pixels.
        view = image.crop((0, 25, image.width, image.height - bottom)).convert("RGB")
        if view.width >= 900 and view.height >= 500:
            view = ImageOps.contain(view, (1600, 1000), method=Image.Resampling.LANCZOS)
        ocr = LocalOcr()
        try:
            return inspect_image(view, ocr)
        finally:
            ocr.close()


if __name__ == "__main__":
    resource.setrlimit(resource.RLIMIT_CORE, (0, 0))
    try:
        if sys.argv[1:2] == ["--blender"]:
            send(*blender_frame(sys.stdin.buffer, int(sys.argv[2])))
            sys.exit(0)
        import gi
        for name, version in (("Xdp","1.0"), ("Gst","1.0"), ("GstVideo","1.0"), ("Atspi","2.0")):
            gi.require_version(name, version)
        from gi.repository import Atspi, GLib, Gst, GstVideo, Xdp
        Gst.init(None)
        error = WindowGuard().run()
        if error:
            send(error)
    except Exception:
        send(UNAVAILABLE)
