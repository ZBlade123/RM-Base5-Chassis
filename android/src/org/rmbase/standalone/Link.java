package org.rmbase.standalone;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.SystemClock;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.SecureRandom;
import java.util.UUID;

/**
 * One Bluetooth SPP channel to the car.
 *
 * Two kinds of traffic share it:
 *   - acknowledged requests (handshake, arm, stop, fire, a query) that wait for
 *     their matching reply before the next frame is written;
 *   - streaming frames (V analog drive, Z rotation, Y/P gimbal targets) that are
 *     written as soon as they change and are never awaited, so a 20 Hz stick can
 *     keep up. Streaming replies land in ReplyInput's mirror of the newest frame.
 */
final class Link implements Runnable {
    interface Sink {
        void state(Link source, String text, boolean verified, boolean armed);
        void ended(Link source, String reason);
        void note(Link source, String text);
    }
    private static final long STREAM_GAP_MS = 45;    /* ~22 frames/s, one frame at a time */
    private static final long IDLE_GAP_MS = 140;     /* keep the 350 ms chassis watchdog fed */
    private final BluetoothDevice device;
    private final Sink sink;
    private final int session;
    private volatile BluetoothSocket socket;
    private volatile boolean closed;
    private boolean ready, armed, armRequested, stopRequested;
    private char pendingOp;
    private int pendingValue;
    private int direction, sequence, sent;
    private int streamX, streamY, streamW, aimYaw = 900, aimPitch = 900;
    private int sentX, sentY, sentW, sentYaw = -1, sentPitch = -1, sentDirection = 0;
    private boolean follow;
    private long lastSentMs;
    private volatile ReplyInput incoming;
    private long lastUiBeat;

    Link(BluetoothDevice device, Sink sink) {
        this.device = device;
        this.sink = sink;
        int random = new SecureRandom().nextInt();
        session = random == 0 ? 1 : random;
    }
    synchronized void beat() { lastUiBeat = SystemClock.elapsedRealtime(); }
    synchronized void unlock() { if (ready && !armed && !stopRequested) armRequested = true; }
    synchronized void direction(int n) { direction = armed && !stopRequested ? n : 0; }
    synchronized void stop() { armRequested=false; stopRequested=true; armed=false; direction=0; sentDirection=0; streamX=0; streamY=0; streamW=0; }
    synchronized void follow(boolean on) { follow = on; }

    /** Analog drive demand, chassis frame, -1000..1000 (vx forward, vy left). */
    synchronized void vector(int vx, int vy) {
        if (stopRequested || !armed) { streamX = 0; streamY = 0; return; }
        streamX = clamp(vx); streamY = clamp(vy);
    }
    /** Rotation demand, -1000..1000 (positive = counter-clockwise). */
    synchronized void rotation(int wz) {
        if (stopRequested || !armed) { streamW = 0; return; }
        streamW = clamp(wz);
    }
    /** Absolute gimbal target in 0.1 degrees (0..1800). */
    synchronized void aim(int yaw10, int pitch10) {
        aimYaw = Math.max(0, Math.min(1800, yaw10));
        aimPitch = Math.max(0, Math.min(1800, pitch10));
    }
    synchronized int aimYaw() { return aimYaw; }
    synchronized int aimPitch() { return aimPitch; }
    synchronized boolean armed() { return armed; }

