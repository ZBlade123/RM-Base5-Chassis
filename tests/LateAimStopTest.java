package org.rmbase.standalone;

import android.bluetooth.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public final class LateAimStopTest {
    public static void main(String[] args)throws Exception {
        PipedInputStream input=new PipedInputStream();PipedOutputStream board=new PipedOutputStream(input);
        BlockingQueue<byte[]> requests=new LinkedBlockingQueue<>();
        BluetoothSocket socket=new BluetoothSocket(){
            public void connect(){}public InputStream getInputStream(){return input;}
            public OutputStream getOutputStream(){return new OutputStream(){public void write(int b){throw new AssertionError();}
                public void write(byte[] b,int off,int n){requests.add(Arrays.copyOfRange(b,off,off+n));}};}
            public void close()throws IOException{board.close();input.close();}
        };
        Link link=new Link(new BluetoothDevice(){public BluetoothSocket createRfcommSocketToServiceRecord(UUID u){return socket;}},new Link.Sink(){
            public void state(Link l,String t,boolean v,boolean a){} public void ended(Link l,String t){} public void note(Link l,String t){}
        });
        Thread worker=new Thread(link);worker.setDaemon(true);worker.start();
        try {
            byte[] h=requests.poll(1,TimeUnit.SECONDS);if(h==null||h[3]!='H')throw new AssertionError("hello");
            int session=(int)Long.parseLong(new String(h,4,8,"US-ASCII"),16);
            board.write(Wire.message('L',session,0,0));board.flush();
            byte[] c=requests.poll(1,TimeUnit.SECONDS);if(c==null||c[3]!='Q')throw new AssertionError("capability");
            board.write(Wire.ext('c',session,0x132));board.flush();
            byte[] wiring=requests.poll(1,TimeUnit.SECONDS);
            if(wiring==null||wiring[3]!='Q'||Wire.valueOf(wiring)!=9)throw new AssertionError("wiring query");
            board.write(Wire.ext('q',session,1));board.flush();
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(1);
            while(!link.vehicleReady()&&System.nanoTime()<until)Thread.sleep(2);
            link.aim(1200,900);
            byte[] aim=null;
            for(int i=0;i<4;i++){
                byte[] f=requests.poll(1,TimeUnit.SECONDS);if(f==null)throw new AssertionError("no aim");
                if(f[3]=='Y'){aim=f;break;}
                int seq=(Wire.hexValue(f[12])<<4)|Wire.hexValue(f[13]);board.write(Wire.message('L',session,seq,0));board.flush();
            }
            if(aim==null)throw new AssertionError("missing Y");
            link.aim(1230,1000); // UI may have advanced again while Y=1200 was in flight.
            link.stop();board.write(Wire.ext('y',session,1200));board.flush();
            byte[] stop=requests.poll(1,TimeUnit.SECONDS);if(stop==null||stop[3]!='S')throw new AssertionError("missing stop");
            int seq=(Wire.hexValue(stop[12])<<4)|Wire.hexValue(stop[13]);
            board.write(Wire.message('L',session,seq,0));board.flush();
            for(int i=0;i<4;i++){
                byte[] f=requests.poll(1,TimeUnit.SECONDS);
                if(f==null||f[3]!='M')throw new AssertionError("old target replayed after stop");
                seq=(Wire.hexValue(f[12])<<4)|Wire.hexValue(f[13]);board.write(Wire.message('L',session,seq,0));board.flush();
            }
            if(link.aimYaw()!=1200 || link.aimPitch()!=900)throw new AssertionError("UI targets include cancelled aim");
        } finally{link.close();worker.join(1000);}
        System.out.println("PASS: late servo ACK does not restart motion after emergency stop");
    }
}
