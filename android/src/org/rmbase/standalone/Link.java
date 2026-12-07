package org.rmbase.standalone;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.SystemClock;
import java.io.IOException;
import java.io.OutputStream;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.Timer;
import java.util.TimerTask;
import java.util.UUID;

/** The 5.1 request/acknowledgement loop, with explicit vehicle commands. */
final class Link implements Runnable {
    interface Sink {
        void state(Link source,String text,boolean verified,boolean armed);
        void ended(Link source,String reason);
        void note(Link source,String text);
    }
    private final BluetoothDevice device;
    private final Sink sink;
    private int session;
    private int recoveries;
    private long received;
    private volatile BluetoothSocket socket;
    private volatile ReplyInput incoming;
    private volatile boolean closed;
    private boolean ready, vehicle, armed, armRequested, stopRequested, wiringChecked, initialVerified;
    private int wiring;
    private int mode, direction, sentDirection, sequence, sent;
    private boolean analog;
    private int motionX,motionY,motionW;
    private int sentVector=Wire.stick(0,0),sentRotation=1000;
    private int yaw=900, pitch=900, sentYaw=900, sentPitch=900;
    private long lastUiBeat, stopRevision;
    private final ArrayDeque<int[]> commands=new ArrayDeque<>();

    Link(BluetoothDevice device,Sink sink) {
        this.device=device; this.sink=sink;
        int random=new SecureRandom().nextInt(); session=random==0?1:random;
    }
    synchronized void beat() {lastUiBeat=SystemClock.elapsedRealtime();}
    synchronized void unlock() {if(ready && vehicle && wiringChecked && !armed && !stopRequested && direction==0) armRequested=true;}
    synchronized void direction(int n) {
        analog=false;motionX=motionY=motionW=0;
        direction=armed && !stopRequested && n>=0 && n<=6?n:0;
    }
    synchronized void vector(int vx,int vy,int wz) {
        analog=true;direction=0;
        if(!armed||stopRequested){motionX=motionY=motionW=0;return;}
        motionX=Math.max(-1000,Math.min(1000,vx));
        motionY=Math.max(-1000,Math.min(1000,vy));
        motionW=Math.max(-1000,Math.min(1000,wz));
    }
    synchronized void stop() {
        if(!stopRequested) stopRevision++;
        stopRequested=true; armRequested=false; armed=false; direction=0; commands.clear();
        motionX=motionY=motionW=0;
        // Cancel targets not yet transmitted; the firmware freezes its slew on S.
        yaw=sentYaw; pitch=sentPitch;
    }
    synchronized long stopRevision() {return stopRevision;}
    synchronized boolean stopPending() {return stopRequested;}
    synchronized boolean vehicleReady() {return vehicle&&wiringChecked;}
    synchronized boolean initialCheckPending() {return !initialVerified;}
    synchronized int servoMode() {return mode;}
    synchronized int servoWiring() {return wiring;}
    private String wiringText() {return wiring==1?"H1左右 / H3上下 · 总线":wiring==2?"H4总线 · H3不输出":wiring==3?"PWM · PA8左右 / H1上下 · H3不输出":"旧固件 · 舵机接法未确认";}
    synchronized int aimYaw() {return yaw;}
    synchronized int aimPitch() {return pitch;}
    synchronized void aim(int yaw10,int pitch10) {
        if(!vehicle || stopRequested) return;
        yaw=Math.max(0,Math.min(1800,yaw10)); pitch=Math.max(200,Math.min(1600,pitch10));
    }
    synchronized void command(char op,int value) {
        if(!vehicle || stopRequested || commands.size()>=8) return;
        if(op=='F') {
            if(value<0 || value>2 || (value!=0 && !armed)) return;
            for(int[] c:commands) if(c[0]=='F') return;
        } else if(op=='X') {
            if(value!=0) return;
        } else if(op!='Q' || value<1 || value>3) return;
        commands.add(new int[]{op,value});
    }
    void close() {
        synchronized(this){closed=true;}
        disposeChannel();
    }
    private void disposeChannel() {
        BluetoothSocket old;
        synchronized(this){
            if(incoming!=null){incoming.cancel();received+=incoming.bytes();incoming=null;}
            old=socket;socket=null;
        }
        if(old!=null)try{old.close();}catch(IOException ignored){}
    }
    private synchronized String counts() {return "\n手机写入 "+sent+" 帧　手机读到 "+(received+(incoming==null?0:incoming.bytes()))+" 字节";}
    private void report(String text) {sink.state(this,text+counts(),ready,armed && !stopRequested);}
    private static final class VerificationException extends IOException {
        VerificationException(String message){super(message);}
    }
    private void resetSession() {
        stopRevision++;
        ready=vehicle=armed=armRequested=stopRequested=false;
        wiringChecked=false;wiring=0;
        direction=sentDirection=motionX=motionY=motionW=sequence=0;
        analog=false;commands.clear();
        sentVector=Wire.stick(0,0);sentRotation=1000;
        yaw=sentYaw;pitch=sentPitch;
        int previous=session;
        do{session=new SecureRandom().nextInt();}while(session==0||session==previous);
    }
    private synchronized void recover() throws IOException {
        if(closed)return;
        if(++recoveries>3)throw new VerificationException("主控连续失去应答，已停发；请检查供电和蓝牙线路");
        resetSession();
        incoming.session(session);
        report("主控应答中断 · 已清除操作，正在重新握手；锁定待确认");
    }
    /** The deadline owns this attempt, never a subsequently published socket. */
    private final class ConnectTimeout extends TimerTask {
        final BluetoothSocket attempt;
        boolean pending=true,expired;
        ConnectTimeout(BluetoothSocket attempt){this.attempt=attempt;}
        public void run(){
            synchronized(Link.this){
                if(!pending||closed||socket!=attempt)return;
                expired=true;socket=null;
            }
            try{attempt.close();}catch(IOException ignored){}
        }
    }
    private OutputStream openChannel() throws IOException {
        BluetoothSocket attempt;
        synchronized(this){
            if(closed)return null;
            attempt=device.createRfcommSocketToServiceRecord(UUID.fromString("00001101-0000-1000-8000-00805F9B34FB"));
            socket=attempt;
        }
        Timer timer=new Timer("vehicle-spp-connect",true);
        ConnectTimeout timeout=new ConnectTimeout(attempt);
        timer.schedule(timeout,12000);
        try{if(!closed)attempt.connect();}
        finally{
            synchronized(this){timeout.pending=false;}
            timer.cancel();
        }
        synchronized(this){
            if(closed)return null;
            if(timeout.expired)throw new IOException("蓝牙通道连接超时，请检查供电和蓝牙线路");
            incoming=new ReplyInput(attempt.getInputStream(),session);
            OutputStream out=attempt.getOutputStream();
            Thread reader=new Thread(incoming,"vehicle-spp-rx");reader.setDaemon(true);reader.start();
            report("蓝牙通道已打开，正在核验主控");
            return out;
        }
    }
    private static char reply(char op,int value) {
        if(op=='Q') return value==8?'c':value==9?'q':value==1?'j':value==2?'k':'l';
        return Character.toLowerCase(op);
    }
    public void run() {
        String reason="已断开 · 主控状态未确认";
        boolean reopened=false;
        try {
            while(!closed){
                try{
                    OutputStream out=openChannel();
                    if(out!=null)runChannel(out);
                    break;
                }catch(IOException e){
                    synchronized(this){
                        if(closed||!initialVerified||reopened||e instanceof VerificationException)throw e;
                        reopened=true;
                        resetSession();
                        if(incoming!=null)incoming.cancel();
                        report("蓝牙通道应答中断 · 已清除操作，正在重开通道；锁定待确认");
                    }
                    disposeChannel();
                }
            }
        } catch(Exception e) {if(!closed)reason=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();}
        finally {close();sink.ended(this,reason+counts());}
    }
    private void runChannel(OutputStream out) throws IOException,InterruptedException {
        ReplyInput input=incoming;
        long lastBase=-1000, lastExtension=-1000;
        boolean lastWasBase=false;
        char lastDriveOp=0,lastAimOp=0;
        int hellos=0;
        while(!closed) {
            long now=SystemClock.elapsedRealtime(); char op=0;int value=0,dir=0;boolean expectArmed=false,ext=false,drive=false;
            long requestRevision;
            synchronized(this) {
                if(armed && now-lastUiBeat>220)stop();
                int packed=Wire.stick(motionX,motionY);
                boolean analogDrive=armed&&analog;
                boolean extras=!commands.isEmpty()||yaw!=sentYaw||pitch!=sentPitch;
                boolean changed=analogDrive?(packed!=sentVector||motionW+1000!=sentRotation):(armed&&direction!=sentDirection);
                boolean release=analogDrive&&motionX==0&&motionY==0&&motionW==0&&changed;
                if(!ready)op='H';
                else if(stopRequested)op='S';
                else if(!vehicle){op='Q';value=8;ext=true;}
                else if(!wiringChecked){op='Q';value=9;ext=true;}
                else if(armRequested){op='A';armRequested=false;expectArmed=true;}
                else if((changed&&(release||!lastWasBase||!extras)) || (now-lastBase>=90&&(!lastWasBase||!extras))) {
                    if(analogDrive){
                        boolean dirtyVector=packed!=sentVector;
                        boolean dirtyRotation=motionW+1000!=sentRotation;
                        op=dirtyRotation&&(!dirtyVector||lastDriveOp!='Z')?'Z':'V';
                        value=op=='Z'?motionW+1000:packed;ext=true;drive=true;
                    } else {op='M';dir=armed?direction:0;expectArmed=armed;}
                } else if(now-lastExtension>=45) {
                    if(!commands.isEmpty()){int[] c=commands.remove();op=(char)c[0];value=c[1];}
                    else if(yaw!=sentYaw&&(pitch==sentPitch||lastAimOp!='Y')){op='Y';value=yaw;}
                    else if(pitch!=sentPitch){op='P';value=pitch;}
                    ext=op!=0;
                }
                requestRevision=stopRevision;
            }
            if(op==0){SystemClock.sleep(5);continue;}
            int seq=sequence&255;
            if(ext) {
                input.expectExt(reply(op,value),(op=='Y'||op=='P'||drive)?value:-1);
                out.write(Wire.ext(op,session,value));lastExtension=now;lastWasBase=drive;
                if(drive){lastBase=now;lastDriveOp=op;}
                if(op=='Y'||op=='P')lastAimOp=op;
            } else {
                if(op!='H'||hellos==0)input.expect(seq,dir,expectArmed);
                out.write(Wire.message(op,session,seq,dir));lastBase=now;lastWasBase=true;
            }
            out.flush();sent++;
            if(!input.await(op=='H'?1000:275)) {
                if(closed)break;
                if(op=='H' && ++hellos<3)continue;
                if(op=='H')throw new IOException(input.sessionBytes()==0?"握手超时：本轮未读到字节":"本轮收到字节，未匹配本次底盘握手");
                if(op=='Q' && value==8)throw new VerificationException("车载功能未确认，请烧录配套 Base5-Car-PCB1103.hex");
                if(op=='Q' && value==9){synchronized(this){if(closed)break;wiringChecked=true;wiring=0;report("主控已确认 · 停车锁定 · "+wiringText());}continue;}
                recover();hellos=0;lastDriveOp=lastAimOp=0;continue;
            }
            synchronized(this) {
                if(closed)break;
                if(ext) {
                    int got=input.lastValue();
                    if(op=='Q' && value==8) {
                        if(got!=0x131 && got!=0x132)throw new VerificationException("车载固件版本不匹配，请使用配套 HEX");
                        mode=got&15;vehicle=true;
                        // Do not re-enable the initial deadline during a later recovery.
                        initialVerified=true;
                        report("主控已确认 · 停车锁定 · 正在核验舵机接法");
                    } else if(op=='Q' && value==9){
                        wiring=got>=1&&got<=3?got:0;wiringChecked=true;
                        report("主控已确认 · 停车锁定 · "+wiringText());
                        sink.note(this,wiringText());
                    } else {
                        if(op=='V')sentVector=value;
                        if(op=='Z')sentRotation=value;
                        if(op=='Y'){sentYaw=value;if(requestRevision!=stopRevision)yaw=value;}
                        if(op=='P'){sentPitch=value;if(requestRevision!=stopRevision)pitch=value;}
                        if(op=='X'){yaw=pitch=sentYaw=sentPitch=900;}
                        String text=op=='F'?(got==0?"未接受触发：锁定、忙或冷却中":"已接受 "+got+" 次定时触发"):
                            op=='X'?"云台回中目标已接受":op=='Q'?(value==1?"云台 Yaw 指令角 "+got/10.0+"°":value==2?"云台 Pitch 指令角 "+got/10.0+"°":"发射状态 "+((got&0x100)!=0?"忙":"空闲")+" · 累计定时触发 "+(got&255)):
                            "云台目标 "+got/10.0+"° 已接受";
                        if(!drive)sink.note(this,text);
                        else report(stopRequested?"急停请求中 · 等待主控确认":armed?"主控已确认 · 驾驶已解锁":"主控已确认 · 停车锁定");
                    }
                } else {
                    sequence++; ready=true;
                    if(op=='S'){stopRequested=false;sentDirection=0;sentVector=Wire.stick(0,0);sentRotation=1000;}
                    armed=expectArmed && !stopRequested;
                    if(op=='M')sentDirection=dir;
                    if(!armed)direction=0;
                    report(stopRequested?"急停请求中 · 等待主控确认":armed?"主控已确认 · 驾驶已解锁":vehicle?"主控已确认 · 停车锁定":"主控已确认 · 停车锁定 · 正在核验车载功能");
                }
            }
        }
    }
}
