package io.github.stevdrey.monada;

import com.google.gson.JsonParser;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(3)
class LiveOutboxTest {
    @Test void slowWirePreservesCommandsAndPacesOnlyRecentAudio() throws Exception {
        var box = new LiveOutbox();
        for (int i = 0; i < 120; i++) {
            box.audio(new byte[]{(byte)i, 0});
            if (i == 10) assertTrue(box.control("tool result"));
            if (i == 80) assertTrue(box.control("class cue"));
        }
        assertEquals("tool result", box.take());
        assertEquals("class cue", box.take());
        long start = System.nanoTime();
        for (int i = 110; i < 120; i++) {
            var event = JsonParser.parseString(box.take()).getAsJsonObject();
            assertEquals("session.input_audio.append", event.get("type").getAsString());
            byte[] bytes = Base64.getDecoder().decode(event.get("audio").getAsString());
            assertArrayEquals(new byte[]{(byte)i, 0}, bytes);
        }
        assertTrue(System.nanoTime() - start >= 350_000_000L, "Audio must not burst after a stall");
    }

    @Test void providerBackoffDiscardsStaleAudioButLetsClassCuesThrough() throws Exception {
        var box = new LiveOutbox();
        box.audio(new byte[]{1,2});
        long start = System.nanoTime();
        box.backoff();
        box.audio(new byte[]{3,4});
        box.control("class cue");
        assertEquals("class cue", box.take());
        var event = JsonParser.parseString(box.take()).getAsJsonObject();
        assertEquals("AwQ=", event.get("audio").getAsString());
        assertTrue(System.nanoTime() - start >= 1_000_000_000L);
    }

    @Test void stopClearsBufferedSpeechAndShutdownRejectsLateAudio() throws Exception {
        var box = new LiveOutbox();
        box.audio(new byte[]{1,2});
        box.control("stale");
        box.clear();
        box.control("session.close");
        assertEquals("session.close", box.take());
        box.shutdown();
        box.audio(new byte[]{3,4});
        assertNull(box.take());
    }
}
