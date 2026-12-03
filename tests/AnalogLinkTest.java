package org.rmbase.standalone;

import java.util.*;
import java.util.concurrent.*;

public final class AnalogLinkTest {
    static byte[] last(VehicleLinkTest.Fixture f,char op){synchronized(f.requests){for(int i=f.requests.size()-1;i>=0;i--)if(f.requests.get(i)[3]==op)return f.requests.get(i);}return null;}
    static void check(boolean v,String m){if(!v)throw new AssertionError(m);}
    static void run(String exe,String mode)throws Exception{
        try(VehicleLinkTest.Fixture f=new VehicleLinkTest.Fixture(exe,mode)){
            VehicleLinkTest.waitFor(()->f.link.vehicleReady(),3000,"handshake");
            f.link.unlock();VehicleLinkTest.waitFor(()->f.armed,2000,"unlock");
            int base=f.count('M');int updates=f.count('V');
            int[] straight=ControlMath.drive(.1f,-1,false,30);
            f.link.vector(straight[0],straight[1],straight[2]);
            VehicleLinkTest.waitFor(()->f.count('V')>=updates+12,3000,"held analog lacks keepalives");
            check(f.count('M')==base,"M overwrote held analog demand");
            check(Wire.valueOf(last(f,'V'))==Wire.stick(300,0),"30% demand");
            f.link.aim(1200,1100);
            VehicleLinkTest.waitFor(()->f.count('Y')>0&&f.count('P')>0,2000,"gimbal starved");
            f.link.vector(600,0,0);
            VehicleLinkTest.waitFor(()->last(f,'V')!=null&&Wire.valueOf(last(f,'V'))==Wire.stick(600,0),1800,"speed adjustment did not take effect");
            f.link.vector(0,0,-400);
            VehicleLinkTest.waitFor(()->last(f,'Z')!=null&&Wire.valueOf(last(f,'Z'))==600,1800,"rotation missing");
            f.link.vector(0,0,0);
            VehicleLinkTest.waitFor(()->last(f,'Z')!=null&&Wire.valueOf(last(f,'Z'))==1000&&Wire.valueOf(last(f,'V'))==Wire.stick(0,0),1800,"release did not clear both axes");
            f.link.vector(0,-500,0);
            VehicleLinkTest.waitFor(()->Wire.valueOf(last(f,'V'))==Wire.stick(0,-500),1800,"strafe missing");
            f.link.stop();VehicleLinkTest.waitFor(()->!f.link.stopPending()&&!f.armed,1500,"emergency stop");
            int shots=f.count('F');f.link.command('F',1);Thread.sleep(150);check(f.count('F')==shots,"locked trigger sent");
            f.link.unlock();VehicleLinkTest.waitFor(()->f.armed,1800,"re-arm");
            Thread.sleep(180);check(Wire.valueOf(last(f,'V'))==Wire.stick(0,0),"old stick restarted after rearm");
            check(f.ended==null,"disconnect: "+f.ended);
        }
    }
    public static void main(String[] args)throws Exception{run(args[0],"normal");run(args[0],"slow");System.out.println("PASS: analog keepalive without M, live speed, rotation, release, servo fairness and locked rearm");}
}
