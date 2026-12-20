package io.github.stevdrey.monada;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import java.io.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class VisualGuideTest implements VisualGuide.Events {
    private int calls, closures, connections;
    private String reason;
    private byte[] displayed;

    @Override public void preview(byte[] bytes, boolean first) { displayed = bytes; }
    @Override public void connected(boolean continuous) { connections++; }
    @Override public void caption(String text) { fail("Unexpected caption"); }
    @Override public void ended(String reason) { this.reason = reason; closures++; }

    @Test void keepaliveCopiesCannotRefreshTheMicrophoneDeadline() {
        for (boolean live : new boolean[]{true, false}) {
            var time = new AtomicLong();
            try (var guide = new VisualGuide(this, Mascot.ROKO, time::get)) {
                guide.inspected(new byte[]{1});
                guide.approve(live, () -> calls++);
                assertNotNull(guide.take());
                guide.published();
                for (int second = 1; second <= 8; second++) {
                    time.set(TimeUnit.SECONDS.toNanos(second));
                    guide.inspected(new byte[]{1});
                    assertNull(guide.take());
                    assertEquals(second == 8, guide.isClosed());
                }
                assertTrue(reason.contains("8 segundos"));
                guide.inspected(new byte[]{2});
                assertNull(guide.take());
            }
        }
        assertEquals(2, connections);
        assertEquals(2, closures);
    }

    @Test void realChangesExtendTheDeadlineButALateFrameCannotReviveTheSession() {
        var time = new AtomicLong();
        try (var guide = new VisualGuide(this, Mascot.ROKO, time::get)) {
            guide.inspected(new byte[]{1});
            guide.inspected(new byte[]{2});
            guide.approve(true, () -> calls++);
            assertArrayEquals(new byte[]{2}, guide.take());
            guide.published();
            for (int second = 1; second <= 45; second++) {
                time.set(TimeUnit.SECONDS.toNanos(second));
                guide.inspected(new byte[]{(byte) (second / 5 + 2)});
                assertFalse(guide.isClosed());
            }
            time.addAndGet(TimeUnit.SECONDS.toNanos(4));
            guide.inspected(new byte[]{99});
            assertTrue(guide.isClosed());
            assertTrue(reason.contains("filtro local"));
            assertNull(guide.take());
        }
    }

    @Test void manualModePinsTheReviewedFrameAndRequiresAnotherDecision() {
        try (var guide = new VisualGuide(this, Mascot.ROKO)) {
            guide.approve(false, () -> calls++);
            var original = new byte[]{1};
            guide.inspected(original);
            guide.inspected(new byte[]{2});
            assertSame(original,displayed);
            assertNull(guide.take());
            assertEquals(0,calls);
            guide.approve(false, () -> calls++);
            assertSame(original,guide.take());
            guide.inspected(new byte[]{3});
            assertNull(guide.take());
            guide.review();
            guide.inspected(new byte[]{4});
            assertNull(guide.take());
            guide.approve(true, () -> calls++);
            assertNull(guide.take());
            guide.approve(false, () -> calls++);
            assertArrayEquals(new byte[]{4},guide.take());
            assertEquals(1,calls);
        }
        assertEquals(1,closures);
    }

    @Test void continuousModeDropsBacklogAndStopInvalidatesInFlightFrames() {
        var guide = new VisualGuide(this, Mascot.ROKO);
        guide.inspected(new byte[]{1});
        guide.approve(true, () -> calls++);
        guide.inspected(new byte[]{2});
        guide.inspected(new byte[]{3});
        assertArrayEquals(new byte[]{3},guide.take());
        guide.inspected(new byte[]{4});
        guide.close();
        guide.inspected(new byte[]{5});
        guide.approve(true, () -> calls++);
        guide.close();
        assertNull(guide.take());
        assertEquals(1,closures);
        assertEquals(1,calls);
    }

    @Test void privacySignalIsTerminalEvenWithMoreBytesInThePipe() throws Exception {
        var stream = new ByteArrayOutputStream();
        var data = new DataOutputStream(stream);
        data.writeInt(-1);
        data.writeInt(1);
        data.writeByte(1);
        var input = new DataInputStream(new ByteArrayInputStream(stream.toByteArray()));
        var reason = new WindowCapture().read(input, bytes -> fail("Blocked frame"));
        assertTrue(reason.contains("privacidad"));
    }

    @Test void rejectsTruncatedOrOversizeFrame() {
        for (var length : new int[]{256,5_000_001}) {
            var input = new DataInputStream(new ByteArrayInputStream(java.nio.ByteBuffer.allocate(4).putInt(length).array()));
            assertThrows(IOException.class, () -> new WindowCapture().read(input, bytes -> fail("Invalid frame")));
        }
    }

    @Test @EnabledIfSystemProperty(named="integration",matches="true")
    void classReviewRejectsFictionalPasswordsAndChecksRealMenuPixels() throws Exception {
        var fixture = new java.awt.image.BufferedImage(780,160,java.awt.image.BufferedImage.TYPE_INT_RGB);
        var pen = fixture.createGraphics();
        pen.setColor(java.awt.Color.WHITE);
        pen.setFont(new java.awt.Font("SansSerif",java.awt.Font.PLAIN,42));
        pen.drawString("Password",24,90);
        pen.dispose();
        var bytes = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(fixture,"png",bytes);
        assertThrows(WindowCapture.PrivateFrame.class, () -> WindowCapture.inspectBlender(bytes.toByteArray(),0));
        var menu = java.nio.file.Files.readAllBytes(java.nio.file.Path.of("docs/blender-menu.png"));
        byte[] checked = WindowCapture.inspectBlender(menu, 74);
        assertNotNull(javax.imageio.ImageIO.read(new ByteArrayInputStream(checked)));
    }

    @Test @EnabledIfSystemProperty(named="integration",matches="true")
    void nativeRouterWithSyntheticImages() throws Exception {
        var test = Sound.process("/usr/bin/python3","-I","-B","src/test/python/test_screen_guard.py")
                .redirectErrorStream(true).start();
        try {
            assertTrue(test.waitFor(30,TimeUnit.SECONDS));
            assertEquals(0,test.exitValue(),new String(test.getInputStream().readAllBytes()));
        } finally { test.destroyForcibly(); }
    }
}
