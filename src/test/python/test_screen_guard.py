"""Synthetic inputs only. Never access the desktop bus, a real window or a microphone."""
import io
import runpy
import subprocess
import unittest
from types import SimpleNamespace
from unittest.mock import Mock, patch

import gi
from PIL import Image, ImageDraw, ImageFont

for name, version in (("Xdp","1.0"), ("Gst","1.0"), ("GstVideo","1.0"), ("Atspi","2.0")):
    gi.require_version(name, version)
from gi.repository import Atspi, GLib, Gst, GstVideo, Xdp

Gst.init(None)
mod = runpy.run_path("src/main/resources/screen_guard.py",
                     init_globals=dict(Atspi=Atspi, GLib=GLib, Gst=Gst, GstVideo=GstVideo, Xdp=Xdp))


class GuardTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        font = subprocess.check_output(["fc-match","-f","%{file}","sans"]).decode()
        cls.font = ImageFont.truetype(font, 30)
        cls.ocr = mod["LocalOcr"]()

    @classmethod
    def tearDownClass(cls):
        cls.ocr.close()

    def fixture(self, text, dark=False):
        image = Image.new("RGB", (780,160), "black" if dark else "white")
        ImageDraw.Draw(image).text((10,20), text, font=self.font, fill="white" if dark else "black")
        return image

    def test_blender_window_is_cropped_before_review_and_secrets_are_blocked(self):
        for text in ("Add Mesh UV Sphere", "Password", ""):
            source = io.BytesIO()
            image = self.fixture(text)
            image.save(source, "PNG")
            code, png = mod["blender_frame"](source, 24)
            if text.startswith("Add"):
                self.assertEqual(0, code)
                self.assertEqual(Image.open(io.BytesIO(png)).tobytes(), image.crop((0,25,780,136)).tobytes())
            else:
                self.assertLess(code, 0)
                self.assertIsNone(png)
            self.assertEqual((mod["UNCERTAIN"],None), mod["blender_frame"](source, 160))

    def test_rules(self):
        for text in ("Iniciar sesi6n", "Contrasefia", "API key", "Clave de acceso", "authenticator",
                     "Verify your verification code", "JWT Token", "MFA", "Cédigo de verificacién",
                     "PIN", "Recuperación", "OTP", "123 456", "tarjeta", "example@example.invalid",
                     "BEGIN PRIVATE KEY", ".env", "passkey", "sk-test_example", "••••••",
                     "Iniclar sesion", "C0ntra5ena", "Pa55word"):
            with self.subTest(text=text):
                self.assertEqual(mod["PRIVATE"], mod["decision"](text, 99))
        for value, conf in [("",99),("   ",99),("Normal page",24)]:
            self.assertEqual(mod["UNCERTAIN"],mod["decision"](value, conf))

    def test_ocr_never_releases_private_or_unreadable_pixels(self):
        for dark in (True,False):
            for text in ("Password", "Iniciar sesión", "Contraseña", "API key", "123456", ""):
                with self.subTest(text=text,dark=dark):
                    code, png = mod["inspect_image"](self.fixture(text,dark),self.ocr)
                    self.assertLess(code,0)
                    self.assertIsNone(png)

    def test_release_is_exactly_the_inspected_image(self):
        image = self.fixture("New order for four lunches")
        code, png = mod["inspect_image"](image,self.ocr)
        self.assertEqual(0,code)
        self.assertEqual(image.tobytes(),Image.open(io.BytesIO(png)).tobytes())

    def test_different_layout_vetoes_confident_but_incomplete_read(self):
        with patch.object(self.ocr, "read", side_effect=[("Welcome home",95), ("Contraseña",24)]) as read:
            code, png = mod["inspect_image"](self.fixture("Welcome home"), self.ocr)
            self.assertEqual(mod["PRIVATE"], code)
            self.assertIsNone(png)
            self.assertEqual([11,6], [call.args[1] for call in read.call_args_list])

    def test_final_login_frame_of_a_burst_reaches_classifier(self):
        pipeline = Gst.parse_launch(mod["capture_pipeline"](
            "appsrc name=source format=time caps=video/x-raw,format=RGB,width=780,height=160,framerate=60/1"))
        source = pipeline.get_by_name("source")
        sink = pipeline.get_by_name("frames")
        previous = self.fixture("New order for four lunches").tobytes()
        login = self.fixture("Iniciar sesión     Contraseña").tobytes()
        try:
            pipeline.set_state(Gst.State.PLAYING)
            for ms in (0, 1000, 2000, 2100, 2400, 3000, 3017, 3034):
                buf = Gst.Buffer.new_wrapped(login if ms == 3034 else previous)
                buf.pts = ms * Gst.MSECOND
                buf.duration = Gst.SECOND // 60
                source.emit("push-buffer",buf)
                sample = sink.emit("try-pull-sample", Gst.SECOND)
                self.assertIsNotNone(sample, f"Missing update at {ms} ms")
            buf = sample.get_buffer()
            image = Image.frombytes("RGB", (780,160), buf.extract_dup(0,buf.get_size()))
            self.assertEqual((mod["PRIVATE"],None),mod["inspect_image"](image,self.ocr))
        finally:
            pipeline.set_state(Gst.State.NULL)

    def guard(self):
        cls = mod["WindowGuard"]
        guard = cls.__new__(cls)
        guard.reason, guard.ocr, guard.loop = None,self.ocr,GLib.MainLoop()
        return guard

    def test_password_focus_stops_without_reading_the_value(self):
        guard = self.guard()
        source = Mock()
        source.get_role.return_value = Atspi.Role.PASSWORD_TEXT
        guard.focus(SimpleNamespace(source=source,detail1=1,type="object:state-changed:focused"))
        self.assertEqual(mod["PRIVATE"],guard.reason)
        source.get_name.assert_not_called()
        source.get_text.assert_not_called()

    def test_password_becoming_visible_even_without_focus(self):
        for role in [Atspi.Role.PASSWORD_TEXT, Atspi.Role.LABEL]:
            guard = self.guard()
            source = Mock()
            source.get_role.return_value = role
            source.get_name.return_value = "Iniciar sesión"
            guard.focus(SimpleNamespace(source=source, detail1=1, type="object:state-changed:showing"))
            self.assertEqual(mod["PRIVATE"], guard.reason)
            source.get_text.assert_not_called()

    def test_monitor_or_multiple_windows_are_not_allowed(self):
        for streams in ([], [(1,{"source_type":1})], [(1,{} )], [(1,{"source_type":2})]*2):
            guard = self.guard()
            session = Mock()
            session.get_streams.return_value.unpack.return_value = streams
            guard.started(session, None)
            session.open_pipewire_remote.assert_not_called()
            self.assertEqual(mod["UNCERTAIN"],guard.reason)

    def test_window_stream_cannot_open_without_all_accessibility_listeners(self):
        guard = self.guard()
        session = Mock()
        session.get_streams.return_value.unpack.return_value = [(1,{"source_type":2})]
        atspi = Mock()
        listener = atspi.EventListener.new.return_value
        listener.register.side_effect = [True,False]
        with patch.dict(guard.started.__globals__, Atspi=atspi):
            guard.started(session, None)
        self.assertEqual(mod["UNAVAILABLE"],guard.reason)
        session.open_pipewire_remote.assert_not_called()
        self.assertEqual("object:state-changed:showing", listener.register.call_args.args[0])

    def test_synthetic_video_source_and_pending_focus_change(self):
        guard = self.guard()
        guard.pipeline = Gst.parse_launch(
            "appsrc name=source caps=video/x-raw,format=RGB,width=780,height=160,framerate=2/1 ! "
            "videoconvert ! video/x-raw,format=RGB ! appsink name=frames sync=false")
        guard.sink = guard.pipeline.get_by_name("frames")
        guard.last = 0
        try:
            guard.pipeline.set_state(Gst.State.PLAYING)
            data = self.fixture("New order for four lunches").tobytes()
            guard.pipeline.get_by_name("source").emit("push-buffer",Gst.Buffer.new_wrapped(data))
            guard.pipeline.get_state(Gst.SECOND)
            with patch.dict(guard.release.__globals__, send=Mock()) as module:
                guard.release = Mock(wraps=guard.release)
                self.assertFalse(guard.sample())
                self.assertIsNone(guard.reason)
                source = Mock()
                source.get_role.return_value = Atspi.Role.PASSWORD_TEXT
                guard.focus(SimpleNamespace(source=source,detail1=1,type="object:state-changed:focused"))
                GLib.MainContext.default().iteration(False)
                guard.release.assert_called_once()
                module["send"].assert_not_called()
                self.assertEqual(mod["PRIVATE"],guard.reason)
        finally:
            guard.pipeline.set_state(Gst.State.NULL)


if __name__ == "__main__":
    unittest.main()
