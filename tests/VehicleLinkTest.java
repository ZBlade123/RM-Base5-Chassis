package org.rmbase.standalone;

import android.bluetooth.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Runs the actual Android transport and actual C vehicle protocol over a pipe. */
public final class VehicleLinkTest {
    static void check(boolean v,String m){if(!v)throw new AssertionError(m);}
    interface Condition {boolean get();}
    static void waitFor(Condition condition,long ms,String message)throws Exception {
        long until=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(ms);
        while(!condition.get() && System.nanoTime()<until)Thread.sleep(5);
        check(condition.get(),message);
    }
    static final class Fixture implements AutoCloseable {
        final List<Process> peers=new CopyOnWriteArrayList<>();
        final AtomicInteger creates=new AtomicInteger(),disposes=new AtomicInteger();
        final Link link;
        final Thread worker;
        final ScheduledExecutorService heartbeat=Executors.newSingleThreadScheduledExecutor();
        final List<byte[]> requests=Collections.synchronizedList(new ArrayList<>());
        final BlockingQueue<String> notes=new LinkedBlockingQueue<>();
        volatile String ended;
        volatile boolean armed;
        volatile boolean holdHello;
        Fixture(String exe,String mode)throws Exception {
            link=new Link(new BluetoothDevice(){public BluetoothSocket createRfcommSocketToServiceRecord(UUID u)throws IOException{
                final int attempt=creates.incrementAndGet();
                final Process peer=new ProcessBuilder(exe,mode).redirectError(ProcessBuilder.Redirect.INHERIT).start();
                peers.add(peer);
                return new BluetoothSocket(){
                public void connect(){}
                public InputStream getInputStream(){return peer.getInputStream();}
                public OutputStream getOutputStream(){return new OutputStream(){
                    public void write(int b){throw new AssertionError("unframed output");}
                    public void write(byte[] f,int off,int n)throws IOException{
                        byte[] copy=Arrays.copyOfRange(f,off,off+n);requests.add(copy);
                        if(copy[3]=='H'&&holdHello)return;
                        if(attempt>1&&mode.equals("silent-after-drive"))return;
                        peer.getOutputStream().write(copy);peer.getOutputStream().flush();
                    }
                };}
                public void close()throws IOException{disposes.incrementAndGet();peer.getOutputStream().close();peer.destroyForcibly();}
                };
            }},new Link.Sink(){
                public void state(Link l,String s,boolean ready,boolean unlocked){armed=unlocked;}
                public void note(Link l,String s){notes.add(s);}
                public void ended(Link l,String s){ended=s;}
            });
            heartbeat.scheduleAtFixedRate(()->link.beat(),0,40,TimeUnit.MILLISECONDS);
            worker=new Thread(link);worker.setDaemon(true);worker.start();
        }
        int count(char op){synchronized(requests){int n=0;for(byte[] r:requests)if(r[3]==op)n++;return n;}}
        int countDir(int dir){synchronized(requests){int n=0;for(byte[] r:requests)if(r[3]=='M' && r[14]=='0'+dir)n++;return n;}}
        void note(char op,int value)throws Exception {
            notes.clear();link.command(op,value);
            String reply=notes.poll(2,TimeUnit.SECONDS);check(reply!=null,"missing "+op+" reply");
        }
        public void close()throws Exception{heartbeat.shutdownNow();link.close();worker.join(1500);for(Process peer:peers)peer.destroyForcibly();}
    }
    public static void main(String[] args)throws Exception {
        check(new Link(null,null).initialCheckPending(),"unopened connection must retain its initial timeout");
        try(Fixture f=new Fixture(args[0],"drop-vector-once")){
            waitFor(()->f.link.vehicleReady(),2000,"initial verification before timeout-boundary recovery");
            check(!f.link.initialCheckPending(),"verified link still has an initial timeout");
            f.holdHello=true;
            f.link.unlock();waitFor(()->f.armed,1500,"unlock before interrupted reply");f.link.vector(300,0,0);
            waitFor(()->f.count('H')>=2&&!f.link.vehicleReady(),2000,"hold recovery handshake across initial-timeout callback");
            check(!f.link.initialCheckPending(),"initial timeout was re-enabled during recovery of a verified link");
            f.holdHello=false;
            waitFor(()->f.link.vehicleReady()&&!f.armed,2000,"recover locked without the stale initial timeout");
            check(f.ended==null,"initial-timeout boundary closed a recovering link");
        }
        System.out.println("PASS: Android initial timeout remains disabled during recovery of a verified link");
        for(String mode:new String[]{"drop-idle-once","drop-vector-once","late-vector-once","reset-vector-once"}){
            try(Fixture f=new Fixture(args[0],mode)){
                waitFor(()->f.link.vehicleReady(),2000,"initial capability: "+mode);
                if(!mode.equals("drop-idle-once")){
                    f.link.unlock();waitFor(()->f.armed,1500,"initial arm");f.link.vector(300,0,0);
                }
                waitFor(()->f.count('H')>=2,2500,"transient ACK loss must re-handshake without closing: "+mode);
                waitFor(()->f.link.vehicleReady()&&!f.armed,2000,"recovery must confirm a locked session");
                int vectors=f.count('V');Thread.sleep(350);
                check(f.count('V')==vectors&&f.ended==null,"recovery replayed motion or disconnected");
                int idle=f.count('M');
                f.link.unlock();waitFor(()->f.armed,1500,"explicit rearm after recovery");
                waitFor(()->f.count('M')>idle,1500,"neutral heartbeat after rearm");
                check((Wire.valueOf(AnalogLinkTest.last(f,'M'))&15)==0,"old joystick resumed");
            }
        }
        try(Fixture f=new Fixture(args[0],"normal")) {
            waitFor(()->f.link.vehicleReady(),2000,"vehicle capability handshake failed");
            check(f.link.servoMode()==2,"wrong wiring capability");
            check(f.link.servoWiring()==2,"H4 bus must not be reported as H1/H3");
            waitFor(()->f.count('M')>=45,6000,"idle keep-alive stopped (22-frame regression)");
            check(f.ended==null,"idle disconnected: "+f.ended);
            f.link.command('F',1);Thread.sleep(100);check(f.count('F')==0,"locked fire was transmitted");
            f.link.aim(1200,1100);
            waitFor(()->f.count('Y')>0 && f.count('P')>0,2000,"locked gimbal unavailable");
            f.note('Q',1);f.note('Q',2);f.note('X',0);
            f.link.unlock();waitFor(()->f.armed,2000,"arm rejected");
            for(int dir=1;dir<=6;dir++) {
                final int wanted=dir;int before=f.countDir(dir);f.link.direction(dir);
                waitFor(()->f.countDir(wanted)>before,1500,"direction not transmitted");
                int zeros=f.countDir(0);f.link.direction(0);
                waitFor(()->f.countDir(0)>zeros,1500,"release did not stop");
            }
            f.note('F',1);Thread.sleep(600);f.note('F',2);
            f.link.stop();waitFor(()->!f.link.stopPending() && !f.armed,1500,"stop was not confirmed");
            f.note('Q',3);check(f.ended==null,"vehicle disconnected: "+f.ended);
        }
        try(Fixture f=new Fixture(args[0],"drop-fire")) {
            waitFor(()->f.link.vehicleReady(),2000,"missing capability");f.link.unlock();
            waitFor(()->f.armed,2000,"missing arm");f.link.command('F',1);
            waitFor(()->f.count('H')>=2,2000,"lost response did not recover session");
            waitFor(()->f.link.vehicleReady()&&!f.armed,2000,"lost trigger reply must recover locked");
            check(f.count('F')==1,"dangerous duplicate trigger retry");
            check(f.ended==null,"transient reply loss closed Bluetooth");
        }
        try(Fixture f=new Fixture(args[0],"base-only")) {
            waitFor(()->f.ended!=null,2000,"old firmware was not rejected");
            check(f.ended.contains("配套"),"missing firmware mismatch advice");
            check(!f.link.vehicleReady() && f.count('A')==0,"old firmware permitted arming");
        }
        for(String mode:new String[]{"silent-after-drive","drop-all-idle"}){
            try(Fixture f=new Fixture(args[0],mode)){
                waitFor(()->f.link.vehicleReady(),2000,"capability before persistent failure");
                if(mode.equals("silent-after-drive")){f.link.unlock();waitFor(()->f.armed,1500,"arm");f.link.vector(300,0,0);}
                waitFor(()->f.ended!=null,8500,"persistent failure must stop bounded recovery");
                int attempts=mode.equals("silent-after-drive")?2:1;
                check(f.creates.get()==attempts&&f.disposes.get()==attempts,"persistent failure must dispose distinct channels");
                check(f.count('H')<=7&&f.count('V')<=1&&f.count('F')==0,"persistent failure retried movement or recovered without limit");
            }
        }
        try(Fixture f=new Fixture(args[0],"old-wiring")){
            waitFor(()->f.link.vehicleReady(),2000,"legacy wiring-query fallback");
            check(f.link.servoWiring()==0,"legacy firmware guessed wiring");
            waitFor(()->f.count('M')>=5,1500,"legacy keepalive");
            check(f.ended==null&&f.count('H')==1,"unsupported optional wiring query triggered recovery");
        }
        try(Fixture f=new Fixture(args[0],"slow")) {
            waitFor(()->f.link.vehicleReady(),3000,"slow capability failed");
            f.link.aim(1200,1100);
            waitFor(()->f.count('Y')>0 && f.count('P')>0,2500,"slow heartbeats starve servo requests");
            f.note('X',0);f.note('Q',1);
            f.link.unlock();waitFor(()->f.armed,2000,"slow unlock failed");
            f.note('F',1);f.link.stop();
            waitFor(()->!f.link.stopPending() && !f.armed,1500,"slow stop failed");
            check(f.ended==null,"slow link disconnected");
        }
        System.out.println("PASS: Java Link / C vehicle, 45 keep-alives, six directions/release, locked gimbal, trigger, stop, lost ACK and firmware mismatch");
    }
}
