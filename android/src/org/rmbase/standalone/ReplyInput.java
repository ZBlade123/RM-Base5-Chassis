package org.rmbase.standalone;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

/** Receives continuously, including between requests. Socket.close() releases a pending read. */
final class ReplyInput implements Runnable {
    private final InputStream input;
    private final Wire.Reader parser = new Wire.Reader();
    private int session;
    private int sequence, direction;
    private boolean armed, expecting, matched, canceled;
    private boolean ext;
    private char extOp;
    private int expectedValue=-1;
    private int extValue;
    private char lastLetter;
    private int lastValue;
    private long lastFrameMs;
    private IOException failure;
    private long bytes, sessionStart;

    ReplyInput(InputStream input, int session) {
        this.input = input;
        this.session = session;
    }

    synchronized void session(int next) {
        session=next;
        expecting=matched=ext=false;
        parser.used=0;
        lastLetter=0;lastValue=extValue=0;lastFrameMs=0;
        sessionStart=bytes;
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
        expectExt(op,-1);
    }

    synchronized void expectExt(char op,int value) {
        this.extOp = op;
        expectedValue=value;
        expecting = true;
        matched = false;
        ext = true;
    }

    synchronized int lastValue() { return extValue; }

    /** Newest frame heard from the car, whatever it was answering. */
    synchronized char letter() { return lastLetter; }

    synchronized int value() { return lastValue; }

    synchronized long frameAge(long nowMs) { return lastFrameMs == 0 ? -1 : nowMs - lastFrameMs; }

    synchronized long bytes() { return bytes; }

    synchronized long sessionBytes() { return bytes-sessionStart; }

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
                        if (!parser.push(chunk[i] & 255)) continue;
                        byte[] d = parser.data;
                        if (!Wire.valid(d, session)) continue;
                        lastLetter = (char) d[3];
                        lastValue = Wire.valueOf(d);
                        lastFrameMs = System.currentTimeMillis();
                        if (!expecting) continue;
                        boolean hit = ext ? lastLetter == extOp && (expectedValue<0 || expectedValue==lastValue)
                                         : Wire.confirmed(d, session, sequence, direction, armed);
                        if (!hit) continue;
                        if (ext) extValue = lastValue;
                        expecting = false;
                        matched = true;
                        notifyAll();
                    }
                }
            }
        } catch (IOException e) {
            synchronized (this) { if(!canceled){failure = e; notifyAll();} }
        }
    }
}
