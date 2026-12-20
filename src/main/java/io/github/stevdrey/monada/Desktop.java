package io.github.stevdrey.monada;

import java.io.*;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

final class Desktop implements AutoCloseable {
    private final BrowserDesk browser = new BrowserDesk(false);
    private final BlenderLesson plane = new BlenderLesson();

    String run(Command command) throws IOException, InterruptedException {
        return switch (command.action()) {
            case SYSTEM -> "Sistema: " + output("/usr/bin/uname", "-sr");
            case DISK -> {
                var row = output("/usr/bin/df", "-Pk", "/").lines().skip(1).findFirst().orElseThrow();
                String[] fields = row.trim().split("\\s+");
                yield String.format(Locale.forLanguageTag("es"), "Quedan %.1f GiB libres en la raíz.",
                        Long.parseLong(fields[fields.length - 3]) / 1048576.0);
            }
            case MEMORY -> {
                var row = output("/usr/bin/free", "-m").lines().skip(1).findFirst().orElseThrow();
                String[] fields = row.trim().split("\\s+");
                yield "Memoria disponible: " + Long.parseLong(fields[fields.length - 1]) + " MiB.";
            }
            case CALCULATOR -> launch("", "/usr/bin/gnome-calculator");
            case FILES -> launch("", "/usr/bin/nautilus", System.getProperty("user.home"));
            case EDITOR -> launch("", "/usr/bin/gnome-text-editor", "--new-window");
            case NOTE -> launch(command.value(), "/usr/bin/gnome-text-editor", "--new-window", "-");
            case ANSWER -> command.value();
            case PLANE_START, PLANE_NEXT, PLANE_REPEAT -> plane.run(command.action());
            default -> browser.run(command);
        };
    }

    private String launch(String text, String... args) throws IOException, InterruptedException {
        var app = Sound.process(args).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        try (var in = app.outputWriter()) { in.write(text); }
        if (app.waitFor(450, TimeUnit.MILLISECONDS) && app.exitValue() != 0) throw new IOException();
        return text.isEmpty() ? "Solicité abrir la aplicación." : "Envié la nota al editor. Revisala antes de guardar.";
    }

    private String output(String... args) throws IOException, InterruptedException {
        var builder = Sound.process(args);
        builder.environment().put("LC_ALL","C");
        var process = builder.start();
        try {
            if (!process.waitFor(4, TimeUnit.SECONDS) || process.exitValue() != 0) throw new IOException();
            return new String(process.getInputStream().readNBytes(4096)).strip();
        } finally {
            process.destroyForcibly();
        }
    }

    @Override public void close() {
        plane.close();
        browser.close();
    }
}
