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
    private CompletableFuture<byte[]> pending;
    private String frameId;
    private Command.Action level = Command.Action.CLASS_BEGINNER;

    synchronized Command.Action level() { return level; }

    synchronized CompletableFuture<byte[]> snapshot() {
        if (!active() || pending != null && !pending.isDone())
            return CompletableFuture.failedFuture(new IOException("No active class"));
        frameId = UUID.randomUUID().toString();
        pending = new CompletableFuture<byte[]>().orTimeout(12, TimeUnit.SECONDS);
        try { write("VIEW " + frameId); }
        catch (IOException failure) { pending.completeExceptionally(failure); }
        return pending;
    }

    synchronized boolean current(CompletableFuture<byte[]> request) {
        return active() && pending == request && request.isDone() && !request.isCompletedExceptionally();
    }

    synchronized void discard(CompletableFuture<byte[]> request) {
        if (pending == request) invalidatePreview();
    }

    private void invalidatePreview() {
        frameId = null;
        if (pending != null) pending.cancel(false);
        pending = null;
    }

    private void frame(String event) {
        if (pending == null || pending.isDone() || !event.startsWith("FRAME " + frameId + " ")) return;
        var reply = pending;
        frameId = null;
        Thread.startVirtualThread(() -> {
            try {
                String[] fields = event.split(" ", 4);
                byte[] png = Base64.getDecoder().decode(fields[3]);
                reply.complete(WindowCapture.inspectBlender(png, Integer.parseInt(fields[2])));
            } catch (IOException | RuntimeException failure) {
                reply.completeExceptionally(failure);
            }
        });
    }

    synchronized boolean demo() { return watching; }

    synchronized boolean active() { return child != null && child.isAlive() && narration != null; }

    synchronized String control(Command.Action action, Consumer<String> listener) {
        try {
            boolean practice = action == Command.Action.CLASS_PRACTICE;
            if (practice && watching) close();
            if (child == null || !child.isAlive()) {
                if (!practice && action != Command.Action.CLASS_WATCH)
                    return "Pedí la clase del avión en Blender para empezar.";
                launch(!practice);
                narration = listener;
                if (practice) return "Abriendo la práctica guiada con un avión de referencia.";
                return "Abriendo la demostración de Blender. Observá el puntero. La práctica viene después.";
            }
            String command = switch (action) {
                case CLASS_BEGINNER, CLASS_INTERMEDIATE, CLASS_EXPERT -> action.name().substring(6);
                case CLASS_SOLO -> "SOLO";
                case CLASS_WATCH, CLASS_RESUME, CLASS_PRACTICE -> "RESUME";
                case CLASS_PAUSE -> "PAUSE";
                case CLASS_REPEAT -> "REPEAT";
                default -> throw new IllegalArgumentException();
            };
            if (watching && action == Command.Action.CLASS_SOLO)
                return "Esperá la ventana de práctica para iniciar el intento libre.";
            boolean detached = narration == null;
            narration = listener;
            write(command);
            if (command.equals("RESUME") && (detached || !watching && action == Command.Action.CLASS_WATCH))
                write("REPEAT");
            if (command.equals("BEGINNER") || command.equals("INTERMEDIATE") || command.equals("EXPERT"))
                level = action;
            return switch (command) {
                case "BEGINNER" -> "Principiante. Una indicación por vez.";
                case "INTERMEDIATE" -> "Intermedio. Menús y atajos.";
                case "EXPERT" -> "Experto. Ayuda solo cuando la pidas.";
                case "SOLO" -> "Intento libre. Creá una escena vacía con el icono de dos hojas y New.";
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
        invalidatePreview();
        watching = demo;
        child = source;
        write(level.name().substring(6));
        Thread.startVirtualThread(() -> read(source));
    }

    private void read(Process source) {
        try (var lines = source.inputReader(StandardCharsets.UTF_8)) {
            for (String line; (line = lines.readLine()) != null; ) {
                if (!line.startsWith(PREFIX) || line.length() > 12_000_000) continue;
                synchronized (this) {
                    if (source != child) return;
                    String event = line.substring(PREFIX.length());
                    if (event.startsWith("FRAME ")) {
                        frame(event);
                        continue;
                    }
                    if (event.length() > 600) continue;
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
        invalidatePreview();
        narration = null;
        if (!watching) return " Las pistas locales siguen disponibles. Para retomar la voz, reconectá y pedí continuar.";
        try {
            write("PAUSE");
        } catch (IOException failure) {
            close();
            return "";
        }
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
        invalidatePreview();
        narration = null;
        if (watching) close();
    }

    @Override public synchronized void close() {
        invalidatePreview();
        narration = null;
        if (child == null) return;
        try { child.getOutputStream().close(); } catch (IOException ignored) { }
        if (watching) child.destroy(); // Never terminate the student's interactive process.
        child = null;
    }
}
