package io.github.stevdrey.monada;

import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;

/** Only microphone frames are lossy. Never let them delay a class cue or tool result. */
final class LiveOutbox {
    static final int FRAME_BYTES = 1920; // 40 ms of mono PCM16 at 24 kHz.
    private static final long INTERVAL = TimeUnit.MILLISECONDS.toNanos(40);
    private static final int MAX_FRAMES = 10;
    private long nextAudio = System.nanoTime();
    private final ArrayDeque<byte[]> frames = new ArrayDeque<>();
    private final ArrayDeque<String> controls = new ArrayDeque<>();
    private boolean closed;

    synchronized boolean control(String event) {
        if (closed) return true;
        if (controls.size() >= 64) return false;
        controls.addLast(event);
        notifyAll();
        return true;
    }

    synchronized void audio(byte[] frame) {
        if (closed) return;
        if (frames.size() == MAX_FRAMES) frames.removeFirst();
        frames.addLast(frame);
        notifyAll();
    }

    synchronized String take() throws InterruptedException {
        while (!closed) {
            if (!controls.isEmpty()) return controls.removeFirst();
            if (frames.isEmpty()) {
                wait();
                continue;
            }
            long now = System.nanoTime();
            long remaining = nextAudio - now;
            if (remaining > 0) {
                TimeUnit.NANOSECONDS.timedWait(this, remaining);
                continue;
            }
            // Never repay a network stall with a burst. Allow 1 ms of scheduler jitter.
            nextAudio = now + INTERVAL + Math.max(remaining, -1_000_000L);
            return LiveProtocol.audioEvent(frames.removeFirst());
        }
        return null;
    }

    synchronized void backoff() {
        frames.clear();
        nextAudio = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
    }

    synchronized void clear() {
        controls.clear();
        frames.clear();
    }

    synchronized void shutdown() {
        closed = true;
        clear();
        notifyAll();
    }
}
