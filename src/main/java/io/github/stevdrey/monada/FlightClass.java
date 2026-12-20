package io.github.stevdrey.monada;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** One read-only demonstration and one independent, editable practice window. */
final class FlightClass implements AutoCloseable {
    private static final String PREFIX = "MONADA_CLASS ";
    private Process child;
    private boolean watching;
    private long interruption;
    private Consumer<String> narration;

    synchronized boolean active() { return child != null && child.isAlive() && narration != null; }

    synchronized String control(Command.Action action, Consumer<String> listener) {
        try {
            if (child == null || !child.isAlive()) {
                if (action != Command.Action.CLASS_WATCH)
                    return "Pedí la clase del avión en Blender para empezar.";
                launch(true);
                narration = listener;
                return "Abriendo la demostración de Blender. Observá el puntero. La práctica viene después.";
            }
            String command = switch (action) {
                case CLASS_WATCH, CLASS_RESUME -> "RESUME";
                case CLASS_PAUSE -> "PAUSE";
                case CLASS_REPEAT -> "REPEAT";
                default -> throw new IllegalArgumentException();
            };
            boolean detached = narration == null;
            narration = listener;
            write(command);
            if (command.equals("RESUME") && (detached || !watching && action == Command.Action.CLASS_WATCH))
                write("REPEAT");
            return switch (command) {
                case "PAUSE" -> "Clase en pausa.";
                case "REPEAT" -> "Repitiendo la explicación del paso actual.";
                default -> watching ? "Continúa la demostración." : "Continúa tu práctica en Blender.";
            };
        } catch (IOException failure) {
            close();
            return "No pude iniciar o controlar Blender. Revisá la instalación y volvé a pedir la clase.";
        }
    }

    private void write(String verb) throws IOException {
        var stream = child.getOutputStream();
        stream.write((verb + "\n").getBytes(StandardCharsets.US_ASCII));
        stream.flush();
    }

    private void launch(boolean demo) throws IOException {
        var args = new ArrayList<>(List.of("/usr/bin/blender", "--factory-startup",
                "--disable-autoexec", "-noaudio", "-p", "25", "50", "1220", "800"));
        if (demo) args.add("--enable-event-simulate");
        try (var script = getClass().getResourceAsStream("/flight_class.py")) {
            if (script == null) throw new IOException("Missing class resource");
            args.addAll(List.of("--python-exit-code", "1", "--python-expr",
                    new String(script.readAllBytes(), StandardCharsets.UTF_8), "--",
                    demo ? "--monada-watch" : "--monada-practice"));
        }
        var builder = Sound.process(args.toArray(String[]::new));
        builder.environment().put("ALSOFT_DRIVERS", "null");
        var source = builder.start();
        watching = demo;
        child = source;
        Thread.startVirtualThread(() -> read(source));
    }

    private void read(Process source) {
        try (var lines = source.inputReader(StandardCharsets.UTF_8)) {
            for (String line; (line = lines.readLine()) != null; ) {
                if (!line.startsWith(PREFIX) || line.length() > 600) continue;
                synchronized (this) {
                    if (source != child) return;
                    String event = line.substring(PREFIX.length());
                    if (event.equals("PRACTICE") && watching && narration != null) {
                        launch(false);
                        return;
                    }
                    if (event.equals("ERROR")) break;
                    if (event.startsWith("SAY ") && narration != null) narration.accept(event.substring(4));
                }
            }
        } catch (IOException ignored) {
            // A broken pipe also ends the lesson.
        } finally {
            synchronized (this) {
                if (source == child) {
                    if (narration != null)
                        narration.accept("La clase se interrumpió. Pedí abrir la clase para empezar de nuevo.");
                    close();
                }
            }
        }
    }

    synchronized String interrupted() {
        if (!active()) return "";
        narration = null;
        try {
            write("PAUSE");
        } catch (IOException failure) {
            close();
            return "";
        }
        if (!watching) return " Práctica en pausa. Reconectá y decí «Continuá la clase del avión».";
        long id = ++interruption;
        var demo = child;
        CompletableFuture.delayedExecutor(2, TimeUnit.MINUTES).execute(() -> {
            synchronized (this) {
                if (child == demo && narration == null && id == interruption) close();
            }
        });
        return " Demo en pausa por 2 min. Reconectá y decí «Continuá la clase del avión».";
    }

    synchronized void disconnect() {
        narration = null;
        if (watching) close();
        else if (child != null) {
            try { write("PAUSE"); } catch (IOException ignored) { close(); }
        }
    }

    @Override public synchronized void close() {
        narration = null;
        if (child == null) return;
        try { child.getOutputStream().close(); } catch (IOException ignored) { }
        if (watching) child.destroy(); // Never terminate the student's interactive process.
        child = null;
    }
}
