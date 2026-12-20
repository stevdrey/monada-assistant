package io.github.stevdrey.monada;

import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.*;
import java.util.function.LongSupplier;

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
    private final LongSupplier clock;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon(true).factory());
    private volatile boolean closed;
    private boolean reviewNext = true;
    private boolean started;
    private boolean continuous;
    private byte[] preview;
    private byte[] next;
    private byte[] previous;
    private long lastFrame;
    private long lastChange;
    private boolean transmitting;
    private final long created;

    VisualGuide(Events ui, Mascot mascot) {
        this(ui, mascot, System::nanoTime);
    }

    VisualGuide(Events ui, Mascot mascot, LongSupplier clock) {
        this.ui = ui;
        this.mascot = mascot;
        this.clock = clock;
        created = clock.getAsLong();
    }

    void selectWindow() {
        timer.scheduleAtFixedRate(this::checkCapture, 200, 200, TimeUnit.MILLISECONDS);
        Thread.startVirtualThread(() -> {
            try {
                capture.open();
                stop(capture.monitor(this::inspected));
            } catch (IOException | RuntimeException error) {
                stop("Guía detenida. No pude verificar la captura local. Revisá las dependencias.");
            }
        });
    }

    synchronized void checkCapture() {
        if (closed) return;
        long now = clock.getAsLong();
        if (previous == null && now - created > SECONDS.toNanos(90))
            stop("Se agotó el tiempo para elegir una ventana.");
        else if (previous != null && now - lastFrame >= SECONDS.toNanos(4))
            stop("Guía detenida. El filtro local dejó de responder.");
        else if (transmitting && now - lastChange >= SECONDS.toNanos(8))
            stop("Guía detenida por precaución. La imagen no cambió durante 8 segundos. Micrófono apagado.");
        else if (!started && now - created > SECONDS.toNanos(150))
            stop("Se cerró la vista previa por inactividad.");
    }

    synchronized void inspected(byte[] frame) {
        checkCapture();
        if (closed) return;
        lastFrame = clock.getAsLong();
        // PipeWire can replay the previous image with a new timestamp.
        boolean changed = !Arrays.equals(previous, frame);
        if (changed) {
            lastChange = lastFrame;
            previous = frame;
        }
        if (reviewNext) {
            reviewNext = false;
            preview = frame;
            ui.preview(frame, !started);
        } else if (continuous && changed) {
            next = frame; // Never queue a backlog of window contents.
        }
    }

    synchronized void published() {
        if (closed || transmitting) return;
        transmitting = true;
        lastChange = clock.getAsLong();
        ui.connected(continuous);
    }

    private synchronized boolean canTransmit() {
        checkCapture();
        return !closed;
    }

    synchronized void review() {
        if (!closed && started && !continuous && preview == null) reviewNext = true;
    }

    synchronized void approve(boolean live, Runnable connect) {
        checkCapture();
        if (closed || preview == null || (started && live)) return;
        continuous = live;
        next = live ? previous : preview;
        preview = null;
        if (!started) {
            started = true;
            timer.schedule(() -> stop("Se alcanzó el límite de cinco minutos de la guía."), 300, SECONDS);
            connect.run();
        }
    }

    synchronized byte[] take() {
        checkCapture();
        byte[] frame = next;
        next = null;
        return frame;
    }

    void startCall(String token) {
        Thread.startVirtualThread(() -> {
            try (var peer = new GuidePeer(this::canTransmit, false)) {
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
                            published();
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
        preview = next = previous = null;
        capture.close();
        timer.shutdownNow();
        ui.ended(reason);
    }

    boolean isClosed() { return closed; }

    @Override public void close() {
        stop("Guía detenida. Para compartir de nuevo, elegí una ventana.");
    }
}
