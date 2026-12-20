package io.github.stevdrey.monada;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import java.util.concurrent.TimeUnit;

/** The native helper either emits an inspected image or a terminal reason. */
final class WindowCapture implements AutoCloseable {
    static final class PrivateFrame extends IOException { }

    private Process process;
    private boolean closed;

    synchronized void open() throws IOException {
        if (closed) throw new IOException();
        try (var source = getClass().getResourceAsStream("/screen_guard.py")) {
            var builder = Sound.process("/usr/bin/python3", "-I", "-B", "-u", "-c",
                    new String(source.readAllBytes(), StandardCharsets.UTF_8));
            builder.environment().put("OMP_THREAD_LIMIT","2");
            process = builder.start();
        }
    }

    static byte[] inspectBlender(byte[] png, int bottom) throws IOException {
        try (var source = WindowCapture.class.getResourceAsStream("/screen_guard.py")) {
            var builder = Sound.process("/usr/bin/python3","-I","-B","-u","-c",
                    new String(source.readAllBytes(), StandardCharsets.UTF_8), "--blender", Integer.toString(bottom));
            builder.environment().put("OMP_THREAD_LIMIT", "2");
            var guard = builder.start();
            var timeout = java.util.concurrent.CompletableFuture.delayedExecutor(8, TimeUnit.SECONDS);
            timeout.execute(() -> { if (guard.isAlive()) guard.destroyForcibly(); });
            try {
                try (var request = guard.getOutputStream()) { request.write(png); }
                try (var response = new DataInputStream(guard.getInputStream())) {
                    int size = response.readInt();
                    if (size == -1) throw new PrivateFrame();
                    if (size <= 0 || size > 5_000_000) throw new IOException("Frame blocked");
                    var checked = new byte[size];
                    response.readFully(checked);
                    return checked;
                }
            } finally { guard.destroyForcibly(); }
        }
    }

    String monitor(Consumer<byte[]> receive) throws IOException {
        try (var input = new DataInputStream(process.getInputStream())) {
            return read(input, receive);
        }
    }

    String read(DataInputStream input, Consumer<byte[]> receive) throws IOException {
        while (true) {
            int size = input.readInt();
            if (size <= 0) return switch (size) {
                case -1 -> "Guía detenida por privacidad. Detecté un posible acceso o dato sensible. Continuá en privado.";
                case -2 -> "Guía detenida. No pude evaluar la ventana con suficiente confianza. Probá ampliar el texto.";
                case -4 -> "Se cerró la selección o la ventana compartida.";
                default -> "Captura no disponible. Revisá el portal de GNOME, la accesibilidad y el OCR local.";
            };
            if (size > 5_000_000) throw new IOException();
            byte[] frame = new byte[size];
            input.readFully(frame);
            receive.accept(frame);
        }
    }

    @Override public synchronized void close() {
        closed = true;
        if (process != null) process.destroyForcibly();
    }
}
