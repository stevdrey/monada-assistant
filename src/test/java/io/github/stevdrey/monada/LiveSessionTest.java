package io.github.stevdrey.monada;

import com.google.gson.*;
import org.junit.jupiter.api.*;
import java.lang.reflect.Proxy;
import java.net.http.WebSocket;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class LiveSessionTest implements LiveProtocol.Events {
    private final BlockingQueue<JsonObject> wire = new LinkedBlockingQueue<>();
    private final Map<Boolean,Process> devices = new HashMap<>();
    private int ready;
    private volatile int ended;

    @Override public void ready() { ready++; }
    @Override public void ended(String message) { ended++; }
    @Override public void caption(boolean user, String text) {}
    @Override public void audio(byte[] bytes) { fail("Audio must go to the output device"); }
    @Override public void propose(Command cmd, Consumer<String> reply) { fail("Unexpected tool"); }

    @Test @Timeout(10)
    void duplexWithFragmentedEventsAndSyntheticAudio() throws Exception {
        // Each cat process acts as an independent PCM loopback without opening audio hardware.
        var session = new LiveSession(Mascot.MUNA, this,(record, rate) -> {
            assertEquals(24000,rate);
            var device = Sound.process("/usr/bin/cat").start();
            devices.put(record,device);
            return device;
        });
        WebSocket socket = (WebSocket) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{WebSocket.class}, (proxy,method,args) -> {
                    if (method.getName().equals("sendText")) {
                        wire.add(JsonParser.parseString(args[0].toString()).getAsJsonObject());
                        return CompletableFuture.completedFuture(proxy);
                    }
                    return null;
                });
        try {
            session.onOpen(socket);
            assertEquals("session.start", take().get("type").getAsString());
            session.onText(socket,"{\"type\":\"session.",false);
            assertTrue(devices.isEmpty());
            session.onText(socket,"started\"}",true);
            assertEquals(1,ready);
            var pcm = new byte[1920];
            Arrays.fill(pcm,(byte)3);
            devices.get(true).getOutputStream().write(pcm);
            devices.get(true).getOutputStream().flush();
            var audio = take();
            assertEquals("session.input_audio.append",audio.get("type").getAsString());
            assertArrayEquals(pcm,Base64.getDecoder().decode(audio.get("audio").getAsString()));
            session.onText(socket,"{\"type\":\"session.output_audio.delta\",\"delta\":\"AQI=\"}",true);
            assertArrayEquals(new byte[]{1,2},devices.get(false).getInputStream().readNBytes(2));
            session.close();
            assertEquals("session.close",take().get("type").getAsString());
            for (var device : devices.values()) assertTrue(device.waitFor(2,TimeUnit.SECONDS));
            session.onText(socket,"{\"type\":\"session.closed\"}",true);
            session.onClose(socket,1000,"");
            assertEquals(1,ended);
        } finally {
            session.close();
            devices.values().forEach(Process::destroyForcibly);
        }
    }

    @Test @Timeout(10)
    void delayedSocketKeepsLessonAndClosesWithoutDrainingStaleAudio() throws Exception {
        var session = new LiveSession(Mascot.ROKO, this, (record, rate) -> {
            var device = Sound.process("/usr/bin/cat").start();
            devices.put(record, device);
            return device;
        });
        var stalled = new CompletableFuture<WebSocket>();
        var audio = new CompletableFuture<WebSocket>();
        WebSocket socket = (WebSocket) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{WebSocket.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("sendText")) return null;
                    var event = JsonParser.parseString(args[0].toString()).getAsJsonObject();
                    wire.add(event);
                    return switch (event.get("type").getAsString()) {
                        case "session.start" -> stalled;
                        case "session.input_audio.append" -> audio;
                        default -> CompletableFuture.completedFuture(proxy);
                    };
                });
        try {
            session.onOpen(socket);
            assertEquals("session.start", take().get("type").getAsString());
            session.onText(socket, "{\"type\":\"session.started\"}", true);
            var mic = devices.get(true).getOutputStream();
            mic.write(new byte[1920 * 600]);
            mic.flush();
            session.classCue("Fuselaje");
            assertEquals(0, ended);
            stalled.complete(socket);
            assertEquals("session.commentary.append", take().get("type").getAsString());
            assertEquals("session.input_audio.append", take().get("type").getAsString());
            session.close();
            audio.complete(socket);
            assertEquals("session.close", take().get("type").getAsString());
            session.onText(socket, "{\"type\":\"session.closed\"}", true);
            assertEquals(1, ended);
            assertTrue(wire.isEmpty());
        } finally {
            stalled.complete(socket);
            audio.complete(socket);
            session.close();
            devices.values().forEach(Process::destroyForcibly);
        }
    }

    private JsonObject take() throws Exception {
        var event = wire.poll(3,TimeUnit.SECONDS);
        assertNotNull(event);
        return event;
    }
}
