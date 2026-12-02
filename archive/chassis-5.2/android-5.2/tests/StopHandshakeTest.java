package org.rmbase.standalone;
import android.bluetooth.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Real Link/Wire/ReplyInput over a deterministic in-memory RFCOMM peer. */
public final class StopHandshakeTest {
    static void require(boolean v,String m){if(!v)throw new AssertionError(m);}
    static final class Peer extends BluetoothSocket {
        final BlockingQueue<byte[]> outgoing=new LinkedBlockingQueue<>();
        final PipedInputStream rx=new PipedInputStream();
        final PipedOutputStream replies;
        Peer() throws IOException {replies=new PipedOutputStream(rx);}
        public void connect(){} public InputStream getInputStream(){return rx;}
        public OutputStream getOutputStream(){return new OutputStream(){
            public void write(int b){throw new AssertionError("unexpected unframed write");}
            public void write(byte[] b,int off,int len){outgoing.add(Arrays.copyOfRange(b,off,off+len));}
        };}
        public void close() throws IOException {replies.close();rx.close();}
        byte[] next(char expected) throws Exception {byte[] f=outgoing.poll(2,TimeUnit.SECONDS);require(f!=null && f[3]==expected,"expected request "+expected+", got "+(f==null?"none":(char)f[3]));return f;}
        void reply(byte[] f,boolean armed) throws IOException {int id=(int)Long.parseLong(new String(f,4,8,"US-ASCII"),16);int seq=Integer.parseInt(new String(f,12,2,"US-ASCII"),16);replies.write(Wire.message(armed?'R':'L',id,seq,0));replies.flush();}
    }
    static void run(boolean dropStop) throws Exception {
        Peer p=new Peer(); BlockingQueue<String> events=new LinkedBlockingQueue<>();
        Link link=new Link(new BluetoothDevice(){public BluetoothSocket createRfcommSocketToServiceRecord(UUID u){return p;}},new Link.Sink(){
            public void state(Link src,String text,boolean verified,boolean armed){src.beat();events.add(text);}
            public void ended(Link src,String reason){events.add("END "+reason);}
        });
        Thread worker=new Thread(link);worker.setDaemon(true);link.beat();worker.start();
        try {
            byte[] hello=p.next('H');events.poll(1,TimeUnit.SECONDS);p.reply(hello,false);
            events.poll(1,TimeUnit.SECONDS);byte[] idle=p.next('M');link.unlock();p.reply(idle,false);
            byte[] arm=p.next('A');events.clear();link.stop();p.reply(arm,true);
            byte[] stop=p.next('S');String stale=events.poll(1,TimeUnit.SECONDS);
            require(stale!=null && !stale.contains("已确认") && !stale.contains("已解锁"),"older unlock ACK was reported as stop confirmation: "+stale);
            link.unlock(); // Ignore attempts to re-arm before stop acknowledgement.
            if(dropStop){worker.join(1500);String end=events.poll(1,TimeUnit.SECONDS);require(!worker.isAlive() && end!=null && end.startsWith("END ") && end.contains("未确认") && !end.contains("已锁定"),"timeout falsely confirmed a stop: "+end);}
            else {p.reply(stop,false);String ok=events.poll(1,TimeUnit.SECONDS);require(ok!=null && ok.contains("主控已确认") && ok.contains("锁定"),"matching stop did not confirm: "+ok);byte[] after=p.next('M');require(after[14]=='0',"movement resumed");}
        } finally {link.close();worker.join(1500);}
    }
    public static void main(String[] args) throws Exception {run(false);run(true);System.out.println("PASS: delayed arm ACK, re-arm blocked during stop, matched stop, silence not confirmed");}
}