    /** Vehicle-layer one-shot request (gimbal home, fire, id, follow, query). */
    synchronized void command(char op, int value) {
        if (!ready || op == 0) return;
        pendingOp = op;
        pendingValue = value;
    }
    char letter() { ReplyInput r = incoming; return r == null ? 0 : r.letter(); }
    int value() { ReplyInput r = incoming; return r == null ? 0 : r.value(); }
    void close() {
        closed=true;
        ReplyInput r=incoming;
        if(r!=null)r.cancel();
        BluetoothSocket s=socket;
        if(s!=null) try { s.close(); } catch(IOException ignored) { }
    }
    private static int clamp(int v) { return v < -1000 ? -1000 : (v > 1000 ? 1000 : v); }
    private void report(String text, boolean verified, boolean unlocked) {
        sink.state(this,text+counts(),verified,unlocked);
    }
    private String counts() {
        return "\n手机写入 "+sent+" 帧　手机读到 "+(incoming==null?0:incoming.bytes())+" 字节";
    }
    /** Letter the vehicle answers an extension request with. */
    private static char extReply(char op, int value) {
        switch (op) {
            case 'Y': return 'y';
            case 'P': return 'p';
            case 'X': return 'x';
            case 'F': return 'f';
            case 'G': return 'g';
            case 'I': return 'i';
            case 'V': return 'v';
            case 'Z': return 'z';
            case 'Q':
                if (value == 1) return 'j';
                if (value == 2) return 'k';
                if (value == 3) return 'l';
                if (value == 7) return 'g';
                if (value >= 4) return 'o';
                return 'K';
        }
        return 0;
    }
    private static String describe(char op, int want, int got) {
        switch (op) {
            case 'Y': return "云台 Yaw "+tenths(got)+"°（目标 "+tenths(want)+"°）";
            case 'P': return "云台 Pitch "+tenths(got)+"°（目标 "+tenths(want)+"°）";
            case 'X': return "云台已回中";
            case 'F': return "发射器接受 "+got+" 发";
            case 'G': return got == 0 ? "跟随：关（车体系驱动）" : "跟随：开（云台系驱动）";
            case 'I': return "总线舵机 ID 已设为 "+got;
            case 'Q':
                if (want == 1) return "云台 Yaw "+tenths(got)+"°";
                if (want == 2) return "云台 Pitch "+tenths(got)+"°";
                if (want == 3) return "发射器状态 "+got;
                if (want == 7) return got == 0 ? "跟随：关" : "跟随：开";
                return "底盘状态应答 "+got;
        }
        return "扩展指令 "+op+" 应答 "+got;
    }
    private static String tenths(int v) {
        return (v/10)+"."+Math.abs(v%10);
    }
    public void run() {
        String reason="已断开";
        try {
            BluetoothSocket s=device.createRfcommSocketToServiceRecord(UUID.fromString("00001101-0000-1000-8000-00805F9B34FB"));
            socket=s;
            if(closed) return;
            s.connect();
            if(closed) return;
            InputStream in=s.getInputStream(); OutputStream out=s.getOutputStream();
            incoming=new ReplyInput(in,session);
            Thread rx=new Thread(incoming,"base-spp-rx");rx.setDaemon(true);rx.start();
            report("蓝牙通道已打开，正在核验底盘",false,false);
            long nextStream=0; int helloAttempts=0;
            while(!closed) {
                long now=SystemClock.elapsedRealtime();
                char op=0; int dir=0; boolean expectArmed=false; boolean ext=false; int value=0;
                boolean silent=false;
                synchronized(this) {
                    if(armed && now-lastUiBeat>220) stop();
                    if(!ready) op='H';
                    else if(stopRequested) { op='S'; stopRequested=false; }
                    else if(armRequested) { op='A'; armRequested=false; expectArmed=true; }
                    else if(pendingOp!=0) { op=pendingOp; value=pendingValue; pendingOp=0; ext=true; }
                    else if(armed && direction!=sentDirection) { op='M'; dir=direction; expectArmed=true; }
                    else if(now>=nextStream) {
                        if(armed) {
                            if(streamX!=sentX || streamY!=sentY) { op='V'; value=Wire.stick(streamX,streamY); sentX=streamX; sentY=streamY; }
                            else if(streamW!=sentW) { op='Z'; value=streamW+1000; sentW=streamW; }
                            else if(aimYaw!=sentYaw) { op='Y'; value=aimYaw; sentYaw=aimYaw; }
                            else if(aimPitch!=sentPitch) { op='P'; value=aimPitch; sentPitch=aimPitch; }
                            else if(now-lastSentMs>=IDLE_GAP_MS) { op='V'; value=Wire.stick(streamX,streamY); }
                        }
                        if(op==0 && now-lastSentMs>=IDLE_GAP_MS) { op='Q'; value=6; }   /* keep-alive + lock state */
                        if(op!=0) { ext=true; silent=true; nextStream=now+STREAM_GAP_MS; }
                    }
                }
                if(op==0) { SystemClock.sleep(5); continue; }
                int seq=sequence & 255;
                if(ext) {
                    if(!silent) incoming.expectExt(extReply(op,value));
                    out.write(Wire.ext(op,session,value));
                } else {
                    if(op!='H' || helloAttempts==0) incoming.expect(seq,dir,expectArmed);
                    out.write(Wire.message(op,session,seq,dir));
                }
                out.flush();sent++;lastSentMs=now;
                if(silent) continue;
                if(!incoming.await(now+(ext?400:op=='H'?1000:275)-SystemClock.elapsedRealtime())) {
                    if(closed) break;
                    if(ext) { sink.note(this,"指令 "+op+" 无应答：固件可能是纯底盘版（Base5-*.hex）"); continue; }
                    if(op=='H' && ++helloAttempts<3) continue;
                    if(op=='H') throw new IOException(incoming.bytes()==0?"握手超时：手机未读到字节":"收到字节，未匹配本次底盘握手");
                    throw new IOException("主控应答超时，已锁定");
                }
                if(ext) { sink.note(this, describe(op,value,incoming.lastValue())); continue; }
                sequence++;
                if(op=='M') sentDirection=dir;
                synchronized(this) {
                    ready=true; armed=expectArmed && !stopRequested;
                    if(!armed) direction=0;
                    report(armed?"驾驶已解锁 · 松手停车":"主控已确认 · 停车锁定",true,armed);
                }
            }
        } catch(Exception e) {
            if(!closed) reason=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
        } finally {
            close(); sink.ended(this,reason+counts());
        }
    }
}