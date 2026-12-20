package io.github.stevdrey.monada;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

/** A private stdin pipe controls one factory-startup Blender, confined to the desktop worker. */
final class BlenderLesson implements AutoCloseable {
    private static final String PREFIX = "MONADA_LESSON ";
    private Process process;
    private BlockingQueue<String> replies;
    private BufferedWriter commands;

    String run(Command.Action action) throws IOException, InterruptedException {
        String verb = switch (action) {
            case PLANE_START -> "START";
            case PLANE_NEXT -> "NEXT";
            case PLANE_REPEAT -> "REPEAT";
            default -> throw new IllegalArgumentException();
        };
        if (process == null || !process.isAlive()) {
            if (action != Command.Action.PLANE_START)
                return "Primero iniciá el tutorial del avión en Blender.";
            launch();
        }
        try {
            commands.write(verb);
            commands.newLine();
            commands.flush();
            String reply = replies.poll(25, TimeUnit.SECONDS);
            if (reply == null || reply.isBlank()) throw new IOException("No Blender acknowledgment");
            return reply;
        } catch (IOException | InterruptedException e) {
            close();
            throw e;
        }
    }

    private void launch() throws IOException {
        try (var source = getClass().getResourceAsStream("/airplane.py")) {
            if (source == null) throw new IOException("Missing lesson");
            var builder = Sound.process("/usr/bin/blender", "--factory-startup", "--disable-autoexec",
                    "-noaudio", "--python-expr", new String(source.readAllBytes(), StandardCharsets.UTF_8),
                    "--", "--monada-airplane");
            builder.environment().put("ALSOFT_DRIVERS", "null");
            process = builder.start();
        }
        commands = process.outputWriter(StandardCharsets.US_ASCII);
        var child = process;
        var queue = new ArrayBlockingQueue<String>(2);
        replies = queue;
        Thread.startVirtualThread(() -> {
            try (var output = child.inputReader(StandardCharsets.UTF_8)) {
                for (String line; (line = output.readLine()) != null; ) {
                    if (line.startsWith(PREFIX) && line.length() <= 600) queue.offer(line.substring(PREFIX.length()));
                }
            } catch (IOException ignored) {
                // Only a complete lesson acknowledgment may be returned to the caller.
            } finally {
                queue.offer("");
            }
        });
    }

    @Override public void close() {
        // Detach the tutor but keep the student's unsaved model open.
        if (commands != null) {
            try { commands.close(); } catch (IOException ignored) { }
        }
        commands = null;
        process = null;
    }
}
