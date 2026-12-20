package io.github.stevdrey.monada;

import java.io.IOException;
import java.util.concurrent.*;

import static java.util.concurrent.TimeUnit.SECONDS;

/** Each guide owns one non-reusable capture grant and at most one WebRTC call. */
final class VisualGuide implements AutoCloseable {
    interface Events {
        void preview(byte[] image, boolean first);
        void connected(boolean continuous);
        void caption(String text);
        void ended(String reason);
    }

    private final WindowCapture capture = new WindowCapture();
    private final Events ui;
    private final Mascot mascot;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon(true).factory());
    private volatile boolean closed;
    private boolean reviewNext = true;
    private boolean started;
    private boolean continuous;
    private byte[] preview;
    private byte[] next;
    private long lastFrame;
    private final long created = System.nanoTime();

    VisualGuide(Events ui, Mascot mascot) {
        this.ui = ui;
        this.mascot = mascot;
    }

    void selectWindow() {
        timer.scheduleAtFixedRate(this::checkCapture, 1, 1, SECONDS);
        Thread.startVirtualThread(() -> {
            try {
                capture.open();
                stop(capture.monitor(this::inspected));
            } catch (IOException | RuntimeException error) {
                stop("Guía detenida. No pude verificar la captura local. Revisá las dependencias.");
            }
        });
    }

    private synchronized void checkCapture() {
        long now = System.nanoTime();
        if (lastFrame == 0 && now - created > SECONDS.toNanos(90))
            stop("Se agotó el tiempo para elegir una ventana.");
        else if (lastFrame != 0 && now - lastFrame > SECONDS.toNanos(7))
            stop("Guía detenida. El filtro local dejó de responder.");
        else if (!started && now - created > SECONDS.toNanos(150))
            stop("Se cerró la vista previa por inactividad.");
    }

    synchronized void inspected(byte[] frame) {
        if (closed) return;
        lastFrame = System.nanoTime();
        if (reviewNext) {
            reviewNext = false;
            preview = frame;
            ui.preview(frame, !started);
        } else if (continuous) {
            next = frame; // Never queue a backlog of window contents.
        }
    }

    synchronized void review() {
        if (!closed && started && !continuous && preview == null) reviewNext = true;
    }

    synchronized void approve(boolean live, Runnable connect) {
        if (closed || preview == null || (started && live)) return;
        continuous = live;
        next = preview;
        preview = null;
        if (!started) {
            started = true;
            timer.schedule(() -> stop("Se alcanzó el límite de cinco minutos de la guía."), 300, SECONDS);
            connect.run();
        }
    }

    synchronized byte[] take() {
        byte[] frame = next;
        next = null;
        return frame;
    }

    void startCall(String token) {
        Thread.startVirtualThread(() -> {
            try (var peer = new GuidePeer(() -> !closed, false)) {
                if (closed) return;
                peer.connect(token, mascot);
                long deadline = System.nanoTime() + SECONDS.toNanos(18);
                boolean ready = false, published = false;
                while (!closed) {
                    byte[] frame = ready ? take() : null;
                    var update = peer.tick(frame);
                    if (update.ready()) {
                        ready = true;
                        if (!published && frame != null) {
                            published = true;
                            ui.connected(continuous);
                        }
                        if (update.text() != null && !update.text().isBlank()) ui.caption(update.text());
                    } else if (System.nanoTime() > deadline) {
                        stop("No se pudo iniciar el video de GPT-Live a tiempo.");
                    }
                    Thread.sleep(80);
                }
            } catch (Exception | LinkageError failure) {
                stop("Guía interrumpida. Revisá Chrome, el micrófono, la red y tu acceso a GPT-Live.");
            }
        });
    }

    private synchronized void stop(String reason) {
        if (closed) return;
        closed = true;
        preview = next = null;
        capture.close();
        timer.shutdownNow();
        ui.ended(reason);
    }

    boolean isClosed() { return closed; }

    @Override public void close() {
        stop("Guía detenida. Para compartir de nuevo, elegí una ventana.");
    }
}
