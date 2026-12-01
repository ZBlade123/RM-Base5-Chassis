package org.rmbase.standalone;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.SystemClock;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.SecureRandom;
import java.util.UUID;

final class Link implements Runnable {
    interface Sink {
        void state(Link source, String text, boolean verified, boolean armed);
        void ended(Link source, String reason);
        void note(Link source, String text);
    }
    private final BluetoothDevice device;
    private final Sink sink;
    private final int session;
    private volatile BluetoothSocket socket;
    private volatile boolean closed;
    private boolean ready, armed, armRequested, stopRequested;
    private char pendingOp;
    private int pendingValue;
    private int direction, sequence, sent;
    private volatile ReplyInput incoming;
    private long lastUiBeat;

    Link(BluetoothDevice device, Sink sink) {
        this.device = device;
        this.sink = sink;
        int random = new SecureRandom().nextInt();
        session = random == 0 ? 1 : random;
    }
    synchronized void beat() { lastUiBeat = SystemClock.elapsedRealtime(); }
    synchronized void unlock() { if (ready && !armed && !stopRequested && direction==0) armRequested=true; }
    synchronized void direction(int n) { direction = armed && !stopRequested ? n : 0; }
    synchronized void stop() { armRequested=false; stopRequested=true; armed=false; direction=0; }

    /** Vehicle-layer request (gimbal / launcher / identity), sent once. */
    synchronized void command(char op, int value) {
        if (!ready || op == 0) return;
        pendingOp = op;
        pendingValue = value;
    }
    void close() {
        closed=true;
        ReplyInput r=incoming;
        if(r!=null)r.cancel();
        BluetoothSocket s=socket;
        if(s!=null) try { s.close(); } catch(IOException ignored) { }
    }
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
            case 'I': return 'i';
            case 'Q':
                if (value == 1) return 'j';
                if (value == 2) return 'k';
                if (value == 3) return 'l';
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
            case 'I': return "总线舵机 ID 已设为 "+got;
            case 'Q':
                if (want == 1) return "云台 Yaw "+tenths(got)+"°";
                if (want == 2) return "云台 Pitch "+tenths(got)+"°";
                if (want == 3) return "发射器状态 "+got;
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
            long next=0; int helloAttempts=0;
            while(!closed) {
                long now=SystemClock.elapsedRealtime();
                char op; int dir; boolean expectArmed; boolean ext=false; int value=0;
                synchronized(this) {
                    if(armed && now-lastUiBeat>220) stop();
                    dir=0; expectArmed=false;
                    if(!ready) op='H';
                    else if(stopRequested) { op='S'; stopRequested=false; }
                    else if(armRequested) { op='A'; armRequested=false; expectArmed=true; }
                    else if(pendingOp!=0) { op=pendingOp; value=pendingValue; pendingOp=0; ext=true; }
                    else { op='M'; dir=direction; expectArmed=armed; }
                }
                if(!ext && op=='M' && now<next) { SystemClock.sleep(5); continue; }
                int seq=sequence & 255;
                if(ext) {
                    incoming.expectExt(extReply(op,value));
                    out.write(Wire.ext(op,session,value));
                } else {
                    // Keep one expectation across repeat hellos so a delayed reply still matches.
                    if(op!='H' || helloAttempts==0) incoming.expect(seq,dir,expectArmed);
                    out.write(Wire.message(op,session,seq,dir));
                }
                out.flush();sent++;
                next=now+90;
                if(!incoming.await(now+(ext?400:op=='H'?1000:275)-SystemClock.elapsedRealtime())) {
                    if(closed) break;
                    if(ext) { sink.note(this,"指令 "+op+" 无应答：固件可能是纯底盘版（Base5-*.hex）"); continue; }
                    if(op=='H' && ++helloAttempts<3) continue;
                    if(op=='H') throw new IOException(incoming.bytes()==0?"握手超时：手机未读到字节":"收到字节，未匹配本次底盘握手");
                    throw new IOException("主控应答超时，已锁定");
                }
                if(ext) { sink.note(this, describe(op,value,incoming.lastValue())); continue; }
                sequence++;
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