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
    }
    private final BluetoothDevice device;
    private final Sink sink;
    private final int session;
    private volatile BluetoothSocket socket;
    private volatile boolean closed;
    private boolean ready, armed, armRequested, stopRequested;
    private long stopRevision;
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
    synchronized void stop() {
        if(!stopRequested) stopRevision++;
        armRequested=false; stopRequested=true; armed=false; direction=0;
    }
    synchronized boolean stopPending(){return stopRequested;}
    synchronized long stopRevision(){return stopRevision;}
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
                long now=SystemClock.elapsedRealtime(); char op; int dir; boolean expectArmed;
                synchronized(this) {
                    if(armed && now-lastUiBeat>220) stop();
                    dir=0; expectArmed=false;
                    if(!ready) op='H';
                    else if(stopRequested) op='S';
                    else if(armRequested) { op='A'; armRequested=false; expectArmed=true; }
                    else { op='M'; dir=direction; expectArmed=armed; }
                }
                if(op=='M' && now<next) { SystemClock.sleep(5); continue; }
                int seq=sequence & 255;
                // Keep one expectation across repeat hellos so a delayed reply still matches.
                if(op!='H' || helloAttempts==0) incoming.expect(seq,dir,expectArmed);
                out.write(Wire.message(op,session,seq,dir));out.flush();sent++;
                next=now+90;
                if(!incoming.await(now+(op=='H'?1000:275)-SystemClock.elapsedRealtime())) {
                    if(closed) break;
                    if(op=='H' && ++helloAttempts<3) continue;
                    if(op=='H') throw new IOException(incoming.bytes()==0?"握手超时：手机未读到字节":"收到字节，未匹配本次底盘握手");
                    throw new IOException("应答超时 · 手机已停发，主控锁定未确认");
                }
                sequence++;
                synchronized(this) {
                    if(op=='S') stopRequested=false; // Only a matching S response releases the local stop latch.
                    ready=true; armed=expectArmed && !stopRequested;
                    if(!armed) direction=0;
                    report(stopRequested?"急停请求中 · 等待主控确认":armed?"主控已确认 · 驾驶已解锁":"主控已确认 · 停车锁定",true,armed);
                }
            }
        } catch(Exception e) {
            if(!closed) reason=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
        } finally {
            close(); sink.ended(this,reason+counts());
        }
    }
}
