package org.rmbase.standalone;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

/** Receives continuously, including between requests. Socket.close() releases a pending read. */
final class ReplyInput implements Runnable {
    private final InputStream input;
    private final Wire.Reader parser = new Wire.Reader();
    private final int session;
    private int sequence, direction;
    private boolean armed, expecting, matched, canceled;
    private boolean ext;
    private char extOp;
    private int extValue;
    private IOException failure;
    private long bytes;

    ReplyInput(InputStream input, int session) {
        this.input = input;
        this.session = session;
    }

    synchronized void expect(int sequence, int direction, boolean armed) {
        this.sequence = sequence;
        this.direction = direction;
        this.armed = armed;
        expecting = true;
        matched = false;
        ext = false;
    }

    /** Vehicle-layer request: match the reply letter, tolerate any echoed value. */
    synchronized void expectExt(char op) {
        this.extOp = op;
        expecting = true;
        matched = false;
        ext = true;
    }

    synchronized int lastValue() { return extValue; }

    synchronized long bytes() { return bytes; }

    synchronized void cancel() {
        canceled = true;
        notifyAll();
    }

    synchronized boolean await(long timeoutMs) throws InterruptedException, IOException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(0, timeoutMs));
        while (!canceled && failure == null && !matched) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) return false;
            TimeUnit.NANOSECONDS.timedWait(this, remaining);
        }
        if (canceled) return false;
        if (failure != null) throw failure;
        return matched;
    }

    @Override public void run() {
        byte[] chunk = new byte[128];
        try {
            while (true) {
                int n = input.read(chunk);
                if (n < 0) throw new EOFException("蓝牙接收流已结束");
                synchronized (this) {
                    if (canceled) return;
                    bytes += n;
                    for (int i = 0; i < n; i++) {
                        if (parser.push(chunk[i] & 255) && expecting && (ext
                                ? Wire.extConfirmed(parser.data, session, extOp)
                                : Wire.confirmed(parser.data, session, sequence, direction, armed))) {
                            if (ext) extValue = Wire.valueOf(parser.data);
                            expecting = false;
                            matched = true;
                            notifyAll();
                        }
                    }
                }
            }
        } catch (IOException e) {
            synchronized (this) { failure = e; notifyAll(); }
        }
    }
}
