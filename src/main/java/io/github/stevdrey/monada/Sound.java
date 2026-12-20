package io.github.stevdrey.monada;

import com.google.gson.JsonParser;
import org.vosk.*;
import java.io.*;
import java.nio.file.*;
import java.util.concurrent.*;

final class Sound implements AutoCloseable {
    private static final String GRAMMAR = """
            ["abre la calculadora","abre el editor de texto","abre mis archivos","abre el navegador",
             "espacio en disco","memoria disponible","sistema","qué hora es","hola","gracias",
             "iniciar tutorial","revisa el pedido","completa el pedido","revisa","siguiente",
             "avión","siguiente pieza","repetir pieza","baja","sube","atrás","lee el título","[unk]"]
            """;
    private Model model;
    private Process speaker;
    private Process input;
    private volatile boolean closed;

    static ProcessBuilder process(String... args) {
        var builder = new ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.DISCARD);
        builder.environment().remove("OPENAI_API_KEY");
        return builder;
    }

    static Process pipe(boolean record, int rate) throws IOException {
        return process(record ? "/usr/bin/pw-record" : "/usr/bin/pw-play", "--raw", "--rate",
                Integer.toString(rate), "--channels", "1", "--format", "s16", "--latency", "40ms", "-").start();
    }

    synchronized void silence() {
        if (speaker != null) speaker.destroyForcibly();
    }

    synchronized void speak(String text) {
        silence();
        if (closed) return;
        try {
            speaker = process("/usr/bin/espeak-ng", "-v", "es-la", "-s", "160", "--stdin").start();
            try (var stdin = speaker.outputWriter()) {
                stdin.write(text.replace("[[", " ").replace("]]"," "));
            }
        } catch (IOException ignored) {
            // Text remains visible when speech synthesis is unavailable.
        }
    }

    private synchronized Model model() throws IOException {
        if (closed) throw new IOException();
        if (model == null) {
            var path = Path.of(System.getenv().getOrDefault("MONADA_MODEL", ".models/vosk-model-small-es-0.42"));
            if (!Files.isDirectory(path)) throw new FileNotFoundException();
            LibVosk.setLogLevel(LogLevel.WARNINGS);
            model = new Model(path.toString());
        }
        return model;
    }

    String listen(java.util.function.BooleanSupplier active, Runnable onReady) throws IOException {
        Model local = model();
        Process recording;
        synchronized (this) {
            if (closed || !active.getAsBoolean()) throw new IOException();
            input = recording = pipe(true, 16000);
        }
        CompletableFuture.delayedExecutor(12, TimeUnit.SECONDS).execute(recording.toHandle()::destroyForcibly);
        onReady.run();
        try (var stream = recording.getInputStream()) {
            return recognize(local, stream);
        } finally {
            recording.destroyForcibly();
            synchronized (this) { input = null; }
        }
    }

    String recognize(Model local, InputStream stream) throws IOException {
        try (Recognizer recognizer = new Recognizer(local, 16000);
             Recognizer commands = new Recognizer(local, 16000, GRAMMAR)) {
            byte[] buffer = new byte[1600];
            int length;
            while ((length = stream.readNBytes(buffer, 0, buffer.length)) > 0) {
                commands.acceptWaveForm(buffer, length);
                if (recognizer.acceptWaveForm(buffer, length)) {
                    String text = transcript(recognizer.getResult());
                    if (!text.isBlank()) return choose(text, commands);
                }
            }
            return choose(transcript(recognizer.getFinalResult()), commands);
        }
    }

    private String choose(String text, Recognizer commands) {
        if (text.isBlank() || !Command.parse(text).value().equals(Command.HELP)) return text;
        String constrained = transcript(commands.getFinalResult());
        return constrained.isEmpty() || constrained.contains("[unk]") ? text : constrained;
    }

    private String transcript(String result) {
        return JsonParser.parseString(result).getAsJsonObject().get("text").getAsString().strip();
    }

    synchronized void stopInput() {
        // Signal PipeWire and let the recognizer read through EOF for a final transcript.
        if (input != null) input.toHandle().destroy();
    }

    @Override public synchronized void close() {
        closed = true;
        stopInput();
        silence();
        if (model != null) model.close();
    }
}
