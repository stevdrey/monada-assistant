package io.github.stevdrey.monada;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import java.io.*;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class VisualGuideTest implements VisualGuide.Events {
    private int calls, closures;
    private byte[] displayed;

    @Override public void preview(byte[] bytes, boolean first) { displayed = bytes; }
    @Override public void connected(boolean continuous) { fail("Unexpected call"); }
    @Override public void caption(String text) { fail("Unexpected caption"); }
    @Override public void ended(String reason) { closures++; }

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
    void nativeRouterWithSyntheticImages() throws Exception {
        var test = Sound.process("/usr/bin/python3","-I","-B","src/test/python/test_screen_guard.py")
                .redirectErrorStream(true).start();
        try {
            assertTrue(test.waitFor(30,TimeUnit.SECONDS));
            assertEquals(0,test.exitValue(),new String(test.getInputStream().readAllBytes()));
        } finally { test.destroyForcibly(); }
    }
}
