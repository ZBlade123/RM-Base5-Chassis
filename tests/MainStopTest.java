package org.rmbase.standalone;

import android.bluetooth.*;
import java.io.*;
import java.util.UUID;
import java.util.concurrent.*;

/** A late handshake and a lost stop reply must never be shown as a confirmed stop. */
public final class MainStopTest {
    static void require(boolean value,String message){if(!value)throw new AssertionError(message);}

    static void run(boolean replyToStop) throws Exception {
        PipedInputStream rx=new PipedInputStream();
        PipedOutputStream board=new PipedOutputStream(rx);
        BlockingQueue<byte[]> requests=new LinkedBlockingQueue<>();
        BlockingQueue<String> states=new LinkedBlockingQueue<>();
        BluetoothSocket socket=new BluetoothSocket(){
            public void connect(){} public InputStream getInputStream(){return rx;}
            public OutputStream getOutputStream(){return new OutputStream(){
                public void write(int b){throw new AssertionError("incomplete frame");}
                public void write(byte[] f,int off,int n){requests.add(java.util.Arrays.copyOfRange(f,off,off+n));}
            };}
            public void close() throws IOException {board.close();rx.close();}
        };
        BluetoothDevice device=new BluetoothDevice(){public BluetoothSocket createRfcommSocketToServiceRecord(UUID u){return socket;}};
        Link link=new Link(device,new Link.Sink(){
            public void state(Link src,String msg,boolean verified,boolean armed){if(verified||msg.contains("锁定待确认"))states.add(msg);}
            public void ended(Link src,String msg){states.add(msg);}
            public void note(Link src,String msg){}
        });
        Thread worker=new Thread(link);worker.setDaemon(true);worker.start();
        try {
            byte[] hello=requests.poll(2,TimeUnit.SECONDS);
            require(hello!=null && hello[3]=='H',"missing hello");
            int session=(int)Long.parseLong(new String(hello,4,8,"US-ASCII"),16);
            link.stop(); board.write(Wire.message('L',session,0,0));board.flush();
            byte[] stop=requests.poll(2,TimeUnit.SECONDS);
            require(stop!=null && stop[3]=='S',"missing stop");
            String pending=states.poll(2,TimeUnit.SECONDS);
            require(pending!=null && pending.contains("等待主控确认"),"late hello falsely confirms stop: "+pending);
            link.unlock();
            if(replyToStop){
                board.write(Wire.message('L',session,1,0)); board.flush();
                String ack=states.poll(2,TimeUnit.SECONDS);
                require(ack!=null && ack.contains("主控已确认"),"stop reply not acknowledged");
                byte[] next=requests.poll(2,TimeUnit.SECONDS);
                require(next!=null && next[3]!='A',"re-arm queued before stop acknowledgement");
            } else {
                String timeout=states.poll(2,TimeUnit.SECONDS);
                require(timeout!=null && timeout.contains("锁定待确认"),"lost stop falsely confirmed: "+timeout);
                byte[] recovering=requests.poll(1,TimeUnit.SECONDS);
                require(recovering!=null&&recovering[3]=='H',"lost stop must re-handshake without replaying arm");
            }
        } finally {link.close();worker.join(1000);}
    }
    public static void main(String[] args)throws Exception {run(true);run(false);System.out.println("PASS: main app emergency-stop acknowledgement and timeout");}
}
