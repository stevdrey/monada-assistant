package io.github.stevdrey.monada;

import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/** One primary WebSocket per user-initiated call. Never reconnects automatically. */
final class LiveSession implements WebSocket.Listener, LiveProtocol.Events, AutoCloseable {
    interface Devices {
        Process open(boolean record, int rate) throws IOException;
    }

    private final Mascot mascot;
    private final boolean airplane;
    private final Devices devices;
    private final LiveProtocol.Events ui;
    private final LiveOutbox outbound = new LiveOutbox();
    private final LiveProtocol protocol = new LiveProtocol(this::enqueue, this, outbound::audio);
    private final BlockingQueue<byte[]> playback = new ArrayBlockingQueue<>(160);
    private final StringBuilder message = new StringBuilder();
    private final AtomicBoolean finished = new AtomicBoolean();
    private volatile boolean stopping;
    private volatile WebSocket socket;
    private volatile Process microphone;
    private volatile Process speaker;

    LiveSession(Mascot mascot, LiveProtocol.Events ui) { this(mascot, ui, Sound::pipe); }

    LiveSession(Mascot mascot, LiveProtocol.Events ui, Devices devices) {
        this(mascot, ui, devices, false);
    }

    LiveSession(Mascot mascot, LiveProtocol.Events ui, Devices devices, boolean airplane) {
        this.mascot = mascot;
        this.airplane = airplane;
        this.ui = ui;
        this.devices = devices;
    }

    void connect(String key) {
        CompletableFuture.delayedExecutor(18, TimeUnit.SECONDS).execute(() -> {
            if (microphone == null) end("No se pudo iniciar GPT-Live a tiempo.");
        });
        Thread.startVirtualThread(() -> {
            try {
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
                        .newWebSocketBuilder().header("Authorization", "Bearer " + key)
                        .buildAsync(URI.create("wss://api.openai.com/v1/live/sessions"), this).join();
            } catch (RuntimeException failure) {
                end("No se pudo conectar. Revisá la red y tu clave de OpenAI.");
            }
        });
    }

    @Override public void onOpen(WebSocket ws) {
        socket = ws;
        if (stopping) {
            ws.abort();
            return;
        }
        protocol.start(mascot, airplane);
        Thread.startVirtualThread(() -> {
            try {
                while (!finished.get()) {
                    var event = outbound.take();
                    if (event == null) return;
                    ws.sendText(event, true).orTimeout(5, TimeUnit.SECONDS).join();
                }
            } catch (Exception failure) {
                end("Se perdió la conexión con GPT-Live.");
            }
        });
        ws.request(1);
    }

    @Override public void reviewBlender(Consumer<byte[]> reply) {
        if (!stopping) ui.reviewBlender(reply);
    }

    void inspectBlender(byte[] png) { protocol.inspectBlender(png); }

    void explainStep(String result) { protocol.explainStep(result); }
    void classCue(String cue) { protocol.classCue(cue); }

    private void enqueue(String event) {
        if (!outbound.control(event)) end("No se pudo enviar la cola de órdenes a GPT-Live.");
    }

    @Override public CompletionStage<?> onText(WebSocket ws, CharSequence text, boolean last) {
        try {
            if (message.length() + text.length() > 2_000_000) throw new IllegalArgumentException();
            message.append(text);
            if (last) {
                protocol.accept(message.toString());
                message.setLength(0);
            }
            ws.request(1);
        } catch (RuntimeException invalid) {
            end("Evento de GPT-Live no válido. Sesión interrumpida.");
        }
        return null;
    }

    @Override public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
        end("Se cerró la conexión sin confirmar el consumo final.");
        return null;
    }

    @Override public void onError(WebSocket ws, Throwable error) {
        end("Conexión interrumpida. Micrófono apagado.");
    }

    @Override public void ready() {
        if (stopping) return;
        try {
            speaker = devices.open(false, 24000);
            microphone = devices.open(true, 24000);
            if (stopping) {
                stopDevices();
                return;
            }
            ui.ready();
            Thread.startVirtualThread(this::record);
            Thread.startVirtualThread(this::play);
            CompletableFuture.delayedExecutor(5, TimeUnit.MINUTES).execute(this::close);
        } catch (IOException failure) {
            end("No pude abrir el audio de PipeWire.");
        }
    }

    private void record() {
        try (var stream = microphone.getInputStream()) {
            while (!stopping) {
                byte[] chunk = stream.readNBytes(LiveOutbox.FRAME_BYTES);
                if (chunk.length < LiveOutbox.FRAME_BYTES) break;
                if (!stopping) protocol.microphone(chunk);
            }
        } catch (IOException ignored) {
            // A manual stop also closes the stream.
        }
        if (!stopping) end("No recibí audio. Revisá el micrófono y PipeWire.");
    }

    private void play() {
        try (var stream = speaker.getOutputStream()) {
            while (!stopping && speaker.isAlive()) {
                var block = playback.poll(250, TimeUnit.MILLISECONDS);
                if (block != null) {
                    stream.write(block);
                    stream.flush();
                }
            }
        } catch (Exception ignored) {
            // Closing the output pipe interrupts playback.
        }
        if (!stopping) end("No pude reproducir la respuesta de voz.");
    }

    @Override public void audioLimited() {
        outbound.backoff();
        caption(false, " Ajustando el envío de audio. Si no te escuché, repetí la frase.");
    }

    @Override public void audio(byte[] pcm) {
        if (!stopping && !playback.offer(pcm)) end("Se interrumpió la reproducción de voz.");
    }

    @Override public void caption(boolean user, String delta) {
        if (!stopping) ui.caption(user, delta);
    }

    @Override public void propose(Command command, Consumer<String> result) {
        if (!stopping) ui.propose(command, result);
    }

    @Override public void ended(String message) { end(message); }

    private void stopDevices() {
        if (microphone != null) microphone.destroyForcibly();
        if (speaker != null) speaker.destroyForcibly();
        playback.clear();
    }

    private void end(String status) {
        if (!finished.compareAndSet(false, true)) return;
        stopping = true;
        stopDevices();
        outbound.shutdown();
        if (socket != null) socket.abort();
        ui.ended(status);
    }

    @Override public void close() {
        if (stopping) return;
        stopping = true;
        stopDevices();
        synchronized (protocol) {
            outbound.clear();
            protocol.close();
        }
        if (microphone == null) end("Conexión cancelada.");
        else CompletableFuture.delayedExecutor(5, TimeUnit.SECONDS).execute(() ->
                end("Micrófono apagado. No se recibió confirmación de cierre."));
    }
}
